package com.sweetbook.bubbles;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PersistableBundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.util.regex.Pattern;

public final class UploadStore {
    static final String ORIGIN = "https://sweetbook.sweetbookjva.workers.dev";
    private static final int LIMIT = 25 * 1024 * 1024 + 32768;
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private final Context context;
    private final SharedPreferences prefs;

    UploadStore(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences("sweetbook-upload-queue",Context.MODE_PRIVATE);
    }

    static boolean validId(String value) { return value != null && ID.matcher(value).matches(); }

    File file(String id) {
        if (!validId(id)) throw new IllegalArgumentException();
        return new File(context.getFilesDir(),"upload-" + id);
    }

    JSONObject entry(String owner) {
        if (!validId(owner)) return new JSONObject();
        try { return new JSONObject(prefs.getString(owner,"{}")); }
        catch (Exception badState) { return new JSONObject(); }
    }

    private boolean save(String owner, JSONObject job) { return prefs.edit().putString(owner,job.toString()).commit(); }

    boolean update(String owner,String id,String state,int progress,String message) {
        synchronized (UploadStore.class) {
            JSONObject job=entry(owner);
            if (!id.equals(job.optString("id"))) return false;
            try {
                job.put("state",state).put("progress",progress).put("message",message);
                return save(owner,job);
            } catch (Exception badState) { return false; }
        }
    }

    @JavascriptInterface public String status(String owner) { return entry(owner).toString(); }

    @JavascriptInterface public boolean begin(String owner,String id,String boundary,int length,boolean day) {
        synchronized (UploadStore.class) {
            if (!validId(owner) || !validId(id) || boundary==null || !boundary.matches("Sweetbook-[0-9a-f-]{36}")
                    || length<1 || length>LIMIT) return false;
            JSONObject old=entry(owner);
            String stage=old.optString("state");
            if ("queued".equals(stage) || "uploading".equals(stage) || "retrying".equals(stage) || "failed".equals(stage)) return false;
            if ("staging".equals(stage) && validId(old.optString("id"))) file(old.optString("id")).delete();
            try {
                if (!file(id).createNewFile()) return false;
                int jobId=prefs.getInt("next-job",1100);
                JSONObject job=new JSONObject().put("id",id).put("jobId",jobId).put("boundary",boundary)
                    .put("length",length).put("day",day).put("state","staging");
                if (prefs.edit().putInt("next-job",jobId+1).putString(owner,job.toString()).commit()) return true;
                file(id).delete();
            } catch (Exception failed) {}
            return false;
        }
    }

    @JavascriptInterface public boolean append(String owner,String id,String data) {
        synchronized (UploadStore.class) {
            JSONObject job=entry(owner);
            if (!validId(id) || !id.equals(job.optString("id")) || !"staging".equals(job.optString("state"))
                    || data==null || data.length()>180000) return false;
            try {
                byte[] bytes=Base64.decode(data,Base64.NO_WRAP);
                File target=file(id);
                if (target.length()+bytes.length>job.optInt("length")) return false;
                try (FileOutputStream output=new FileOutputStream(target,true)) { output.write(bytes); }
                return true;
            } catch (Exception failed) { return false; }
        }
    }

    @JavascriptInterface public boolean enqueue(String owner,String id) {
        synchronized (UploadStore.class) {
            JSONObject job=entry(owner);
            if (!validId(id) || !id.equals(job.optString("id")) || !"staging".equals(job.optString("state"))
                    || file(id).length()!=job.optInt("length")) return false;
            try (FileOutputStream data=new FileOutputStream(file(id),true)) { data.getFD().sync(); }
            catch (Exception failure) { return false; }
            return schedule(owner,job);
        }
    }

    @JavascriptInterface public boolean retry(String owner,String id) {
        synchronized (UploadStore.class) {
            JSONObject job=entry(owner);
            return validId(id) && id.equals(job.optString("id")) && "failed".equals(job.optString("state"))
                && file(id).length()==job.optInt("length") && schedule(owner,job);
        }
    }

    private boolean schedule(String owner,JSONObject job) {
        String id=job.optString("id");
        if (!update(owner,id,"queued",0,"")) return false;
        PersistableBundle extras=new PersistableBundle();
        extras.putString("owner",owner);
        extras.putString("id",id);
        JobInfo info=new JobInfo.Builder(job.optInt("jobId"),new ComponentName(context,UploadJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setBackoffCriteria(15000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).setExtras(extras).build();
        try {
            if (context.getSystemService(JobScheduler.class).schedule(info)==JobScheduler.RESULT_SUCCESS) return true;
        } catch (RuntimeException unavailable) {}
        update(owner,id,"failed",0,"Could not schedule the upload. Try again.");
        return false;
    }

    @JavascriptInterface public void discard(String owner,String id) {
        synchronized (UploadStore.class) {
            JSONObject job=entry(owner);
            if (!validId(id) || !id.equals(job.optString("id"))) return;
            String stage=job.optString("state");
            if ("staging".equals(stage) || "failed".equals(stage) || "done".equals(stage)) {
                if (prefs.edit().remove(owner).commit()) file(id).delete();
            }
        }
    }
}
