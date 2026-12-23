package com.sweetbook.bubbles;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.webkit.CookieManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MessageAlerts extends Service {
    static final String PREFS = "sweetbook-alert-settings";
    static final String ENABLED = "enabled";
    private static final String BASE = "https://sweetbook.sweetbookjva.workers.dev";
    private static final String CHAT = "/chat";
    private static final String STOP = "sweetbook.stop-alerts";
    private static final String SERVICE_CHANNEL = "background-check";
    private static final String MESSAGE_CHANNEL = "sweetbook-messages";
    static final String CALL_CHANNEL = "sweetbook-calls";
    private static final int SERVICE_ID = 761;
    private static final int CALL_ID = 762;
    static final Pattern COOKIE = Pattern.compile("(?:^|;\\s*)(__Host-sweetbook=[a-fA-F0-9]{64})(?:;|$)");
    private static final Pattern ID = Pattern.compile("[a-fA-F0-9-]{36}");
    private SharedPreferences settings;
    private NotificationManager notifications;
    private CookieManager cookies;
    private ScheduledExecutorService executor;
    private volatile boolean active;
    static volatile boolean running;
    private String lastCall = "";

    @Override public void onCreate() {
        super.onCreate();
        settings = getSharedPreferences(PREFS, MODE_PRIVATE);
        notifications = getSystemService(NotificationManager.class);
        cookies = CookieManager.getInstance();
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(new NotificationChannel(SERVICE_CHANNEL,
                "Sweetbook background alerts", NotificationManager.IMPORTANCE_LOW));
            notifications.createNotificationChannel(new NotificationChannel(MESSAGE_CHANNEL,
                "Sweetbook messages", NotificationManager.IMPORTANCE_HIGH));
            notifications.createNotificationChannel(new NotificationChannel(CALL_CHANNEL,
                "Sweetbook incoming calls", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if ((intent != null && STOP.equals(intent.getAction())) || !settings.getBoolean(ENABLED,false)) {
            disable();
            return START_NOT_STICKY;
        }
        if (executor != null) return START_STICKY;
        Intent stop = new Intent(this,MessageAlerts.class).setAction(STOP);
        PendingIntent stopAction = PendingIntent.getService(this,0,stop,PendingIntent.FLAG_IMMUTABLE);
        Notification foreground = builder(SERVICE_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Sweetbook background alerts").setContentText("Checking for messages and calls")
            .setContentIntent(openChat(null,null)).setOngoing(true).setShowWhen(false)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Turn off",stopAction).build();
        startForeground(SERVICE_ID,foreground);
        running=active=true;
        executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(this::check,0,6,TimeUnit.SECONDS);
        return START_STICKY;
    }

    private void check() {
        if (!active) return;
        try {
            String cookiesForSite = cookies.getCookie(BASE);
            Matcher match = COOKIE.matcher(cookiesForSite == null ? "" : cookiesForSite);
            if (!match.find()) { signedOut(); return; }
            if (Build.VERSION.SDK_INT>=24&&!notifications.areNotificationsEnabled()){stopSelf();return;}
            long direct = settings.getLong("direct",-1);
            long group = settings.getLong("group",-1);
            HttpURLConnection connection = (HttpURLConnection) new URL(BASE +
                "/api/messenger/alerts?direct="+direct+"&group="+group).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(7500);
            connection.setReadTimeout(7500);
            connection.setRequestProperty("Cookie",match.group(1));
            connection.setRequestProperty("Accept","application/json");
            try {
                int code = connection.getResponseCode();
                if (code == 401) { signedOut(); return; }
                if (code != 200 || !active) return;
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null && body.length() < 131072) body.append(line);
                }
                if (!active || !cookiesForSite.equals(cookies.getCookie(BASE)))return;
                JSONObject result = new JSONObject(body.toString());
                String account = result.getString("account");
                String previous = settings.getString("account","");
                if (!active) return;
                if (!previous.isEmpty() && !previous.equals(account)) {
                    notifications.cancelAll();
                    settings.edit().putString("account",account).remove("direct").remove("group").apply();
                    lastCall = "";
                    return;
                }
                notifyCall(result.optJSONObject("incoming"));
                notifyMessages(result.optJSONArray("direct"),false);
                notifyMessages(result.optJSONArray("groups"),true);
                if (active) settings.edit().putString("account",account)
                    .putLong("direct",result.getLong("directCursor")).putLong("group",result.getLong("groupCursor")).apply();
            } finally { connection.disconnect(); }
        } catch (Exception transientFailure) {
            // Keep the current cursor and retry on the next check.
        }
    }

    private void notifyMessages(JSONArray messages, boolean group) throws Exception {
        if (messages == null || !active) return;
        for (int i=0;i<messages.length();i++) {
            if (!active) return;
            JSONObject event = messages.getJSONObject(i);
            String target = event.optString(group ? "chat" : "peer");
            if (!ID.matcher(target).matches()) continue;
            boolean pending = event.optBoolean("pending") || event.optInt("pending",0)==1;
            String message = pending ? "New message request" : (group ? event.optString("sender") + ": " : "") + event.optString("body");
            Notification.Builder notice = builder(MESSAGE_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(event.optString("name","Sweetbook")).setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
                .setContentIntent(openChat(group ? "group" : "peer",target)).setAutoCancel(true);
            if(Build.VERSION.SDK_INT>=30 && !pending){
                try { addBubble(notice,event,group,target,message); }
                catch (RuntimeException unavailable) { /* Keep normal message notifications available. */ }
            }
            Notification notification=notice.build();
            notifications.notify((group ? "group:" : "direct:")+target,1,notification);
        }
    }

    @android.annotation.TargetApi(30)
    private void addBubble(Notification.Builder notice,JSONObject event,boolean group,String target,String body) {
        String kind=group?"group":"peer";
        String title=event.optString("name","Sweetbook");
        String shortcutId=kind+"-"+target;
        Uri url=Uri.parse(BASE+CHAT).buildUpon().appendQueryParameter(kind,target).build();
        Intent bubble=new Intent(this,ChatBubbleActivity.class).setAction(Intent.ACTION_VIEW).setData(url);
        int flags=PendingIntent.FLAG_UPDATE_CURRENT;
        if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
        PendingIntent expanded=PendingIntent.getActivity(this,0,bubble,flags);
        android.graphics.drawable.Icon icon=android.graphics.drawable.Icon.createWithResource(this,getApplicationInfo().icon);
        android.app.Person contact=new android.app.Person.Builder().setKey(shortcutId)
            .setName(title).setIcon(icon).build();
        android.content.pm.ShortcutInfo shortcut=new android.content.pm.ShortcutInfo.Builder(this,shortcutId)
            .setShortLabel(title).setIcon(icon).setPerson(contact).setLongLived(true)
            .setIntent(new Intent(this,MainActivity.class).setAction(Intent.ACTION_VIEW).setData(url)).build();
        getSystemService(android.content.pm.ShortcutManager.class).pushDynamicShortcut(shortcut);
        android.app.Person sender=group ? new android.app.Person.Builder().setName(event.optString("sender",title)).build() : contact;
        Notification.MessagingStyle style=new Notification.MessagingStyle(new android.app.Person.Builder().setName("You").build())
            .setGroupConversation(group).addMessage(body,System.currentTimeMillis(),sender);
        if(group)style.setConversationTitle(title);
        notice.setStyle(style).setShortcutId(shortcutId)
            .setBubbleMetadata(new Notification.BubbleMetadata.Builder(expanded,icon).setDesiredHeight(530).build());
    }

    private void notifyCall(JSONObject event) {
        if (!active) return;
        if (event == null) {
            if (!lastCall.isEmpty()) notifications.cancel(CALL_ID);
            lastCall = "";
            return;
        }
        String id = event.optString("id");
        if (id.isEmpty() || id.equals(lastCall)) return;
        boolean video = "video".equals(event.optString("kind"));
        Notification.Builder notification = builder(CALL_CHANNEL).setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle(event.optString("name","Sweetbook"))
            .setContentText(video ? "Incoming video call" : "Incoming voice call")
            .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            .setContentIntent(openChat(null,null)).setAutoCancel(true);
        notification.addAction(android.R.drawable.ic_menu_call,"Open call",openChat(null,null));
        if (Build.VERSION.SDK_INT >= 26) notification.setTimeoutAfter(45000);
        notifications.notify(CALL_ID,notification.build());
        lastCall = id;
    }

    private PendingIntent openChat(String key,String value) {
        Uri.Builder link = Uri.parse(BASE+CHAT).buildUpon();
        if (key != null) link.appendQueryParameter(key,value);
        Intent intent = new Intent(this,MainActivity.class).setData(link.build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder builder(String channel) {
        return Build.VERSION.SDK_INT>=26 ? new Notification.Builder(this,channel) : new Notification.Builder(this);
    }

    private void signedOut() {
        if(!active)return;
        running=active=false;
        settings.edit().remove("account").remove("group").remove("direct").apply();
        notifications.cancelAll();
        stopSelf();
    }
    private void disable() {
        running=active=false;
        getSharedPreferences("alert-onboarding",MODE_PRIVATE).edit().putBoolean("offered",true).apply();
        settings.edit().clear().apply();
        stopSelf();
    }

    @Override public void onTimeout(int startId,int type){stopSelf();}
    @Override public void onDestroy() {
        running=active=false;
        if (executor != null) executor.shutdownNow();
        notifications.cancel(CALL_ID);
        notifications.cancel(SERVICE_ID);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
