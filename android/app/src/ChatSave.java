package com.sweetbook.bubbles;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.webkit.WebView;
import android.net.Uri;
import android.webkit.CookieManager;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

/** User-selected SAF destination. No storage permissions, session URLs or APK launch. */
final class ChatSave {
    static final String CAPABILITIES=" SweetbookMultiPicker/1 SweetbookFiles/1 SweetbookBrowser/1";
    private static final String HOST=MainActivity.HOST;

    static void attachLegacyLinks(WebView view){
        // Capture each tap without permanently rewriting the original link.
        view.evaluateJavascript(
            "(()=>{if(window.__momoBrowser)return;window.__momoBrowser=true;"+
            "document.addEventListener('click',e=>{const a=e.target.closest('a.chat-download');"+
            "if(!a||!e.isTrusted||a.origin!==location.origin)return;"+
            "const m=a.pathname.match(/^[/](api[/]messenger[/]attachments|attachment-download)[/]((?:direct|group)[/][1-9][0-9]{0,15}(?:[/][1-9])?)$/);"+
            "if(!m||a.search!==(m[1]==='attachment-download'?'':'?download=1'))return;"+
            "const path='/api/messenger/attachments/'+m[2];"+
            "const name=a.download||a.closest('.momo-file')?.querySelector('strong')?.textContent||'Attachment';"+
            "const ok=window.prompt('SweetBook.save/1',path+'?name='+encodeURIComponent(name));"+
            "e.stopImmediatePropagation();if(ok==='handled'){e.preventDefault();return;}"+
            "a.removeAttribute('download');a.href='/attachment-download/'+m[2]},true)})()",null);
    }

    private static boolean trusted(WebView v){
        String current=v.getUrl();
        return current!=null && MainActivity.isSweetbook(Uri.parse(current));
    }
    private static boolean valid(String path){
        return path!=null && path.matches("/api/messenger/attachments/(direct|group)/[1-9][0-9]{0,15}(/[1-9])?");
    }

    boolean handlePrompt(WebView v,String origin,String message,String value,android.webkit.JsPromptResult reply){
        if(!"SweetBook.save/1".equals(message))return false;
        if(!trusted(v)||origin==null||!MainActivity.isSweetbook(Uri.parse(origin))||value==null||value.length()>4096){
            reply.cancel();return true;
        }
        Uri request=Uri.parse("sweetbook-save://files"+value);
        if(!"files".equals(request.getEncodedAuthority())||!valid(request.getEncodedPath())){
            reply.cancel();return true;
        }
        reply.confirm("handled");
        v.post(()->{if(trusted(v) && !activity.isFinishing() && !activity.isDestroyed()) offer(v,request);});
        return true;
    }

    void listen(WebView view){
        view.setDownloadListener((url,agent,disposition,mime,length)->{
            Uri uri=Uri.parse(url);
            if(!trusted(view)||!MainActivity.isSweetbook(uri)||!valid(uri.getEncodedPath()))return;
            String name=android.webkit.URLUtil.guessFileName(url,disposition,mime);
            offer(view,Uri.parse("sweetbook-save://files"+uri.getEncodedPath()+"?name="+Uri.encode(name)));
        });
    }

    private android.app.AlertDialog options;
    private void offer(WebView view,Uri request){
        if(options!=null && options.isShowing())return;
        String path=request.getEncodedPath();
        if(!valid(path))return;
        String name=request.getQueryParameter("name");
        String label=name==null?"Attachment":name.replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
        options=new android.app.AlertDialog.Builder(activity)
            .setTitle("Download attachment")
            .setMessage(label+"\n\nSave with your Sweet Book session or open the download page in your browser.")
            .setPositiveButton("Save to Files",(dialog,which)->{if(trusted(view))choose(HOST,request);})
            .setNeutralButton("Browser",(dialog,which)->navigate(view,Uri.parse("https://"+HOST+path.replace("/api/messenger/attachments/","/attachment-download/")),true))
            .setNegativeButton("Cancel",null).show();
    }

