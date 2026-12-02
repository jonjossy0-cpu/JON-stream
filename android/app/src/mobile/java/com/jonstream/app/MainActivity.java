package com.jonstream.app;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.graphics.Color;
import android.graphics.Matrix;
import android.os.Build;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.TextureView;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import androidx.webkit.WebViewAssetLoader;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.webkit.JavascriptInterface;
import android.util.Rational;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.video.VideoFrameMetadataListener;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import android.media.MediaFormat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private WebView webView;
    private TextureView nativeVideoView;
    private ExoPlayer nativePlayer;
    private DefaultTrackSelector nativeTrackSelector;
    private final List<TrackRef> nativeVideoTracks = new ArrayList<>();
    private long nativeRenderedFrames = 0;
    private long nativeDroppedFrames = 0;
    private String nativeFit = "contain";
    private float nativeVolume = 1f;
    private boolean nativeMuted = false;
    private final Runnable nativeProgressRunnable = new Runnable(){@Override public void run(){if(nativePlayer!=null){sendNativeEvent("progress",null);handler.postDelayed(this,1000);}}};
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private WebChromeClient chromeClient;
    private static final String HOME = "https://appassets.androidplatform.net/assets/index.html";
    private WebViewAssetLoader assetLoader;
    private final StringBuilder numberBuffer = new StringBuilder();
    private final Handler handler = new Handler();
    private Runnable commitTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // Keep the screen awake while watching TV in the JON Stream app.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Keep the Android process alive while the WebView radio is playing in background.
        try {
            Intent serviceIntent = new Intent(this, BackgroundPlaybackService.class);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception ignored) {
        }

        root = new FrameLayout(this);
        root.setKeepScreenOn(true);
        nativeVideoView = new TextureView(this);
        nativeVideoView.setOpaque(false);
        nativeVideoView.setVisibility(View.GONE);
        root.addView(nativeVideoView, new FrameLayout.LayoutParams(1, 1));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.addJavascriptInterface(new NativeTVBridge(), "JONNativeTV");
        // Explicitly use the hardware-accelerated WebView compositor for TV video.
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.setKeepScreenOn(true);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus(View.FOCUS_DOWN);
        root.addView(webView, new FrameLayout.LayoutParams(-1, -1));

        WebView.setWebContentsDebuggingEnabled(false);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        webView.getSettings().setAllowFileAccess(false);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setSupportZoom(false);

        chromeClient = new WebChromeClient() {
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                root.addView(customView, new FrameLayout.LayoutParams(-1, -1));
                customView.setKeepScreenOn(true);
                webView.setVisibility(View.GONE);
                enterImmersive();
            }

            @Override public void onHideCustomView() {
                if (customView == null) return;
                root.removeView(customView);
                customView = null;
                webView.setVisibility(View.VISIBLE);
                if (customViewCallback != null) {
                    customViewCallback.onCustomViewHidden();
                    customViewCallback = null;
                }
                exitImmersive();
            }
        };
        webView.setWebChromeClient(chromeClient);

        assetLoader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
            .build();

        webView.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri=request.getUrl();
                String url=uri.toString();
                if(url.startsWith(HOME)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW,uri)); return true; }
                catch(Exception ignored) { return false; }
            }
        });

        setContentView(root);
        if (savedInstanceState != null && savedInstanceState.getBundle("webview_state") != null) {
            webView.restoreState(savedInstanceState.getBundle("webview_state"));
        } else {
            loadHome();
        }
    }


    private static final class TrackRef {
        final androidx.media3.common.TrackGroup group;
        final int trackIndex;
        TrackRef(androidx.media3.common.TrackGroup group,int trackIndex){this.group=group;this.trackIndex=trackIndex;}
    }

    private final class NativeTVBridge {
        @JavascriptInterface public boolean isSupported(String kind) {
            return "hls".equals(kind)||"dash".equals(kind)||"media".equals(kind);
        }
        @JavascriptInterface public void play(String url,String kind){runOnUiThread(()->startNativeTV(url,kind));}
        @JavascriptInterface public void stop(){runOnUiThread(()->stopNativeTV());}
        @JavascriptInterface public void playPause(String action){runOnUiThread(()->{if(nativePlayer==null)return;if("pause".equals(action))nativePlayer.pause();else nativePlayer.play();});}
        @JavascriptInterface public void setBounds(int x,int y,int width,int height,float scale){runOnUiThread(()->layoutNativeVideo(x,y,width,height,scale));}
        @JavascriptInterface public void seek(double seconds){runOnUiThread(()->{if(nativePlayer!=null)nativePlayer.seekTo(Math.max(0,(long)(seconds*1000)));});}
        @JavascriptInterface public void setVolume(float value){runOnUiThread(()->{if(nativePlayer!=null){nativeVolume=Math.max(0f,Math.min(1f,value));nativePlayer.setVolume(nativeMuted?0f:nativeVolume);}});}
        @JavascriptInterface public void setMuted(boolean muted){runOnUiThread(()->{if(nativePlayer!=null){nativeMuted=muted;nativePlayer.setVolume(nativeMuted?0f:nativeVolume);}});}
        @JavascriptInterface public void setSpeed(float speed){runOnUiThread(()->{if(nativePlayer!=null)nativePlayer.setPlaybackSpeed(Math.max(.25f,Math.min(4f,speed)));});}
        @JavascriptInterface public void setQuality(int index){runOnUiThread(()->selectNativeQuality(index));}
        @JavascriptInterface public void setFit(String fit){runOnUiThread(()->{nativeFit=fit==null?"contain":fit;applyNativeFit();});}
        @JavascriptInterface public void enterPictureInPicture(){runOnUiThread(()->{if(Build.VERSION.SDK_INT>=26&&nativePlayer!=null)try{enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16,9)).build());}catch(Exception ignored){}});}
    }

    private void startNativeTV(String url,String kind) {
        if(url==null||url.trim().isEmpty()){sendNativeEvent("error","Empty stream URL");return;}
        try {
            if(nativePlayer==null){
                DefaultLoadControl loadControl=new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15000,50000,2500,5000)
                    .setPrioritizeTimeOverSizeThresholds(true).build();
                nativeTrackSelector=new DefaultTrackSelector(this);
                nativePlayer=new ExoPlayer.Builder(this).setTrackSelector(nativeTrackSelector).setLoadControl(loadControl).build();
                nativePlayer.setVideoTextureView(nativeVideoView);
                nativePlayer.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true);
                nativePlayer.setHandleAudioBecomingNoisy(true);
                nativePlayer.addListener(new Player.Listener(){
                    @Override public void onPlaybackStateChanged(int state){
                        if(state==Player.STATE_BUFFERING)sendNativeEvent("buffering",null);
                        else if(state==Player.STATE_READY)sendNativeEvent(nativePlayer.getPlayWhenReady()?"playing":"ready",null);
                        else if(state==Player.STATE_ENDED)sendNativeEvent("ended",null);
                    }
                    @Override public void onIsPlayingChanged(boolean playing){sendNativeEvent(playing?"playing":(nativePlayer.getPlayWhenReady()?"buffering":"paused"),null);}
                    @Override public void onPlayerError(PlaybackException error){sendNativeEvent("error",error.getMessage());}
                    @Override public void onTracksChanged(Tracks tracks){publishNativeTracks(tracks);}
                    @Override public void onVideoSizeChanged(androidx.media3.common.VideoSize size){applyNativeFit();}
                });
                nativePlayer.addAnalyticsListener(new AnalyticsListener(){
                    @Override public void onDroppedVideoFrames(AnalyticsListener.EventTime eventTime,int droppedFrames,long elapsedMs){nativeDroppedFrames+=droppedFrames;}
                });
                nativePlayer.setVideoFrameMetadataListener(new VideoFrameMetadataListener(){
                    @Override public void onVideoFrameAboutToBeRendered(long presentationTimeUs,long releaseTimeNs,androidx.media3.common.Format format,MediaFormat mediaFormat){nativeRenderedFrames++;}
                });
            }
            nativeVideoView.setVisibility(View.VISIBLE);
            MediaItem.Builder item=new MediaItem.Builder().setUri(Uri.parse(url));
            if("hls".equals(kind))item.setMimeType(MimeTypes.APPLICATION_M3U8);
            else if("dash".equals(kind))item.setMimeType(MimeTypes.APPLICATION_MPD);
            handler.removeCallbacks(nativeProgressRunnable);
            nativePlayer.setMediaItem(item.build());nativePlayer.prepare();nativePlayer.play();
            handler.postDelayed(nativeProgressRunnable,1000);
            sendNativeEvent("buffering",null);
        } catch(Exception error){sendNativeEvent("error",error.getMessage());}
    }

    private void stopNativeTV(){
        handler.removeCallbacks(nativeProgressRunnable);
        if(nativePlayer!=null)try{nativePlayer.stop();nativePlayer.clearMediaItems();}catch(Exception ignored){}
        if(nativeVideoView!=null)nativeVideoView.setVisibility(View.GONE);
        nativeVideoTracks.clear();
    }

    private void layoutNativeVideo(int x,int y,int width,int height,float scale){
        if(nativeVideoView==null||root==null||webView==null)return;
        if(width<=0||height<=0){nativeVideoView.setVisibility(View.GONE);return;}
        int[] webPos=new int[2],rootPos=new int[2];webView.getLocationOnScreen(webPos);root.getLocationOnScreen(rootPos);
        float density=getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.max(1,Math.round(width*density)),Math.max(1,Math.round(height*density)));
        lp.leftMargin=webPos[0]-rootPos[0]+Math.round(x*density);lp.topMargin=webPos[1]-rootPos[1]+Math.round(y*density);
        nativeVideoView.setLayoutParams(lp);nativeVideoView.setVisibility(nativePlayer==null?View.GONE:View.VISIBLE);applyNativeFit();
    }

    private void applyNativeFit(){
        if(nativeVideoView==null||nativePlayer==null)return;
        androidx.media3.common.VideoSize size=nativePlayer.getVideoSize();
        float vw=nativeVideoView.getWidth(),vh=nativeVideoView.getHeight();
        if(size.width<=0||size.height<=0||vw<=0||vh<=0)return;
        float sx=vw/size.width,sy=vh/size.height;
        float scaleX=sx,scaleY=sy;
        if("contain".equals(nativeFit)){float sc=Math.min(sx,sy);scaleX=sc;scaleY=sc;}
        else if("cover".equals(nativeFit)){float sc=Math.max(sx,sy);scaleX=sc;scaleY=sc;}
        Matrix matrix=new Matrix();matrix.setScale(scaleX,scaleY);
        matrix.postTranslate((vw-size.width*scaleX)/2f,(vh-size.height*scaleY)/2f);nativeVideoView.setTransform(matrix);
    }

    private void selectNativeQuality(int index){
        if(nativePlayer==null||nativeTrackSelector==null)return;
        try{
            if(index<0){nativeTrackSelector.setParameters(nativeTrackSelector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO));return;}
            if(index>=nativeVideoTracks.size())return;
            TrackRef ref=nativeVideoTracks.get(index);
            nativeTrackSelector.setParameters(nativeTrackSelector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO).addOverride(new TrackSelectionOverride(ref.group,ref.trackIndex)));
        }catch(Exception ignored){}
    }

    private void publishNativeTracks(Tracks tracks){
        nativeVideoTracks.clear();JSONArray array=new JSONArray();
        for(Tracks.Group group:tracks.getGroups()){
            if(group.getType()!=C.TRACK_TYPE_VIDEO)continue;
            for(int i=0;i<group.length;i++){
                if(!group.isTrackSupported(i))continue;
                androidx.media3.common.Format f=group.getTrackFormat(i);nativeVideoTracks.add(new TrackRef(group.getMediaTrackGroup(),i));
                JSONObject item=new JSONObject();try{item.put("height",f.height);item.put("bitrate",f.bitrate);array.put(item);}catch(Exception ignored){}
            }
        }
        JSONObject payload=new JSONObject();try{payload.put("event","tracks");payload.put("tracks",array);}catch(Exception ignored){}evaluateNative(payload);
    }

    private void sendNativeEvent(String event,String message){
        if(nativePlayer==null)return;
        try{
            JSONObject p=new JSONObject();p.put("event",event);p.put("paused",!nativePlayer.getPlayWhenReady());
            p.put("ended",nativePlayer.getPlaybackState()==Player.STATE_ENDED);p.put("currentTime",nativePlayer.getCurrentPosition()/1000d);
            p.put("duration",nativePlayer.getDuration()==C.TIME_UNSET?JSONObject.NULL:nativePlayer.getDuration()/1000d);
            p.put("buffered",Math.max(0,(nativePlayer.getBufferedPosition()-nativePlayer.getCurrentPosition())/1000d));
            p.put("readyState",nativePlayer.getPlaybackState()==Player.STATE_READY?4:0);p.put("volume",nativeVolume);
            p.put("muted",nativeMuted);p.put("playbackRate",nativePlayer.getPlaybackParameters().speed);
            p.put("renderedFrames",nativeRenderedFrames);p.put("droppedFrames",nativeDroppedFrames);if(message!=null)p.put("message",message);
            evaluateNative(p);
        }catch(Exception ignored){}
    }

    private void evaluateNative(JSONObject payload){
        if(webView==null)return;final String json=payload.toString();
        runOnUiThread(()->{if(webView!=null)webView.evaluateJavascript("window.__jonNativePlayerEvent&&window.__jonNativePlayerEvent("+json+")",null);});
    }

    private void enterImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    private void exitImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    private void loadHome() {
        webView.loadUrl(HOME);
    }

    private boolean isOnline() {
        ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        Network n=cm.getActiveNetwork();
        if(n==null)return false;
        NetworkCapabilities c=cm.getNetworkCapabilities(n);
        return c!=null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
            int k=event.getKeyCode();

            // Numeric remote keys: 1-3 digit direct channel selection.
            if(k>=KeyEvent.KEYCODE_0 && k<=KeyEvent.KEYCODE_9) {
                addDigit(k-KeyEvent.KEYCODE_0);
                return true;
            }

            // TV channel rocker.
            if(k==KeyEvent.KEYCODE_CHANNEL_UP || k==KeyEvent.KEYCODE_PAGE_UP) { channelStep(1); return true; }
            if(k==KeyEvent.KEYCODE_CHANNEL_DOWN || k==KeyEvent.KEYCODE_PAGE_DOWN) { channelStep(-1); return true; }

            // OK/Enter: activate the currently focused TV control.
            if(k==KeyEvent.KEYCODE_ENTER || k==KeyEvent.KEYCODE_DPAD_CENTER) {
                if(numberBuffer.length()>0) {
                    commitNumber();
                } else {
                    runOnUiThread(()->webView.evaluateJavascript(
                        "(function(){var e=document.activeElement;if(e&&e!==document.body){e.click();}else{var x=document.querySelector('[data-tv-focus],button,a,[role=button]');if(x){x.focus();x.click();}}})()",
                        null));
                }
                return true;
            }

            // D-pad navigation is handled explicitly so Android TV remotes can
            // move between buttons, channel cards, filters and player controls.
            if(k==KeyEvent.KEYCODE_DPAD_UP) { moveFocus("up"); return true; }
            if(k==KeyEvent.KEYCODE_DPAD_DOWN) { moveFocus("down"); return true; }
            if(k==KeyEvent.KEYCODE_DPAD_LEFT) { moveFocus("left"); return true; }
            if(k==KeyEvent.KEYCODE_DPAD_RIGHT) { moveFocus("right"); return true; }

            // Common TV remote playback keys.
            if(k==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { mediaKey("playpause"); return true; }
            if(k==KeyEvent.KEYCODE_MEDIA_PLAY) { mediaKey("play"); return true; }
            if(k==KeyEvent.KEYCODE_MEDIA_PAUSE) { mediaKey("pause"); return true; }
            if(k==KeyEvent.KEYCODE_MEDIA_STOP) { mediaKey("stop"); return true; }
        }
        return super.dispatchKeyEvent(event);
    }

    private void moveFocus(String direction) {
        final String d=direction;
        runOnUiThread(()->webView.evaluateJavascript(
            "(function(){try{" +
            "var d='"+d+"';" +
            "var all=[...document.querySelectorAll('button,a,input,select,[tabindex]:not([tabindex=\"-1\"])')].filter(function(e){" +
            " if(e.disabled||e.hidden)return false; var s=getComputedStyle(e),r=e.getBoundingClientRect();" +
            " return s.display!=='none'&&s.visibility!=='hidden'&&r.width>1&&r.height>1;" +
            "});" +
            "if(!all.length)return;" +
            "var cur=document.activeElement;" +
            "if(!cur||all.indexOf(cur)<0){cur=document.querySelector('[data-tv-focus]')||all[0];cur.focus();cur.scrollIntoView({block:'nearest',inline:'nearest'});return;}" +
            "var cr=cur.getBoundingClientRect(),cx=cr.left+cr.width/2,cy=cr.top+cr.height/2,best=null,bestScore=1e18;" +
            "all.forEach(function(e){if(e===cur)return;var r=e.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2,dx=x-cx,dy=y-cy;" +
            "var ok=(d==='up'&&dy<-4)||(d==='down'&&dy>4)||(d==='left'&&dx<-4)||(d==='right'&&dx>4);if(!ok)return;" +
            "var primary=(d==='up'||d==='down')?Math.abs(dy):Math.abs(dx),cross=(d==='up'||d==='down')?Math.abs(dx):Math.abs(dy);" +
            "var score=primary+cross*1.8;if(score<bestScore){bestScore=score;best=e;}});" +
            "if(best){best.focus();best.scrollIntoView({block:'nearest',inline:'nearest'});}"+
            "}catch(e){}})()",
            null));
    }

    private void mediaKey(String action) {
        final String a=action;
        runOnUiThread(()->webView.evaluateJavascript(
            "(function(){var v=document.querySelector('video,audio');if(!v)return;" +
            "if('"+a+"'==='playpause'){v.paused?v.play():v.pause();}" +
            "else if('"+a+"'==='play'){v.play();}" +
            "else if('"+a+"'==='pause'){v.pause();}" +
            "else if('"+a+"'==='stop'){v.pause();v.currentTime=0;}" +
            "})()",
            null));
    }

    private void addDigit(int digit) {
        if(numberBuffer.length()>=3) numberBuffer.setLength(0);
        numberBuffer.append(digit);
        if(commitTask!=null) handler.removeCallbacks(commitTask);
        commitTask=this::commitNumber;
        handler.postDelayed(commitTask,1500);
    }

    private void commitNumber() {
        if(commitTask!=null) handler.removeCallbacks(commitTask);
        if(numberBuffer.length()==0)return;
        final String s=numberBuffer.toString();
        numberBuffer.setLength(0);
        runOnUiThread(()->webView.evaluateJavascript(
            "(function(){try{var n="+s+";var a=(typeof tvChannels!=='undefined'&&Array.isArray(tvChannels))?tvChannels:[];if(n<1||n>a.length)return;var ch=a[n-1];if(ch&&typeof playTVStream==='function')playTVStream(ch.url,ch.name,n-1);}catch(e){}})();",null));
    }

    private void channelStep(int direction) {
        runOnUiThread(()->webView.evaluateJavascript(
            "(function(){try{var a=(typeof tvChannels!=='undefined'&&Array.isArray(tvChannels))?tvChannels:[];if(!a.length)return;var cur=(typeof currentTV!=='undefined')?currentTV:null;var i=cur?a.indexOf(cur):-1;if(i<0)i="+direction+"<0?0:-1;var n=(i+"+direction+"+a.length)%a.length;var ch=a[n];if(ch&&typeof playTVStream==='function')playTVStream(ch.url,ch.name,n);}catch(e){}})();",null));
    }

    @Override
    protected void onResume() {
        super.onResume();
        keepScreenAwake();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) keepScreenAwake();
    }

    private void keepScreenAwake() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (root != null) root.setKeepScreenOn(true);
        if (webView != null) webView.setKeepScreenOn(true);
        if (customView != null) customView.setKeepScreenOn(true);
    }

    @Override public void onBackPressed() {
        if(customView != null) {
            if(chromeClient != null) chromeClient.onHideCustomView();
            return;
        }
        if(webView!=null&&webView.canGoBack())webView.goBack(); else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        Bundle webState = new Bundle();
        if (webView != null) webView.saveState(webState);
        outState.putBundle("webview_state", webState);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if(nativePlayer!=null){nativePlayer.release();nativePlayer=null;}
        if(webView!=null){webView.stopLoading();webView.destroy();}
        super.onDestroy();
    }
}