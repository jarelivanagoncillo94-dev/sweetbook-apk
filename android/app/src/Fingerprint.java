package com.sweetbook.bubbles;
import android.app.Activity;
import android.hardware.biometrics.*;
import android.security.keystore.*;
import android.webkit.WebView;
import android.net.Uri;
import android.util.Base64;
import android.widget.Toast;
import java.security.*;

final class Fingerprint {
    static final String ALIAS="sweetbook.sign.1";
    static final int STRONG=BiometricManager.Authenticators.BIOMETRIC_STRONG;
    static boolean ready(Activity activity){
        return activity.getSystemService(BiometricManager.class).canAuthenticate(STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
    }
    static void prompt(Activity a,WebView web,Uri request){
        final String page=web.getUrl(),nonce=request.getQueryParameter("nonce");
        final boolean setup="setup".equals(request.getQueryParameter("task"));
        if(!setup&&(nonce==null||!nonce.matches("[0-9a-f]{64}")))return;
        new Thread(()->{
          try{
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(setup){
                KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
                generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true).build());
                generator.generateKeyPair();
            }
            Signature signer=Signature.getInstance("SHA256withRSA");
            signer.initSign((PrivateKey)store.getKey(ALIAS,null));
            final byte[] publicKey=store.getCertificate(ALIAS).getPublicKey().getEncoded();
            a.runOnUiThread(()->{
              if(a.isDestroyed()||a.isFinishing()||!page.equals(web.getUrl()))return;
              new BiometricPrompt.Builder(a).setTitle(setup?"Enable Sweetbook sign-in":"Sign in to Sweetbook")
                .setSubtitle(setup?"Replaces any previous fingerprint shortcut on this phone":"Confirm your identity on this phone")
                .setAllowedAuthenticators(STRONG).setNegativeButton("Cancel",a.getMainExecutor(),(d,i)->{}).build()
                .authenticate(new BiometricPrompt.CryptoObject(signer),new android.os.CancellationSignal(),a.getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback(){
                  public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                    try{
                      if(!page.equals(web.getUrl()))return;
                      Signature signature=result.getCryptoObject().getSignature();
                      signature.update((setup?"Sweetbook enrollment":"Sweetbook login "+nonce).getBytes("UTF-8"));
                      byte[] signed=signature.sign();
                      String data=Base64.encodeToString(setup?publicKey:signed,Base64.NO_WRAP);
                      web.evaluateJavascript("if(location.href==="+org.json.JSONObject.quote(page)+")window."+(setup?"sweetEnrolled":"sweetSigned")+"?.('"+data+"')",null);
                    }catch(Exception ex){fail(a);}
                  }
                });
            });
          }catch(Exception ex){a.runOnUiThread(()->fail(a));}
        }).start();
    }
    static void fail(Activity a){Toast.makeText(a,"Use your password and set up fingerprint sign-in again.",Toast.LENGTH_LONG).show();}
}
