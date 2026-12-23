package com.sweetbook.bubbles;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
public final class ProfileLink extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Uri link=getIntent().getData();
        final String host="sweetbook.sweetbookjva.workers.dev";
        if (link!=null && link.isHierarchical() && ("https".equals(link.getScheme()) || "sweetbook".equals(link.getScheme())) && host.equals(link.getEncodedAuthority()) && "/p/".equals(link.getPath())) {
            String id=link.getQueryParameter("profile");
            if((id==null && "sweetbook".equals(link.getScheme())) || id!=null && id.matches("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")){
                Uri target=Uri.parse("https://"+host+"/app"+(id==null?"":"?profile="+id));
                try {
                    Intent original=new Intent(Intent.ACTION_VIEW,target)
                        .setClassName("com.sweetbook.online","com.sweetbook.online.MainActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(original);
                    finish();
                    return;
                } catch(android.content.ActivityNotFoundException | SecurityException unavailable) {
                    // Bubbles includes the full Sweet Book interface.
                }
                startActivity(new Intent(Intent.ACTION_VIEW,target,this,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        }
        finish();
    }
}
