package com.sweetbook.bubbles;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.widget.ImageView;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public final class MainActivity extends MediaActivity {
    static final String HOST = "sweetbook.sweetbookjva.workers.dev";
    private static final boolean MESSENGER = MainActivity.class.getPackage().getName().equals("com.sweetbook.messenger");
    private static final String HOME = "https://" + HOST + (MESSENGER ? "/messages?launch=134" : "/app?launch=136");

    private static final int ALERT_PERMISSION = 3;

    private WebView browser;
    private ProgressBar progress;
    private View fullView;
    private WebChromeClient.CustomViewCallback fullCallback;
    private int previousOrientation, previousUi;
    private void exitMovie() {
        if(fullView==null) return;
        ((FrameLayout)fullView.getParent()).removeView(fullView);
        fullView=null;
        browser.setVisibility(View.VISIBLE);
        getWindow().getDecorView().setSystemUiVisibility(previousUi);
        setRequestedOrientation(previousOrientation);
        WebChromeClient.CustomViewCallback cb=fullCallback;
        fullCallback=null;
        cb.onCustomViewHidden();
    }
    private LinearLayout offline;
    private LinearLayout welcome;
    private ObjectAnimator welcomeAnimation;
    private long welcomeStarted;
    private final MediaPicker mediaPicker = new MediaPicker();
    private final ChatSave chatSave = new ChatSave(this);
    private String lastPage = HOME;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(0xff6d3f87);
        getWindow().setNavigationBarColor(0xff6d3f87);

        FrameLayout root = new FrameLayout(this);
        browser = new WebView(this);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        root.addView(progress, new FrameLayout.LayoutParams(-1, 8, Gravity.TOP));
        offline = connectionView();
        root.addView(offline, new FrameLayout.LayoutParams(-1, -1));
        welcome = welcomeView();
        root.addView(welcome, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        welcomeStarted = SystemClock.elapsedRealtime();
        welcome.postDelayed(this::dismissWelcome, 5500);

        WebSettings settings = browser.getSettings();
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            settings.setUserAgentString(settings.getUserAgentString() + " SweetbookAndroid/" + version + ChatSave.CAPABILITIES);
        } catch (PackageManager.NameNotFoundException ignored) {
            // The web build remains visible in About.
        }
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        browser.addJavascriptInterface(new UploadStore(this), "SweetbookUploadQueue");
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);
        browser.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleNavigation(request.getUrl(), request.isForMainFrame() && request.hasGesture());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(Uri.parse(url), true);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageReady=false;
                mediaPicker.cancel();
                browser.removeCallbacks(checkAlerts);
                cancelCapture();
                if (isSweetbook(Uri.parse(url))) lastPage = url;
                offline.setVisibility(View.GONE);
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view,String url){
                Uri page=Uri.parse(url);
                String path=page.getPath();
                if (android.os.Build.VERSION.SDK_INT>=30 && isSweetbook(page) && "/account".equals(path) && url.equals(view.getUrl()) && Fingerprint.ready(MainActivity.this)) view.evaluateJavascript("window.sweetBiometrics?.()",null);
                pageReady=isSweetbook(page)&&url.equals(view.getUrl())&&offline.getVisibility()!=View.VISIBLE&&
                    ("/app".equals(path)||"/chat".equals(path)||"/messages".equals(path));
                if(isSweetbook(page) && url.equals(view.getUrl())) ChatSave.attachLegacyLinks(view);
                scheduleAlerts();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError failure) {
                if (request.isForMainFrame()) {
                    progress.setVisibility(View.GONE);
                    offline.setVisibility(View.VISIBLE);
                    dismissWelcome();
                }
            }
        });
        chatSave.listen(browser);
        browser.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsPrompt(WebView v,String origin,String message,String value,android.webkit.JsPromptResult reply){
                return chatSave.handlePrompt(v,origin,message,value,reply) || super.onJsPrompt(v,origin,message,value,reply);
            }
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if(fullView!=null){ callback.onCustomViewHidden();return; }
                previousOrientation=getRequestedOrientation();
                previousUi=getWindow().getDecorView().getSystemUiVisibility();
                fullView=view;fullCallback=callback;
                view.setBackgroundColor(Color.BLACK);
                root.addView(view,new FrameLayout.LayoutParams(-1,-1));
                browser.setVisibility(View.INVISIBLE);
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
            @Override public void onHideCustomView(){exitMovie();}
            @Override
            public void onProgressChanged(WebView view, int percent) {
                progress.setProgress(percent);
                if (percent == 100) dismissWelcome();
                progress.setVisibility(percent == 100 || offline.getVisibility() == View.VISIBLE
                    ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (view.getUrl()==null || !isSweetbook(Uri.parse(view.getUrl()))) {
                    callback.onReceiveValue(null);
                    return true;
                }
                return mediaPicker.show(MainActivity.this, result -> {
                    callback.onReceiveValue(result);
                    // Some WebViews omit "cancel" on a null result. Never inject file data.
                    if (result==null && pageReady && view.getUrl()!=null && isSweetbook(Uri.parse(view.getUrl())))
                        view.evaluateJavascript("window.dispatchEvent(new Event('sweetbook-picker-empty'))",null);
                }, params);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                if(askingAlerts||alertDialog!=null){request.deny();return;}
                capture(request);
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (callPermissionRequest == request) callPermissionRequest = null;
            }
        });
        browser.loadUrl(launchUrl(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri data = intent.getData();
        if (data != null && isSweetbook(data) && ("/app".equals(data.getPath()) || "/chat".equals(data.getPath()) || "/messages".equals(data.getPath()))) {
            String target = launchUrl(intent);
            if (!target.equals(lastPage)) browser.loadUrl(target);
        }
    }

    private static String launchUrl(Intent intent) {
        Uri data = intent.getData();
        if (data != null && isSweetbook(data) && ("/app".equals(data.getPath()) || "/chat".equals(data.getPath()) || "/messages".equals(data.getPath()))) {
            return data.toString();
        }
        return HOME;
    }

    private boolean resumed, pageReady, askingAlerts;
    private android.app.AlertDialog alertDialog;
    private static final String POST = "android.permission.POST_NOTIFICATIONS";
    private android.content.SharedPreferences choice() {
        return getSharedPreferences("alert-onboarding",MODE_PRIVATE);
    }
    private android.content.SharedPreferences alerts(){
        return getSharedPreferences(MessageAlerts.PREFS,MODE_PRIVATE);
    }
    private boolean signedIn(){
        String cookie=CookieManager.getInstance().getCookie("https://"+HOST);
        return cookie!=null && MessageAlerts.COOKIE.matcher(cookie).find();
    }
    private boolean callChannelBlocked(){
        if(android.os.Build.VERSION.SDK_INT<26)return false;
        android.app.NotificationChannel channel=getSystemService(android.app.NotificationManager.class)
            .getNotificationChannel(MessageAlerts.CALL_CHANNEL);
        return channel!=null && channel.getImportance()==android.app.NotificationManager.IMPORTANCE_NONE;
    }
    private boolean appBlocked(){
        return android.os.Build.VERSION.SDK_INT>=24 &&
            !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
    }
    private boolean needsPermission(){
        return android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(POST)!=PackageManager.PERMISSION_GRANTED;
    }
    private final Runnable checkAlerts=()->{
        if(!resumed||!pageReady||isFinishing()||isDestroyed()||askingAlerts||callPermissionRequest!=null||
           alertDialog!=null||mediaPicker.active()||!signedIn())return;
        boolean enabled=alerts().getBoolean(MessageAlerts.ENABLED,false);
        if(enabled || choice().getBoolean("pendingSettings",false)){
            choice().edit().putBoolean("offered",true).remove("pendingSettings").apply();
            if(!needsPermission()&&!appBlocked()&&!callChannelBlocked())startAlerts(false);
            else if(enabled)showBlockedOnce();
        }else if(!choice().getBoolean("offered",false)){
            showAlertSettings();
        }
    };
    private void scheduleAlerts(){
        browser.removeCallbacks(checkAlerts);
        if(resumed&&pageReady)browser.postDelayed(checkAlerts,1200);
    }
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
        scheduleAlerts();
    }
    @Override protected void onPause(){
        resumed=false;
        browser.removeCallbacks(checkAlerts);
        super.onPause();
    }
    private void showBlockedOnce(){
        if(!choice().getBoolean("blockedNotice",false)){
            choice().edit().putBoolean("blockedNotice",true).apply();
            showAlertSettings();
        }
    }
    private void showAlertSettings() {
        if(alertDialog!=null||askingAlerts)return;
        if(!signedIn()){hint("Log in to Sweet Book first.");return;}
        boolean enabled=alerts().getBoolean(MessageAlerts.ENABLED,false);
        boolean blocked=callChannelBlocked()||(!needsPermission()&&appBlocked())||
            (needsPermission()&&choice().getBoolean("requested",false)&&!shouldShowRequestPermissionRationale(POST));
        choice().edit().putBoolean("offered",true).apply();
        android.app.AlertDialog.Builder dialog = new android.app.AlertDialog.Builder(this)
            .setTitle(blocked?"Call alerts are blocked":enabled?"Background alerts":"Get incoming calls outside Sweet Book?")
            .setMessage(blocked?"Android is blocking notifications. Open notification settings to allow alerts for this app and its incoming calls channel."
                :"Sweet Book can check for calls and messages while you use other apps. Tap an alert to open Messenger. A small notification stays visible while checking, which uses data and battery. You can turn this off in Menu → Background alerts.")
            .setNegativeButton(enabled?"Close":"Not now",null)
            .setPositiveButton(blocked?"Open settings":enabled?"Keep on":"Enable alerts",(ignored,button)->{
                if(blocked)openNotificationSettings();else enableAlerts();
            });
        if(enabled)dialog.setNeutralButton("Turn off",(ignored,button)->{
            choice().edit().remove("pendingSettings").apply();
            alerts().edit().clear().apply();
            stopService(new Intent(this,MessageAlerts.class));
        });
        alertDialog=dialog.create();
        alertDialog.setOnDismissListener(ignored->alertDialog=null);
        alertDialog.show();
    }
    private void hint(String text){
        android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_LONG).show();
    }
    private void openNotificationSettings(){
        choice().edit().putBoolean("pendingSettings",true).apply();
        if(android.os.Build.VERSION.SDK_INT>=26){
            boolean channel=callChannelBlocked()&&!appBlocked();
            Intent i=new Intent(channel?android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS:
                android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
              .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
            if(channel)i.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,MessageAlerts.CALL_CHANNEL);
            try{startActivity(i);return;}catch(ActivityNotFoundException unavailable){}
        }
        openAppSettings();
    }
    private void enableAlerts(){
        if(!signedIn())return;
        if(needsPermission()){
            askingAlerts=true;
            choice().edit().putBoolean("requested",true).apply();
            requestPermissions(new String[]{POST},ALERT_PERMISSION);
        }else if(appBlocked()||callChannelBlocked())openNotificationSettings();
        else startAlerts(true);
    }
    private void startAlerts(boolean notifyUser){
        if(!signedIn()||needsPermission()||appBlocked()||callChannelBlocked())return;
        choice().edit().remove("blockedNotice").apply();
        if(MessageAlerts.running && alerts().getBoolean(MessageAlerts.ENABLED,false))return;
        alerts().edit().putBoolean(MessageAlerts.ENABLED,true).apply();
        Intent service=new Intent(this,MessageAlerts.class);
        try{
            if(android.os.Build.VERSION.SDK_INT>=26)startForegroundService(service);
            else startService(service);
            if(notifyUser)hint("Call and message alerts enabled.");
        }catch(RuntimeException unavailable){
            hint("Could not start alerts. Try Menu → Background alerts.");
        }
    }

    private void openDialer(String phone) {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            android.widget.Toast.makeText(this, "No phone dialer is available on this device.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void askForPhoneNumber() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        input.setHint("Phone number");
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(20), dp(8), dp(20), 0);
        ImageView momo = new ImageView(this);
        momo.setImageResource(getResources().getIdentifier("momo_dialer", "drawable", getPackageName()));
        momo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        momo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(momo, new LinearLayout.LayoutParams(dp(88), dp(88)));
        content.addView(input, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle("Call a phone number")
            .setMessage("Uses your mobile voice service.")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open phone dialer", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(button -> {
                String phone = input.getText().toString().replaceAll("[ ().-]", "");
                if (!phone.matches("[+]?[0-9]{3,15}")) {
                    input.setError("Enter a valid phone number");
                    return;
                }
                dialog.dismiss();
                openDialer(phone);
            }));
        dialog.show();
    }

    private boolean handleNavigation(Uri url, boolean userNavigation) {
        if(chatSave.navigate(browser,url,userNavigation))return true;
        if ("tel".equals(url.getScheme())) {
            String phone = url.getSchemeSpecificPart();
            if (userNavigation && isSweetbook(Uri.parse(lastPage)) && phone != null &&
                    phone.matches("[+]?[0-9]{3,15}")) openDialer(phone);
            return true;
        }
        if (!isSweetbook(url)) return true;
        if(userNavigation && ((MESSENGER && "/app".equals(url.getPath())) || (!MESSENGER && "/messages".equals(url.getPath())))){
            String target=MESSENGER?"com.sweetbook.online":"com.sweetbook.messenger";
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,url).setClassName(target,target+".MainActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                return true;
            }catch(ActivityNotFoundException|SecurityException absent){return false;}
        }
        if ("/device-fingerprint".equals(url.getPath())) {
            if (android.os.Build.VERSION.SDK_INT>=30 && userNavigation && browser.getUrl()!=null && isSweetbook(Uri.parse(browser.getUrl())) && "/account".equals(Uri.parse(browser.getUrl()).getPath())) Fingerprint.prompt(this,browser,url);
            return true;
        }
        if ("/device-alerts".equals(url.getPath()) && userNavigation) {
            showAlertSettings();
            return true;
        }
        return false;
    }

    static boolean isSweetbook(Uri url) {
        return "https".equals(url.getScheme()) && HOST.equals(url.getHost()) &&
            (url.getPort() == -1 || url.getPort() == 443);
    }

    private LinearLayout welcomeView() {
        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.rgb(226, 247, 218));
        ImageView icon = new ImageView(this);
        icon.setImageResource(getApplicationInfo().icon);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int imageSize = dp(96);
        panel.addView(icon, new LinearLayout.LayoutParams(imageSize, imageSize));
        TextView text = new TextView(this);
        text.setText(MESSENGER?"Momo Messenger":"Welcome to Sweetbook");
        text.setTextColor(Color.rgb(106, 59, 133));
        text.setTextSize(21);
        text.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(16), dp(24), dp(16), 0);
        panel.addView(text);
        welcomeAnimation = ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, -dp(12));
        welcomeAnimation.setDuration(620);
        welcomeAnimation.setRepeatMode(ValueAnimator.REVERSE);
        welcomeAnimation.setRepeatCount(ValueAnimator.INFINITE);
        welcomeAnimation.setInterpolator(new DecelerateInterpolator());
        welcomeAnimation.start();
        return panel;
    }

    private int dp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }

    private void dismissWelcome() {
        if (welcome == null || welcome.getVisibility() != View.VISIBLE) return;
        long remaining = 760 - (SystemClock.elapsedRealtime() - welcomeStarted);
        if (remaining > 0) {
            welcome.postDelayed(this::dismissWelcome, remaining);
            return;
        }
        welcomeAnimation.cancel();
        welcome.setVisibility(View.GONE);
    }

    private LinearLayout connectionView() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(36, 36, 36, 36);
        panel.setBackgroundColor(Color.rgb(255, 240, 246));
        panel.setVisibility(View.GONE);
        TextView message = new TextView(this);
        message.setText("Sweetbook couldn’t connect. Check your internet connection and try again.");
        message.setTextColor(Color.rgb(85, 52, 82));
        message.setGravity(Gravity.CENTER);
        message.setTextSize(17);
        panel.addView(message);
        Button retry = new Button(this);
        retry.setText("Try again");
        retry.setOnClickListener(view -> browser.loadUrl(lastPage));
        panel.addView(retry);
        Button dial = new Button(this);
        dial.setText("Call a phone number");
        dial.setOnClickListener(view -> askForPhoneNumber());
        panel.addView(dial);
        return panel;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(chatSave.result(requestCode,resultCode,data))return;
        String current = browser.getUrl();
        mediaPicker.result(this,requestCode,resultCode,data,current!=null && isSweetbook(Uri.parse(current)));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == ALERT_PERMISSION) {
            askingAlerts=false;
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED){
                if(callChannelBlocked())showBlockedOnce();else startAlerts(true);
            }else hint("Alerts are off. You can enable them later in Messenger → Menu → Background alerts.");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        browser.saveState(state);
        super.onSaveInstanceState(state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if(fullView!=null){exitMovie();return;}
        if (browser.canGoBack()) browser.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        chatSave.cancel();
        exitMovie();
        mediaPicker.cancel();
        cancelCapture();
        if(alertDialog!=null)alertDialog.dismiss();
        welcomeAnimation.cancel();
        ((FrameLayout) browser.getParent()).removeView(browser);
        browser.destroy();
        super.onDestroy();
    }
}
