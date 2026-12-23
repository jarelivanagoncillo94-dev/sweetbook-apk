package com.sweetbook.bubbles;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.webkit.PermissionRequest;
import java.util.ArrayList;

abstract class MediaActivity extends Activity {
    private static final int CAPTURE=2;
    PermissionRequest callPermissionRequest;
    void openAppSettings(){
        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package",getPackageName(),null)));}
        catch(android.content.ActivityNotFoundException e){
            android.widget.Toast.makeText(this,"Open Settings → Apps → Sweetbook Bubbles.",1).show();
        }
    }
    private String permission(String resource){
        if(PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource))return android.Manifest.permission.RECORD_AUDIO;
        if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource))return android.Manifest.permission.CAMERA;
        return null;
    }
    void capture(PermissionRequest request){
        if(!MainActivity.isSweetbook(request.getOrigin())||callPermissionRequest!=null||
           request.getResources().length==0||isFinishing()){request.deny();return;}
        ArrayList<String> missing=new ArrayList<>();
        for(String resource:request.getResources()){
            String p=permission(resource);
            if(p==null){request.deny();return;}
            if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED&&!missing.contains(p))missing.add(p);
        }
        if(missing.isEmpty()){request.grant(request.getResources());return;}
        callPermissionRequest=request;
        requestPermissions(missing.toArray(new String[0]),CAPTURE);
    }
    void cancelCapture(){
        if(callPermissionRequest!=null){PermissionRequest req=callPermissionRequest;callPermissionRequest=null;req.deny();}
    }
    @Override public void onRequestPermissionsResult(int code,String[] asked,int[] results){
        super.onRequestPermissionsResult(code,asked,results);
        if(code!=CAPTURE||callPermissionRequest==null)return;
        PermissionRequest request=callPermissionRequest;callPermissionRequest=null;
        if(results.length==0||isFinishing()){request.deny();return;}
        for(String resource:request.getResources()){
            String p=permission(resource);
            if(p==null||checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED){
                request.deny();
                if(p!=null&&!shouldShowRequestPermissionRationale(p)){
                    String label=android.Manifest.permission.CAMERA.equals(p)?"Camera":"Microphone";
                    new AlertDialog.Builder(this).setTitle(label+" access is off")
                      .setMessage("To use this feature, allow "+label+" in Permissions, then try again.")
                      .setNegativeButton("Not now",null).setPositiveButton("Open settings",(d,b)->openAppSettings()).show();
                }
                return;
            }
        }
        request.grant(request.getResources());
    }
}
