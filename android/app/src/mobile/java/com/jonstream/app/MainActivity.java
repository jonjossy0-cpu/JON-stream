package com.jonstream.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.app.PictureInPictureParams;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.util.Rational;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebChromeClient;
import android.webkit.PermissionRequest;
import android.webkit.WebSettings;
import androidx.webkit.WebViewAssetLoader;
import android.webkit.WebView;
import android.webkit.WebBackForwardList;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONObject;
import android.webkit.WebViewClient;
import android.webkit.RenderProcessGoneDetail;
import android.widget.FrameLayout;
import android.widget.Toast;

public class MainActivity extends Activity {
    private WebView webView;
    // Inbox is displayed in a second in-app WebView so the main JON Stream page
    // (and its JavaScript/player state) stays alive underneath it.
    private WebView inboxWebView;
    private WebChromeClient inboxChromeClient;
    private boolean inboxCustomViewActive = false;
    private NativeInlinePlayer nativeInlinePlayer;
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private WebChromeClient chromeClient;
    private static final int NATIVE_PLAYER_REQUEST = 7401;
    private static final int NATIVE_FULLSCREEN_REQUEST = 7402;
    private static final int WEB_FILE_CHOOSER_REQUEST = 7403;
    private android.webkit.ValueCallback<Uri[]> fileChooserCallback;
    private static final int WEB_MEDIA_PERMISSION_REQUEST = 7404;
    private static final int INBOX_NOTIFICATION_PERMISSION_REQUEST = 7405;
    private static final String ACTION_PIP_TOGGLE = "com.jonstream.app.action.PIP_TOGGLE";
    private boolean pipReceiverRegistered = false;
    private final BroadcastReceiver pipActionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_PIP_TOGGLE.equals(intent.getAction()) || nativeInlinePlayer == null) return;
            if (nativeInlinePlayer.isPlaying()) nativeInlinePlayer.pause(); else nativeInlinePlayer.play();
            if (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode()) updateNativePictureInPictureParams();
        }
    };
    private boolean inboxRuntimePermissionsRequested = false;
    private PermissionRequest pendingWebPermissionRequest;
    private String[] pendingAndroidMediaPermissions = new String[0];
    private boolean radioReceiverRegistered = false;
    private boolean playbackNetworkCallbackRegistered = false;
    private final ConnectivityManager.NetworkCallback playbackNetworkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { notifyNativeNetworkAvailable(); }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
            if (capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                notifyNativeNetworkAvailable();
            }
        }
    };
    private final BroadcastReceiver radioEventReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (webView == null || intent == null) return;
            String event = intent.getStringExtra(RadioPlaybackService.EXTRA_EVENT);
            String error = intent.getStringExtra(RadioPlaybackService.EXTRA_ERROR);
            if (event == null) return;
            String script = "if(typeof window.__jonNativeRadioEvent==='function')window.__jonNativeRadioEvent("
                    + JSONObject.quote(event) + "," + JSONObject.quote(error == null ? "" : error) + ");";
            webView.post(() -> webView.evaluateJavascript(script, null));
        }
    };
    private static final String HOME = "https://appassets.androidplatform.net/assets/index.html";
    private String lastKnownUrl = HOME;
    // Remember the last JON Stream page separately from Inbox navigation.
    private String lastStreamUrl = HOME;
    private WebViewAssetLoader assetLoader;
    private final StringBuilder numberBuffer = new StringBuilder();
    private final Handler handler = new Handler();
    private Runnable commitTask;
    private boolean backHandlingPending = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Mobile 7.4: preserve the original Android crash handler after writing a local report.
        RadioCrashDiagnostics.install(this);
        IntentFilter pipFilter = new IntentFilter(ACTION_PIP_TOGGLE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pipActionReceiver, pipFilter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(pipActionReceiver, pipFilter);
        pipReceiverRegistered = true;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // Keep the screen awake while watching TV in the JON Stream app.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Re-apply periodically so TV playback never loses the screen-awake flag.
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!isFinishing()) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    handler.postDelayed(this, 15000);
                }
            }
        }, 15000);

        // Keep the legacy WebView audio fallback alive, but do not create a
        // duplicate generic notification when a native Radio session survived.
        if (!isNativeRadioServiceRunning()) {
            try {
                Intent serviceIntent = new Intent(this, BackgroundPlaybackService.class);
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
            } catch (Exception ignored) {
            }
        }

        IntentFilter radioEvents = new IntentFilter(RadioPlaybackService.ACTION_EVENT);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(radioEventReceiver, radioEvents, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(radioEventReceiver, radioEvents);
        }
        radioReceiverRegistered = true;

        root = new FrameLayout(this);
        root.setKeepScreenOn(true);
        nativeInlinePlayer = new NativeInlinePlayer(this);
        registerPlaybackNetworkCallback();
        root.addView(nativeInlinePlayer.getView(), 0, new FrameLayout.LayoutParams(1, 1));
        webView = new WebView(this);
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.setKeepScreenOn(true);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus(View.FOCUS_DOWN);
        root.addView(webView, new FrameLayout.LayoutParams(-1, -1));

        WebView.setWebContentsDebuggingEnabled(false);
        webView.addJavascriptInterface(new NativePlayerBridge(), "JONNativePlayer");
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
            @Override
            public boolean onShowFileChooser(WebView view,
                    android.webkit.ValueCallback<Uri[]> callback,
                    WebChromeClient.FileChooserParams params) {
                if (fileChooserCallback != null) {
                    fileChooserCallback.onReceiveValue(null);
                    fileChooserCallback = null;
                }
                fileChooserCallback = callback;
                try {
                    Intent chooserIntent = params.createIntent();
                    startActivityForResult(chooserIntent, WEB_FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception error) {
                    fileChooserCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null;
                    pendingAndroidMediaPermissions = new String[0];
                }
            }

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

        webView.setWebViewClient(createAppWebViewClient());

        setContentView(root);
        if (savedInstanceState != null) {
            String restoredStreamUrl = savedInstanceState.getString("last_stream_url");
            if (restoredStreamUrl != null && restoredStreamUrl.startsWith(HOME)) lastStreamUrl = restoredStreamUrl;
        }
        if (savedInstanceState != null && savedInstanceState.getBundle("webview_state") != null) {
            WebBackForwardList restored = webView.restoreState(savedInstanceState.getBundle("webview_state"));
            if (restored == null) loadHome();
        } else {
            loadHome();
        }
        handler.postDelayed(this::showPendingRadioCrashReport, 1200);
    }

    private void showPendingRadioCrashReport() {
        if (isFinishing() || isDestroyed() || !RadioCrashDiagnostics.hasFatalCrash(this)) return;
        String report = RadioCrashDiagnostics.readReport(this);
        if (report.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("JON Stream crash report")
                .setMessage("A previous app crash was recorded. Copy this report and send it here so the cause can be identified.\n\n" + report)
                .setPositiveButton("Copy report", (dialog, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("JON Stream crash report", report));
                        RadioCrashDiagnostics.clearReport(this);
                        Toast.makeText(this, "Crash report copied. Paste it into this chat.", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private boolean isInboxUrl(Uri uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        return "jon-stream-inbox.vercel.app".equals(host)
                || "jon-stream-inbox-awa6r6m5b-jonjossy0-5772.vercel.app".equals(host)
                || "jon-stream-inbox-git-fix-remote-video-ful-8328f4-jonjossy0-5772.vercel.app".equals(host);
    }

    private boolean handleNavigation(WebView source, Uri uri) {
        if (uri == null) return false;
        String url = uri.toString();
        if (url.startsWith(HOME)) return false;
        if (isInboxUrl(uri)) {
            // Only the main Stream WebView opens Inbox in the overlay. Inbox's own
            // same-origin navigation remains inside its dedicated WebView.
            if (source == webView) openInboxBrowser(uri);
            return source == webView;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); return true; }
        catch (Exception ignored) { return false; }
    }

    private void openInboxBrowser(Uri uri) {
        if (uri == null || isFinishing() || isDestroyed()) return;
        if (inboxWebView != null) {
            inboxWebView.setVisibility(View.VISIBLE);
            inboxWebView.loadUrl(uri.toString());
            inboxWebView.requestFocus(View.FOCUS_DOWN);
            return;
        }
        WebView inbox = new WebView(this);
        inboxWebView = inbox;
        inbox.setBackgroundColor(Color.BLACK);
        inbox.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        inbox.setFocusable(true);
        inbox.setFocusableInTouchMode(true);
        WebSettings settings = inbox.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);

        inboxChromeClient = new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view,
                    android.webkit.ValueCallback<Uri[]> callback,
                    WebChromeClient.FileChooserParams params) {
                if (fileChooserCallback != null) {
                    fileChooserCallback.onReceiveValue(null);
                    fileChooserCallback = null;
                }
                fileChooserCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), WEB_FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception error) {
                    fileChooserCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null;
                    pendingAndroidMediaPermissions = new String[0];
                }
            }
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) { callback.onCustomViewHidden(); return; }
                customView = view;
                customViewCallback = callback;
                inboxCustomViewActive = true;
                root.addView(customView, new FrameLayout.LayoutParams(-1, -1));
                customView.setKeepScreenOn(true);
                inbox.setVisibility(View.GONE);
                enterImmersive();
            }
            @Override public void onHideCustomView() {
                if (customView == null || !inboxCustomViewActive) return;
                root.removeView(customView);
                customView = null;
                inboxCustomViewActive = false;
                inbox.setVisibility(View.VISIBLE);
                if (customViewCallback != null) {
                    customViewCallback.onCustomViewHidden();
                    customViewCallback = null;
                }
                exitImmersive();
            }
        };
        inbox.setWebChromeClient(inboxChromeClient);
        inbox.setWebViewClient(createAppWebViewClient());
        root.addView(inbox, new FrameLayout.LayoutParams(-1, -1));
        inbox.requestFocus(View.FOCUS_DOWN);
        inbox.loadUrl(uri.toString());
    }

    private void closeInboxBrowser() {
        if (inboxWebView == null) return;
        if (customView != null && inboxCustomViewActive && inboxChromeClient != null) {
            inboxChromeClient.onHideCustomView();
        }
        WebView closing = inboxWebView;
        inboxWebView = null;
        inboxChromeClient = null;
        try { closing.stopLoading(); } catch (Exception ignored) {}
        try { root.removeView(closing); } catch (Exception ignored) {}
        try { closing.destroy(); } catch (Exception ignored) {}
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
            webView.requestFocus(View.FOCUS_DOWN);
        }
    }

    private WebViewClient createAppWebViewClient() {
        return new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (url != null && (url.startsWith(HOME) || isInboxUrl(Uri.parse(url)))) {
                    lastKnownUrl = url;
                    if (!isInboxUrl(Uri.parse(url))) lastStreamUrl = url;
                }
            }

            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && (url.startsWith(HOME) || isInboxUrl(Uri.parse(url)))) {
                    lastKnownUrl = url;
                    if (!isInboxUrl(Uri.parse(url))) lastStreamUrl = url;
                }
                if (isInboxUrl(Uri.parse(url))) {
                    requestInboxNotificationPermissionIfNeeded();
                    dispatchAndroidPermissionStatus();
                    // The "Back to Stream" link is required by the Mini App, but
                    // the APK uses its native Back handling to close this Inbox WebView.
                    // Hide it only inside the dedicated APK Inbox WebView.
                    if (view == inboxWebView) {
                        view.evaluateJavascript(
                                "(function(){var id='jon-apk-hide-back-stream';" +
                                "if(!document.getElementById(id)){" +
                                "var s=document.createElement('style');s.id=id;" +
                                "s.textContent='.back-stream{display:none!important;visibility:hidden!important;pointer-events:none!important}';" +
                                "(document.head||document.documentElement).appendChild(s);" +
                                "}})();",
                                null
                        );
                    }
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleNavigation(view, request == null ? null : request.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(view, Uri.parse(url));
            }

            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                android.util.Log.e("JONStreamWebView",
                        "WebView renderer exited; crashed=" + (detail != null && detail.didCrash()));
                recoverWebViewAfterRendererGone(view);
                return true;
            }
        };
    }

    private void recoverWebViewAfterRendererGone(WebView failedView) {
        if (failedView != webView) {
            try { failedView.destroy(); } catch (Exception ignored) {}
            return;
        }
        if (root == null || isFinishing() || isDestroyed()) {
            try { failedView.destroy(); } catch (Exception ignored) {}
            return;
        }

        if (customView != null) {
            try { root.removeView(customView); } catch (Exception ignored) {}
            customView = null;
            if (customViewCallback != null) {
                try { customViewCallback.onCustomViewHidden(); } catch (Exception ignored) {}
                customViewCallback = null;
            }
        }
        try { root.removeView(failedView); } catch (Exception ignored) {}
        try { failedView.stopLoading(); } catch (Exception ignored) {}
        try { failedView.destroy(); } catch (Exception ignored) {}

        WebView replacement = new WebView(this);
        webView = replacement;
        replacement.setBackgroundColor(Color.TRANSPARENT);
        replacement.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        replacement.setKeepScreenOn(true);
        replacement.setFocusable(true);
        replacement.setFocusableInTouchMode(true);
        replacement.addJavascriptInterface(new NativePlayerBridge(), "JONNativePlayer");

        WebSettings settings = replacement.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);

        replacement.setWebChromeClient(chromeClient);
        replacement.setWebViewClient(createAppWebViewClient());
        root.addView(replacement, new FrameLayout.LayoutParams(-1, -1));
        replacement.requestFocus(View.FOCUS_DOWN);

        String target = lastKnownUrl;
        if (target == null || (!target.startsWith(HOME) && !isInboxUrl(Uri.parse(target)))) target = HOME;
        replacement.loadUrl(target);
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

    private boolean isNativeRadioServiceRunning() {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (manager == null) return false;
            for (ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (service.service != null
                        && RadioPlaybackService.class.getName().equals(service.service.getClassName())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    boolean isOnline() {
        ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        Network n=cm.getActiveNetwork();
        if(n==null)return false;
        NetworkCapabilities c=cm.getNetworkCapabilities(n);
        return c!=null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void registerPlaybackNetworkCallback() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null || playbackNetworkCallbackRegistered) return;
        try {
            if (Build.VERSION.SDK_INT >= 24) cm.registerDefaultNetworkCallback(playbackNetworkCallback);
            else cm.registerNetworkCallback(
                    new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                    playbackNetworkCallback);
            playbackNetworkCallbackRegistered = true;
        } catch (Exception ignored) {}
    }

    private void notifyNativeNetworkAvailable() {
        handler.post(() -> {
            if (!isFinishing() && nativeInlinePlayer != null && isOnline()) {
                nativeInlinePlayer.onNetworkAvailable();
            }
        });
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
            "})()",
            null));
    }

    private void mediaKey(String action) {
        final String a=action;
        runOnUiThread(()->webView.evaluateJavascript(
            "(function(){try{if(typeof window.__jonNativeMediaKey==='function'&&window.__jonNativeMediaKey('"+a+"'))return;}catch(e){}" +
            "var v=document.querySelector('video,audio');if(!v)return;" +
            "if('"+a+"'==='playpause'){v.paused?v.play():v.pause();}" +
            "else if('"+a+"'==='play'){v.play();}" +
            "else if('"+a+"'==='pause'){v.pause();}" +
            "else if('"+a+"'==='stop'){v.pause();v.currentTime=0;}" +
            "}catch(e){}})()",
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
        dispatchAndroidPermissionStatus();
    }

    private void dispatchAndroidPermissionStatus() {
        if (webView != null) webView.evaluateJavascript(
                "(function(){try{var b=window.JONNativePlayer;if(!b||typeof b.getAndroidPermissionStatus!=='function')return;var s=JSON.parse(b.getAndroidPermissionStatus()||'{}');window.dispatchEvent(new CustomEvent('jon-android-permissions-changed',{detail:s}));}catch(e){}})();",
                null);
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

    private void requestInboxNotificationPermissionIfNeeded() {
        // Notification permission is independent from WebView microphone/camera access.
        // Never request media permissions merely because the Inbox page loaded.
        if (Build.VERSION.SDK_INT < 33 || inboxRuntimePermissionsRequested) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        inboxRuntimePermissionsRequested = true;
        requestPermissions(
                new String[] { Manifest.permission.POST_NOTIFICATIONS },
                INBOX_NOTIFICATION_PERMISSION_REQUEST);
    }

    private boolean isTrustedMediaOrigin(Uri origin) {
        if (origin == null || !"https".equalsIgnoreCase(origin.getScheme())) return false;
        String host = origin.getHost();
        if (host == null) return false;
        return host.equalsIgnoreCase("appassets.androidplatform.net")
                || host.equalsIgnoreCase("jon-stream.vercel.app")
                || host.equalsIgnoreCase("jon-stream-inbox.vercel.app")
                || host.equalsIgnoreCase("jon-stream-inbox-awa6r6m5b-jonjossy0-5772.vercel.app")
                || host.equalsIgnoreCase("jon-stream-inbox-git-fix-remote-video-ful-8328f4-jonjossy0-5772.vercel.app");
    }

    private void handleWebPermissionRequest(PermissionRequest request) {
        if (request == null) return;
        if (!isTrustedMediaOrigin(request.getOrigin())) {
            request.deny();
            return;
        }
        java.util.ArrayList<String> webResources = new java.util.ArrayList<>();
        java.util.ArrayList<String> androidPermissions = new java.util.ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                webResources.add(resource);
                androidPermissions.add(Manifest.permission.RECORD_AUDIO);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                webResources.add(resource);
                androidPermissions.add(Manifest.permission.CAMERA);
            }
        }
        if (webResources.isEmpty()) {
            request.deny();
            return;
        }
        java.util.ArrayList<String> missing = new java.util.ArrayList<>();
        for (String permission : androidPermissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
                    && !missing.contains(permission)) missing.add(permission);
        }
        if (missing.isEmpty()) {
            request.grant(webResources.toArray(new String[0]));
            return;
        }
        if (pendingWebPermissionRequest != null && pendingWebPermissionRequest != request) {
            pendingWebPermissionRequest.deny();
        }
        pendingWebPermissionRequest = request;
        pendingAndroidMediaPermissions = missing.toArray(new String[0]);
        requestPermissions(pendingAndroidMediaPermissions, WEB_MEDIA_PERMISSION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == INBOX_NOTIFICATION_PERMISSION_REQUEST) {
            dispatchAndroidPermissionStatus();
            return;
        }
        if (requestCode != WEB_MEDIA_PERMISSION_REQUEST) return;
        PermissionRequest request = pendingWebPermissionRequest;
        String[] requested = pendingAndroidMediaPermissions;
        pendingWebPermissionRequest = null;
        pendingAndroidMediaPermissions = new String[0];
        if (request == null) {
            dispatchAndroidPermissionStatus();
            return;
        }
        java.util.ArrayList<String> grantedResources = new java.util.ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                grantedResources.add(resource);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                grantedResources.add(resource);
            }
        }
        if (grantedResources.isEmpty()) request.deny();
        else request.grant(grantedResources.toArray(new String[0]));
        dispatchAndroidPermissionStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == WEB_FILE_CHOOSER_REQUEST) {
            if (fileChooserCallback != null) {
                Uri[] results = resultCode == RESULT_OK
                        ? WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                        : null;
                fileChooserCallback.onReceiveValue(results);
                fileChooserCallback = null;
            }
            return;
        }
        if (requestCode == NATIVE_FULLSCREEN_REQUEST) {
            if (webView != null && resultCode == RESULT_OK && data != null) {
                int queueIndex = data.getIntExtra(NativeMediaPlayerActivity.EXTRA_RESULT_QUEUE_INDEX, 0);
                webView.evaluateJavascript(
                    "if(window.__jonNativeFullscreenReturned)window.__jonNativeFullscreenReturned(" + queueIndex + ");",
                    null
                );
            }
            return;
        }
        if (requestCode != NATIVE_PLAYER_REQUEST || resultCode != RESULT_FIRST_USER || data == null || webView == null) return;

        String url = data.getStringExtra(NativePlayerActivity.EXTRA_FALLBACK_URL);
        String name = data.getStringExtra(NativePlayerActivity.EXTRA_FALLBACK_NAME);
        int index = data.getIntExtra(NativePlayerActivity.EXTRA_FALLBACK_INDEX, 0);
        int sourceIndex = data.getIntExtra(NativePlayerActivity.EXTRA_FALLBACK_SOURCE_INDEX, 0);
        boolean resetRetry = data.getBooleanExtra(NativePlayerActivity.EXTRA_FALLBACK_RESET_RETRY, true);
        boolean navigation = data.getBooleanExtra(NativePlayerActivity.EXTRA_FALLBACK_NAVIGATION, false);
        if (url == null || url.trim().isEmpty()) return;

        String script = "window.__jonNativeBypassOnce=true;" +
                "if(typeof playTVStream==='function')playTVStream(" +
                JSONObject.quote(url) + "," + JSONObject.quote(name == null ? "TV Channel" : name) + "," +
                index + "," + sourceIndex + "," + resetRetry + "," + navigation + ");";
        webView.evaluateJavascript(script, null);
    }

    private final class NativePlayerBridge {
        @JavascriptInterface
        public boolean setScreenRotationLocked(boolean locked) {
            try {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setRequestedOrientation(locked
                            ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
                            : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                });
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        private boolean isSafeRadioUrl(String rawUrl) {
            if (rawUrl == null || rawUrl.length() > 8192) return false;
            Uri uri = Uri.parse(rawUrl.trim());
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && uri.getUserInfo() == null;
        }

        @JavascriptInterface
        public boolean playRadio(String url, String title, String mimeType, float volume,
                                   String artworkUri, String playlistJson, int stationIndex, boolean premiumAllowed) {
            try {
                if (!isSafeRadioUrl(url)) return false;
                if (mimeType != null && !mimeType.isEmpty()
                        && !("application/x-mpegURL".equalsIgnoreCase(mimeType)
                        || "application/vnd.apple.mpegurl".equalsIgnoreCase(mimeType)
                        || "audio/mpeg".equalsIgnoreCase(mimeType)
                        || "audio/aac".equalsIgnoreCase(mimeType)
                        || "audio/mp4".equalsIgnoreCase(mimeType)
                        || "audio/ogg".equalsIgnoreCase(mimeType))) return false;
                Intent intent = new Intent(MainActivity.this, RadioPlaybackService.class);
                intent.setAction(RadioPlaybackService.ACTION_PLAY);
                intent.putExtra(RadioPlaybackService.EXTRA_URL, url.trim());
                intent.putExtra(RadioPlaybackService.EXTRA_TITLE, title == null ? "JON Stream Radio" : title);
                intent.putExtra(RadioPlaybackService.EXTRA_MIME_TYPE, mimeType == null ? "" : mimeType);
                intent.putExtra(RadioPlaybackService.EXTRA_VOLUME, Math.max(0f, Math.min(1f, volume)));
                intent.putExtra(RadioPlaybackService.EXTRA_PREMIUM_ALLOWED, premiumAllowed);
                if (artworkUri != null && artworkUri.length() <= 8192) {
                    Uri artwork = Uri.parse(artworkUri);
                    if ("https".equalsIgnoreCase(artwork.getScheme()) && artwork.getHost() != null) {
                        intent.putExtra(RadioPlaybackService.EXTRA_ARTWORK_URI, artworkUri);
                    }
                }
                if (playlistJson != null && playlistJson.length() <= 65536) {
                    intent.putExtra(RadioPlaybackService.EXTRA_PLAYLIST_JSON, playlistJson);
                    intent.putExtra(RadioPlaybackService.EXTRA_STATION_INDEX, Math.max(0, stationIndex));
                }
                // The legacy generic notification service is not an audio player.
                // Replace it while the MediaSessionService owns native Radio playback.
                stopService(new Intent(MainActivity.this, BackgroundPlaybackService.class));
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(intent);
                } else {
                    startService(intent);
                }
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean setPremiumAccessAllowed(boolean allowed) {
            try {
                Intent intent = new Intent(MainActivity.this, RadioPlaybackService.class);
                intent.setAction(RadioPlaybackService.ACTION_SET_PREMIUM_ACCESS);
                intent.putExtra(RadioPlaybackService.EXTRA_PREMIUM_ALLOWED, allowed);
                startService(intent);
                return true;
            } catch (Exception ignored) { return false; }
        }

        @JavascriptInterface
        public boolean resumeRadio() {
            return sendRadioCommand(RadioPlaybackService.ACTION_RESUME, 1f);
        }

        @JavascriptInterface
        public boolean pauseRadio() {
            return sendRadioCommand(RadioPlaybackService.ACTION_PAUSE, 1f);
        }

        @JavascriptInterface
        public boolean stopRadio() {
            return sendRadioCommand(RadioPlaybackService.ACTION_STOP, 1f);
        }

        @JavascriptInterface
        public boolean setRadioVolume(float volume) {
            return sendRadioCommand(RadioPlaybackService.ACTION_SET_VOLUME, volume);
        }

        @JavascriptInterface
        public boolean startRadioTimer(int minutes) {
            try {
                if (!isNativeRadioServiceRunning() || minutes < 1 || minutes > 720) return false;
                Intent intent = new Intent(MainActivity.this, RadioPlaybackService.class);
                intent.setAction(RadioPlaybackService.ACTION_TIMER_START);
                intent.putExtra(RadioPlaybackService.EXTRA_TIMER_MINUTES, minutes);
                startService(intent);
                return true;
            } catch (Exception ignored) { return false; }
        }

        @JavascriptInterface
        public boolean cancelRadioTimer() {
            return sendRadioCommand(RadioPlaybackService.ACTION_TIMER_CANCEL, 0f);
        }

        @JavascriptInterface
        public String getRadioState() {
            JSONObject state = new JSONObject();
            try {
                android.content.SharedPreferences prefs = getSharedPreferences("jon_radio_state", MODE_PRIVATE);
                boolean running = isNativeRadioServiceRunning();
                state.put("serviceRunning", running);
                state.put("isPlaying", running && prefs.getBoolean("isPlaying", false));
                state.put("isBuffering", running && prefs.getBoolean("isBuffering", false));
                state.put("playWhenReady", running && prefs.getBoolean("playWhenReady", false));
                state.put("title", prefs.getString("stationTitle", ""));
                state.put("url", prefs.getString("stationUrl", ""));
                state.put("stationIndex", prefs.getInt("stationIndex", 0));
                state.put("timerStartAt", running ? prefs.getLong("timerStartAt", 0L) : 0L);
                state.put("timerEndAt", running ? prefs.getLong("timerEndAt", 0L) : 0L);
            } catch (Exception ignored) {}
            return state.toString();
        }

        private boolean sendRadioCommand(String action, float value) {
            try {
                Intent intent = new Intent(MainActivity.this, RadioPlaybackService.class);
                intent.setAction(action);
                if (RadioPlaybackService.ACTION_SET_VOLUME.equals(action)) {
                    intent.putExtra(RadioPlaybackService.EXTRA_VOLUME, Math.max(0f, Math.min(1f, value)));
                }
                startService(intent);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean open(String payload) {
            try {
                if (payload == null || payload.length() > 65536) return false;
                JSONObject data = new JSONObject(payload);
                JSONArray incoming = data.optJSONArray("sources");
                if (incoming == null || incoming.length() == 0 || incoming.length() > 20) return false;

                JSONArray safeSources = new JSONArray();
                for (int i = 0; i < incoming.length(); i++) {
                    JSONObject item = incoming.optJSONObject(i);
                    if (item == null) return false;
                    String url = item.optString("url", "").trim();
                    String mime = item.optString("mimeType", "").trim();
                    Uri uri = Uri.parse(url);
                    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return false;
                    if (!(mime.isEmpty()
                            || "application/x-mpegURL".equalsIgnoreCase(mime)
                            || "application/vnd.apple.mpegurl".equalsIgnoreCase(mime)
                            || "application/dash+xml".equalsIgnoreCase(mime)
                            || "video/mp4".equalsIgnoreCase(mime)
                            || "video/webm".equalsIgnoreCase(mime)
                            || "video/mp2t".equalsIgnoreCase(mime))) return false;
                    JSONObject safeItem = new JSONObject();
                    safeItem.put("url", url);
                    safeItem.put("mimeType", mime);
                    safeItem.put("mimeProbeDone", item.optBoolean("mimeProbeDone", false));
                    safeSources.put(safeItem);
                }

                String title = data.optString("title", "JON Stream");
                String fallbackUrl = data.optString("fallbackUrl", "");
                String fallbackName = data.optString("fallbackName", title);
                int fallbackIndex = data.optInt("fallbackIndex", 0);
                int fallbackSourceIndex = data.optInt("fallbackSourceIndex", 0);
                boolean resetRetry = data.optBoolean("resetRetry", true);
                boolean navigation = data.optBoolean("navigationAttempt", false);

                JSONObject inlinePayload = new JSONObject();
                inlinePayload.put("title", title);
                inlinePayload.put("sources", safeSources);
                inlinePayload.put("qualityHeight", data.optInt("qualityHeight", -1));
                inlinePayload.put("latencyMode", data.optString("latencyMode", "balanced"));
                runOnUiThread(() -> {
                    try {
                        boolean opened = nativeInlinePlayer.open(inlinePayload.toString());
                        if (webView != null) {
                            webView.evaluateJavascript(
                                    opened
                                            ? "if(window.__jonNativePlaybackStarted)window.__jonNativePlaybackStarted();"
                                            : "if(window.__jonNativePlaybackFailed)window.__jonNativePlaybackFailed();",
                                    null);
                        }
                    } catch (Exception ignored) {
                    }
                });
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean openNativeFullscreen(String queueJson, int selectedIndex, String promoJson) {
            try {
                if (queueJson == null || queueJson.length() > 200000 || (promoJson != null && promoJson.length() > 20000)) return false;
                JSONArray queue = new JSONArray(queueJson);
                if (queue.length() == 0 || queue.length() > 300 || selectedIndex < 0 || selectedIndex >= queue.length()) return false;
                for (int i = 0; i < queue.length(); i++) {
                    JSONObject row = queue.optJSONObject(i);
                    if (row == null) return false;
                    Uri uri = Uri.parse(row.optString("url", "").trim());
                    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return false;
                }
                Intent intent = new Intent(MainActivity.this, NativeMediaPlayerActivity.class);
                intent.putExtra(NativeMediaPlayerActivity.EXTRA_KIND, NativeChannelCatalogActivity.KIND_TV);
                intent.putExtra(NativeMediaPlayerActivity.EXTRA_TITLE, queue.optJSONObject(selectedIndex).optString("name", "JON Stream"));
                intent.putExtra(NativeMediaPlayerActivity.EXTRA_QUEUE, queue.toString());
                intent.putExtra(NativeMediaPlayerActivity.EXTRA_QUEUE_INDEX, selectedIndex);
                intent.putExtra(NativeMediaPlayerActivity.EXTRA_PROMO_JSON, promoJson == null ? "{}" : promoJson);
                runOnUiThread(() -> {
                    try {
                        if (nativeInlinePlayer != null) nativeInlinePlayer.stop();
                        startActivityForResult(intent, NATIVE_FULLSCREEN_REQUEST);
                    } catch (Exception ignored) {
                    }
                });
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }

        @JavascriptInterface public void setLatencyMode(String mode) {
            runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setLatencyMode(mode); });
        }
        /*
         * WebView @JavascriptInterface methods run on a WebView bridge thread.
         * Media3 Player APIs are application-looper confined, so read them on
         * the Android UI thread and return a bounded snapshot to JavaScript.
         */
        private <T> T readNativePlayerOnUiThread(java.util.concurrent.Callable<T> read, T fallback) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                try { return read.call(); } catch (Exception ignored) { return fallback; }
            }
            java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(read);
            runOnUiThread(task);
            try {
                return task.get(750, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                task.cancel(false);
                return fallback;
            }
        }

        @JavascriptInterface public String getTrackOptions(int trackType) {
            return readNativePlayerOnUiThread(
                    () -> nativeInlinePlayer == null ? "[]" : nativeInlinePlayer.getTrackOptions(trackType),
                    "[]");
        }
        @JavascriptInterface public String getDiagnostics() {
            return readNativePlayerOnUiThread(
                    () -> nativeInlinePlayer == null ? "{}" : nativeInlinePlayer.getDiagnostics(),
                    "{}");
        }
        @JavascriptInterface public String getAndroidPermissionStatus() {
            JSONObject status = new JSONObject();
            try {
                status.put("camera", Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED);
                status.put("microphone", Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
                status.put("notifications", Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
                status.put("notificationRuntimePromptRequired", Build.VERSION.SDK_INT >= 33);
            } catch (Exception ignored) {}
            return status.toString();
        }
        @JavascriptInterface public String getVideoQualities() {
            return readNativePlayerOnUiThread(
                    () -> nativeInlinePlayer == null ? "[]" : nativeInlinePlayer.getVideoQualities(),
                    "[]");
        }
        @JavascriptInterface public void selectTrack(int trackType, int index) {
            runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.selectTrack(trackType, index); });
        }
        @JavascriptInterface public void setVideoQualityHeight(int height) {
            runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setVideoQualityHeight(height); });
        }
        @JavascriptInterface public void enterPiP() {
            runOnUiThread(() -> enterNativePictureInPicture());
        }
        @JavascriptInterface public void setRootBackgroundColor(String color) {
            try {
                String value = color == null ? "" : color.trim();
                final int parsed;
                if (value.startsWith("rgb")) {
                    String[] channels = value.replaceAll("[^0-9.,]", "").split(",");
                    int red = Math.max(0, Math.min(255, Integer.parseInt(channels[0].trim())));
                    int green = Math.max(0, Math.min(255, Integer.parseInt(channels[1].trim())));
                    int blue = Math.max(0, Math.min(255, Integer.parseInt(channels[2].trim())));
                    int alpha = 255;
                    if (channels.length > 3) {
                        float a = Float.parseFloat(channels[3].trim());
                        alpha = Math.max(0, Math.min(255, Math.round(a <= 1f ? a * 255f : a)));
                    }
                    parsed = Color.argb(alpha, red, green, blue);
                } else {
                    parsed = Color.parseColor(value);
                }
                runOnUiThread(() -> { if (root != null) root.setBackgroundColor(parsed); });
            } catch (Exception ignored) {
            }
        }
        @JavascriptInterface public void setPlayerBounds(float left, float top, float width, float height) {
            runOnUiThread(() -> {
                if (nativeInlinePlayer == null || webView == null || root == null) return;
                float density = getResources().getDisplayMetrics().density;
                int[] web = new int[2], rootPos = new int[2];
                webView.getLocationOnScreen(web);
                root.getLocationOnScreen(rootPos);
                int x = Math.round(web[0] - rootPos[0] + left * density);
                int y = Math.round(web[1] - rootPos[1] + top * density);
                nativeInlinePlayer.setBounds(x, y, Math.max(1, Math.round(width * density)), Math.max(1, Math.round(height * density)));
            });
        }
        @JavascriptInterface public void setNativeFullscreen(boolean enabled) {
            runOnUiThread(() -> {
                if (enabled) enterImmersive(); else exitImmersive();
                if (webView != null) {
                    Runnable refreshBounds = () -> webView.evaluateJavascript(
                            "if(window.__jonNativeUpdateBounds)window.__jonNativeUpdateBounds();", null);
                    webView.post(refreshBounds);
                    /* Android applies immersive system-bar insets asynchronously. Re-measure
                       after those insets settle so the native FIT frame stays centered in the
                       actual fullscreen viewport, not the pre-immersive content area. */
                    if (enabled) {
                        webView.postDelayed(refreshBounds, 180);
                        webView.postDelayed(refreshBounds, 420);
                    }
                }
            });
        }
        @JavascriptInterface public void setPlayerVisible(boolean visible) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setVisible(visible); }); }
        @JavascriptInterface public void play() { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.play(); }); }
        @JavascriptInterface public void pause() { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.pause(); }); }
        @JavascriptInterface public void togglePlay() { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.togglePlay(); }); }
        @JavascriptInterface public void stop() { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.stop(); }); }
        @JavascriptInterface public void setMuted(boolean muted) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.mute(muted); }); }
        @JavascriptInterface public void setVolume(float value) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setVolume(value); }); }
        @JavascriptInterface public void setSpeed(float value) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setSpeed(value); }); }
        @JavascriptInterface public void seekBy(float seconds) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.seekBy(Math.round(seconds)); }); }
        @JavascriptInterface public void setFit(String fit) { runOnUiThread(() -> { if (nativeInlinePlayer != null) nativeInlinePlayer.setFit(fit); }); }
    }

    void onNativeTracksChanged() {
        runOnUiThread(() -> { if (webView != null) webView.evaluateJavascript(
                "if(window.__jonNativeTracksChanged)window.__jonNativeTracksChanged();", null); });
    }
    void onNativePlaybackReady() {
        runOnUiThread(() -> {
            boolean playing = nativeInlinePlayer != null && nativeInlinePlayer.isPlaying();
            if (webView != null) webView.evaluateJavascript(
                "if(window.__jonNativePlaybackReady)window.__jonNativePlaybackReady(" + playing + ");", null);
        });
    }
    void onNativePlayingChanged(boolean playing) {
        runOnUiThread(() -> { if (webView != null) webView.evaluateJavascript(
                "if(window.__jonNativePlayingChanged)window.__jonNativePlayingChanged(" + playing + ");", null); });
    }

    void onNativePlaybackFailed() {
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(
                "if(window.__jonNativePlaybackFailed)window.__jonNativePlaybackFailed();", null);
        });
    }

    private PictureInPictureParams buildNativePictureInPictureParams() {
        float videoRatio = nativeInlinePlayer == null ? (16f / 9f) : nativeInlinePlayer.getVideoAspectRatio();
        videoRatio = Math.max(1f / 2.39f, Math.min(2.39f, videoRatio));
        Rational pipRatio = new Rational(Math.max(1, Math.round(videoRatio * 1000f)), 1000);
        boolean playing = nativeInlinePlayer != null && nativeInlinePlayer.isPlaying();
        Intent actionIntent = new Intent(ACTION_PIP_TOGGLE).setPackage(getPackageName());
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent actionPendingIntent = PendingIntent.getBroadcast(this, 7406, actionIntent, pendingFlags);
        RemoteAction playPauseAction = new RemoteAction(
                Icon.createWithResource(this, com.jonstream.app.R.drawable.jon_logo),
                playing ? "Pause" : "Play",
                playing ? "Pause JON Stream playback" : "Resume JON Stream playback",
                actionPendingIntent);
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(pipRatio)
                .setActions(java.util.Collections.singletonList(playPauseAction));
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(true);
        return builder.build();
    }

    private void updateNativePictureInPictureParams() {
        if (Build.VERSION.SDK_INT < 26 || nativeInlinePlayer == null) return;
        try { setPictureInPictureParams(buildNativePictureInPictureParams()); }
        catch (Exception ignored) {}
    }

    private void enterNativePictureInPicture() {
        if (Build.VERSION.SDK_INT < 26 || nativeInlinePlayer == null || !nativeInlinePlayer.isPlaying()) return;
        try { enterPictureInPictureMode(buildNativePictureInPictureParams()); }
        catch (Exception ignored) {}
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        enterNativePictureInPicture();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPictureInPictureMode, newConfig);
        if (webView == null || root == null || nativeInlinePlayer == null) return;
        if (inPictureInPictureMode) {
            /* Keep the native video surface attached and visible while Android
               shrinks the Activity into PiP. Only hide the HTML/WebView layer. */
            webView.setVisibility(View.GONE);
            nativeInlinePlayer.setVisible(true);
            root.setBackgroundColor(Color.BLACK);
            root.post(() -> {
                if (!isInPictureInPictureMode() || root == null || nativeInlinePlayer == null) return;
                int width = root.getWidth();
                int height = root.getHeight();
                if (width > 0 && height > 0) {
                    nativeInlinePlayer.setBounds(0, 0, width, height);
                    nativeInlinePlayer.getView().requestLayout();
                }
            });
        } else {
            webView.setVisibility(View.VISIBLE);
            webView.post(() -> webView.evaluateJavascript(
                    "if(window.__jonNativeUpdateBounds)window.__jonNativeUpdateBounds();", null));
        }
    }

    @Override public void onBackPressed() {
        if(customView != null) {
            if (inboxCustomViewActive && inboxChromeClient != null) inboxChromeClient.onHideCustomView();
            else if(chromeClient != null) chromeClient.onHideCustomView();
            return;
        }
        if (inboxWebView != null) {
            if (inboxWebView.canGoBack()) inboxWebView.goBack();
            else closeInboxBrowser();
            return;
        }
        if (webView == null) { super.onBackPressed(); return; }
        if (backHandlingPending) return;
        backHandlingPending = true;
        webView.evaluateJavascript(
            "(function(){try{return typeof window.__jonHandleNativeBack==='function'&&window.__jonHandleNativeBack();}catch(e){return false;}})()",
            value -> {
                backHandlingPending = false;
                if (isFinishing() || isDestroyed() || webView == null) return;
                if ("true".equals(value)) return;
                Uri current = Uri.parse(webView.getUrl() == null ? "" : webView.getUrl());
                if (isInboxUrl(current)) {
                    // Keep the launcher Activity alive when Inbox has no WebView history.
                    if (webView.canGoBack()) webView.goBack();
                    else {
                        String target = lastStreamUrl;
                        if (target == null || isInboxUrl(Uri.parse(target))) target = HOME;
                        webView.loadUrl(target);
                    }
                    return;
                }
                if (webView.canGoBack()) webView.goBack();
                else super.onBackPressed();
            });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null) setIntent(intent);
        // Media notification taps must return to the existing WebView instead of
        // creating/reloading a second JON Stream screen.
        if (webView != null && !isFinishing() && !isDestroyed()) {
            webView.post(() -> webView.evaluateJavascript(
                    "if(typeof window.__jonNativeRadioResume==='function'){window.__jonNativeRadioResume();}else if(typeof window.__jonNativeRadioSync==='function'){window.__jonNativeRadioSync();}",
                    null));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        Bundle webState = new Bundle();
        if (webView != null) webView.saveState(webState);
        outState.putBundle("webview_state", webState);
        outState.putString("last_stream_url", lastStreamUrl);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        if (inboxWebView != null) closeInboxBrowser();
        if (playbackNetworkCallbackRegistered) {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(playbackNetworkCallback);
            } catch (Exception ignored) {}
            playbackNetworkCallbackRegistered = false;
        }
        if (pipReceiverRegistered) {
            try { unregisterReceiver(pipActionReceiver); } catch (Exception ignored) {}
            pipReceiverRegistered = false;
        }
        if (radioReceiverRegistered) {
            try { unregisterReceiver(radioEventReceiver); } catch (Exception ignored) {}
            radioReceiverRegistered = false;
        }
        handler.removeCallbacksAndMessages(null);
        if (fileChooserCallback != null) {
            fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = null;
        }
        if (pendingWebPermissionRequest != null) {
            try { pendingWebPermissionRequest.deny(); } catch (Exception ignored) {}
            pendingWebPermissionRequest = null;
        }
        if (nativeInlinePlayer != null) nativeInlinePlayer.release();
        if(webView!=null){webView.stopLoading();webView.destroy();}
        super.onDestroy();
    }
}