package com.sweetbook.bubbles;

import android.app.Activity;
import android.os.Bundle;
import android.net.Uri;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.CookieManager;
import android.widget.Toast;

/** An embedded chat window backed by the same account cookies as the main activity. */
public final class ChatBubbleActivity extends MediaActivity {
    private final ChatSave chatSave=new ChatSave(this);
    private final MediaPicker mediaPicker=new MediaPicker();
    private WebView chat;
    private boolean permitted(Uri url) {
        return url!=null && MainActivity.isSweetbook(url);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri link=getIntent().getData();
        if(!permitted(link) || !"/chat".equals(link.getPath())) {finish();return;}
        chat=new WebView(this);
        setContentView(chat);
        WebSettings settings=chat.getSettings();
        settings.setUserAgentString(settings.getUserAgentString()+ChatSave.CAPABILITIES);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(chat,false);
        chat.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                return chatSave.navigate(view,request.getUrl(),request.isForMainFrame() && request.hasGesture()) || !permitted(request.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url){
                Uri target=Uri.parse(url);
                return chatSave.navigate(view,target,true) || !permitted(target);
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){
                mediaPicker.cancel();
            }
            @Override public void onPageFinished(WebView view,String url){
                if(url!=null && url.equals(view.getUrl()) && permitted(Uri.parse(url)) && "/chat".equals(Uri.parse(url).getPath()))
                    ChatSave.attachLegacyLinks(view);
            }
        });
        settings.setMediaPlaybackRequiresUserGesture(false);
        chatSave.listen(chat);
        chat.setWebChromeClient(new android.webkit.WebChromeClient(){
            @Override public boolean onJsPrompt(WebView v,String origin,String message,String value,android.webkit.JsPromptResult reply){
                return chatSave.handlePrompt(v,origin,message,value,reply) || super.onJsPrompt(v,origin,message,value,reply);
            }
            @Override public boolean onShowFileChooser(WebView view,android.webkit.ValueCallback<Uri[]> callback,FileChooserParams params){
                if(view.getUrl()==null || !permitted(Uri.parse(view.getUrl()))){
                    callback.onReceiveValue(null);
                    return true;
                }
                return mediaPicker.show(ChatBubbleActivity.this,callback,params);
            }
            @Override public void onPermissionRequest(android.webkit.PermissionRequest req){capture(req);}
            @Override public void onPermissionRequestCanceled(android.webkit.PermissionRequest req){
                if(req==callPermissionRequest)callPermissionRequest=null;
            }
        });
        chat.loadUrl(link.toString());
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(chatSave.result(request,result,data))return;
        String current=chat==null?null:chat.getUrl();
        mediaPicker.result(this,request,result,data,current!=null && permitted(Uri.parse(current)));
    }
    @Override public void onBackPressed(){if(chat!=null && chat.canGoBack())chat.goBack();else super.onBackPressed();}
    @Override protected void onDestroy(){mediaPicker.cancel();chatSave.cancel();cancelCapture();if(chat!=null)chat.destroy();super.onDestroy();}
}
