package com.sweetbook.bubbles;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient.FileChooserParams;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;

/** Only Android owns the chooser. WebView owns the single result callback. */
final class MediaPicker {
    private ValueCallback<Uri[]> pending;
    private boolean multiple;
    private int serial;
    private int request;
    boolean active() { return pending != null; }

    boolean show(Activity host, ValueCallback<Uri[]> callback, FileChooserParams params) {
        if (active()) {
            // Never redirect the first result to another input.
            callback.onReceiveValue(null);
            return true;
        }
        request = 0x4000 + (++serial & 0x1fff);
        pending = callback;
        try {
            multiple = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
            if (!multiple && (params.isCaptureEnabled() || params.getMode()!=FileChooserParams.MODE_OPEN)) {
                host.startActivityForResult(params.createIntent(), request);
            } else {
                Intent pick = documents(params.getAcceptTypes(), multiple);
                try {
                    host.startActivityForResult(pick, request);
                } catch (android.content.ActivityNotFoundException missing) {
                    pick.setAction(Intent.ACTION_GET_CONTENT);
                    host.startActivityForResult(pick, request);
                }
            }
        } catch (RuntimeException unavailable) {
            cancel();
        }
        return true;
    }

    static Intent documents(String[] accept, boolean many) {
        LinkedHashSet<String> types = new LinkedHashSet<>();
        if (accept != null) for (String entry : accept) {
            if (entry == null) continue;
            for (String raw : entry.split(",")) {
                String type = raw.trim().toLowerCase(Locale.ROOT);
                if (type.matches("[a-z0-9.+*-]+/[a-z0-9.+*-]+")) types.add(type);
            }
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        pick.setType(types.size()==1 ? types.iterator().next() : "*/*");
        if (types.size()>1 && !types.contains("*/*"))
            pick.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
        return pick;
    }

    static Uri[] collect(Activity host, Intent data, boolean many) {
        LinkedHashSet<Uri> ordered = new LinkedHashSet<>();
        ClipData clips = data.getClipData();
        if (clips != null) for (int i=0; i<clips.getItemCount(); i++) {
            Uri uri = clips.getItemAt(i).getUri();
            if (uri != null) ordered.add(uri);
        }
        if (data.getData()!=null) ordered.add(data.getData());
        ArrayList<Uri> files = new ArrayList<>();
        for (Uri uri : ordered) {
            // A picker can return arbitrary URIs. Reject local paths and ungranted content.
            if (!"content".equals(uri.getScheme()) || uri.getAuthority()==null ||
                host.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION)!=PackageManager.PERMISSION_GRANTED)
                throw new SecurityException();
            files.add(uri);
            if (!many) break;
        }
        return files.isEmpty() ? null : files.toArray(new Uri[0]);
    }

    boolean result(Activity host,int code,int status,Intent data,boolean trusted) {
        if (!active() || request!=code) return false;
        Uri[] result = null;
        try {
            if (trusted && status==Activity.RESULT_OK && data!=null)
                result=collect(host,data,multiple);
        } catch (RuntimeException badResult) {
            // Fail closed. Never log a URI, filename, session or private provider error.
            android.util.Log.w("SweetBookPicker","Unreadable result or missing URI grant");
        }
        finish(result);
        return true;
    }

    void cancel() { finish(null); }
    private void finish(Uri[] result) {
        ValueCallback<Uri[]> callback=pending;
        pending=null;
        if (callback!=null) callback.onReceiveValue(result);
    }
}