    boolean navigate(WebView browser,Uri url,boolean userNavigation){
        if (MainActivity.isSweetbook(url) && url.getEncodedPath()!=null &&
                url.getEncodedPath().matches("/attachment-download/(direct|group)/[1-9][0-9]{0,15}(/[1-9])?")) {
            if (userNavigation && browser.getUrl()!=null && MainActivity.isSweetbook(Uri.parse(browser.getUrl()))) {
                // Only pass the canonical page URL. No session identifiers or raw files.
                Uri page=Uri.parse("https://"+HOST+url.getEncodedPath());
                Intent open=new Intent(Intent.ACTION_VIEW,page).addCategory(Intent.CATEGORY_BROWSABLE);
                try { activity.startActivity(open.setPackage("com.android.chrome")); }
                catch (ActivityNotFoundException | SecurityException unavailable) {
                    try { activity.startActivity(open.setPackage(null)); }
                    catch (ActivityNotFoundException | SecurityException missing) {
                        android.widget.Toast.makeText(activity,"No browser available. Use Save to Files.",android.widget.Toast.LENGTH_LONG).show();
                    }
                }
            }else if(trusted(browser)){
                offer(browser,Uri.parse("sweetbook-save://files"+url.getEncodedPath().replace("/attachment-download/","/api/messenger/attachments/")+"?name=Attachment"));
            }
            return true;
        }
        if ("sweetbook-save".equals(url.getScheme())) {
            if(trusted(browser)){if(userNavigation)choose(HOST,url);else offer(browser,url);}
            return true;
        }
        return false;
    }
    private static final int REQUEST=0x3128;
    private final Activity activity;
    private String endpoint, initialCookie;
    private volatile boolean canceled;
    private volatile HttpsURLConnection transfer;
    private ProgressDialog progress;
    ChatSave(Activity activity){this.activity=activity;}
    private void note(String message){Toast.makeText(activity,message,Toast.LENGTH_LONG).show();}
    void choose(String host,Uri request){
        if(endpoint!=null){note("Finish the current save first.");return;}
        String path=request.getPath();
        if(!"files".equals(request.getHost())||path==null||
           !path.matches("/api/messenger/attachments/(direct|group)/[1-9][0-9]{0,15}(/[1-9])?"))return;
        String name=request.getQueryParameter("name");
        if(name==null||name.isEmpty())name="Attachment";
        name=name.replaceAll("[\\p{Cf}]","");
        endpoint="https://"+host+path+"?download=1";
        initialCookie=CookieManager.getInstance().getCookie(endpoint);
        if(initialCookie==null || initialCookie.isEmpty()){clear();note("Sign in to Sweet Book and try again.");return;}
        try{
            Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,name.replaceAll("[/\\\\\\p{Cntrl}]","_"));
            activity.startActivityForResult(pick,REQUEST);
        }catch(RuntimeException unavailable){clear();note("No Files app available. Try your browser.");}
    }
    boolean result(int request,int result,Intent data){
        if(request!=REQUEST)return false;
        if(endpoint==null||progress!=null)return true;
        final Uri output=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||output==null||!"content".equals(output.getScheme())){clear();return true;}
        final String url=endpoint,cookie=CookieManager.getInstance().getCookie(url);
        if(cookie==null||!cookie.equals(initialCookie)){clear();note("Session changed. Sign in and retry.");return true;}
        canceled=false;
        progress=new ProgressDialog(activity);
        progress.setTitle("Saving to Files");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMax(100);
        progress.setCanceledOnTouchOutside(false);
        progress.setButton(-2,"Cancel",(d,w)->cancel());
        progress.setOnCancelListener(d->cancel());progress.show();
        new Thread(()->save(url,cookie,output),"MomoFiles").start();
        return true;
    }
    private void save(String url,String cookie,Uri output){
        boolean ok=false;
        try{
            HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();transfer=c;
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(20000);c.setReadTimeout(45000);
            c.setRequestProperty("Cookie",cookie);c.setRequestProperty("Accept-Encoding","identity");
            if(canceled||c.getResponseCode()!=200||c.getHeaderField("Content-Disposition")==null)throw new IOException();
            long size=Long.parseLong(c.getHeaderField("Content-Length"));
            if(size<=0||size>1073741824L)throw new IOException();
            try(InputStream in=c.getInputStream();OutputStream out=activity.getContentResolver().openOutputStream(output,"wt")){
                if(out==null)throw new IOException();
                byte[] buffer=new byte[65536];long total=0;int previous=-1;
                for(int n;(n=in.read(buffer))!=-1;){
                    if(canceled||(total+=n)>size)throw new IOException();
                    out.write(buffer,0,n);
                    final int percent=(int)Math.min(99,total*100/size);
                    if(percent!=previous){previous=percent;activity.runOnUiThread(()->{if(progress!=null)progress.setProgress(percent);});}
                }
                if(total!=size||canceled)throw new IOException();
            }
            ok=true;
        }catch(Exception failure){/* Do not log private URLs or cookies. */}
        finally{
            if(transfer!=null)transfer.disconnect();transfer=null;
            final boolean done=ok;
            activity.runOnUiThread(()->{
                if(!activity.isDestroyed()){
                    if(progress!=null)progress.dismiss();
                    note(done?"100% · Saved to Files":(canceled?"Canceled":"Save failed")+". Remove any partial copy and tap Download to retry.");
                }
                clear();
            });
        }
    }
    void cancel(){
        canceled=true;
        final HttpsURLConnection c=transfer;
        if(c!=null)new Thread(c::disconnect).start();
    }
    private void clear(){endpoint=null;initialCookie=null;progress=null;}
}
