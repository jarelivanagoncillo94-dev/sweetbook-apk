package com.sweetbook.bubbles;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Build;
import android.webkit.CookieManager;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

public final class UploadJob extends JobService {
    private static final Pattern COOKIE=Pattern.compile("(?:^|;\\s*)(__Host-sweetbook=[a-fA-F0-9]{64})(?:;|$)");
    private static final class Transfer {
        final JobParameters params;
        final String owner,id;
        volatile HttpURLConnection connection;
        volatile boolean stopped;
        Transfer(JobParameters params) {
            this.params=params;
            owner=params.getExtras().getString("owner");
            id=params.getExtras().getString("id");
        }
    }
    private final ConcurrentHashMap<Integer,Transfer> transfers=new ConcurrentHashMap<>();
    private UploadStore store;
    private CookieManager cookies;

    @Override public void onCreate() {
        super.onCreate();
        store=new UploadStore(this);
        cookies=CookieManager.getInstance();
    }

    @Override public boolean onStartJob(JobParameters params) {
        Transfer transfer=new Transfer(params);
        if (!UploadStore.validId(transfer.id) || !UploadStore.validId(transfer.owner)) return false;
        JSONObject entry=store.entry(transfer.owner);
        if (!transfer.id.equals(entry.optString("id"))) return false;
        String state=entry.optString("state");
        if ("done".equals(state) || "failed".equals(state)) return false;
        transfers.put(params.getJobId(),transfer);
        new Thread(() -> upload(transfer,entry),"Sweetbook upload").start();
        return true;
    }

    private void upload(Transfer transfer,JSONObject entry) {
        boolean retry=true;
        boolean completed=false;
        try {
            Matcher auth=COOKIE.matcher(String.valueOf(cookies.getCookie(UploadStore.ORIGIN)));
            if (!auth.find()) {
                store.update(transfer.owner,transfer.id,"failed",0,"Sign in again to finish this upload.");
                retry=false;
                return;
            }
            File body=store.file(transfer.id);
            int size=entry.getInt("length");
            if (!body.exists() || body.length()!=size) {
                store.update(transfer.owner,transfer.id,"failed",0,"The queued file is missing. Choose it again.");
                retry=false;
                return;
            }
            URL url=new URL(UploadStore.ORIGIN+"/api/posts");
            HttpURLConnection connection=(HttpURLConnection)(Build.VERSION.SDK_INT>=28 && transfer.params.getNetwork()!=null
                ? transfer.params.getNetwork().openConnection(url) : url.openConnection());
            transfer.connection=connection;
            if (transfer.stopped) return;
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(60000);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(size);
            connection.setRequestProperty("Origin",UploadStore.ORIGIN);
            connection.setRequestProperty("Cookie",auth.group(1));
            connection.setRequestProperty("X-Sweetbook","1");
            connection.setRequestProperty("X-Sweetbook-Upload-Owner",transfer.owner);
            connection.setRequestProperty("X-Sweetbook-Upload-Id",transfer.id);
            connection.setRequestProperty("Content-Type","multipart/form-data; boundary="+entry.getString("boundary"));
            store.update(transfer.owner,transfer.id,"uploading",0,"");
            try (FileInputStream input=new FileInputStream(body);OutputStream output=connection.getOutputStream()) {
                byte[] bytes=new byte[32768];
                int total=0,lastProgress=0,count;
                while (!transfer.stopped && (count=input.read(bytes))!=-1) {
                    output.write(bytes,0,count);
                    total+=count;
                    int progress=(int)(100L*total/size);
                    if (progress-lastProgress>=5) {
                        store.update(transfer.owner,transfer.id,"uploading",progress,"");
                        lastProgress=progress;
                    }
                }
            }
            if (transfer.stopped) return;
            int code=connection.getResponseCode();
            if (code==201) {
                completed=store.update(transfer.owner,transfer.id,"done",100,"");
                retry=!completed;
            } else if (code!=408 && code!=429 && code<500) {
                String message=code==401 ? "Sign in again to finish this upload." : "Could not publish this post.";
                try (InputStream error=connection.getErrorStream()) {
                    if (error!=null) {
                        ByteArrayOutputStream collected=new ByteArrayOutputStream();
                        byte[] bytes=new byte[1024];
                        int read;
                        while (collected.size()<8192 && (read=error.read(bytes))!=-1) collected.write(bytes,0,read);
                        message=new JSONObject(new String(collected.toByteArray(),StandardCharsets.UTF_8)).optString("error",message);
                    }
                } catch (Exception ignored) {}
                store.update(transfer.owner,transfer.id,"failed",0,message);
                retry=false;
            }
        } catch (Exception transientFailure) {
            // Android will reschedule the same upload ID after a network failure.
        } finally {
            if (transfer.connection!=null) transfer.connection.disconnect();
            if (completed) store.file(transfer.id).delete();
            if (transfers.remove(transfer.params.getJobId(),transfer) && !transfer.stopped) {
                if (retry) store.update(transfer.owner,transfer.id,"retrying",0,"");
                jobFinished(transfer.params,retry);
            }
        }
    }

    @Override public boolean onStopJob(JobParameters params) {
        Transfer transfer=transfers.remove(params.getJobId());
        if (transfer!=null) {
            transfer.stopped=true;
            if (transfer.connection!=null) transfer.connection.disconnect();
        }
        return true;
    }
}
