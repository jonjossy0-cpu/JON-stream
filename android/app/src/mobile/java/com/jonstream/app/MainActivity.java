package com.jonstream.app;

import android.app.Activity;
import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONObject;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Calendar;

public class MainActivity extends Activity {
    private WebView webView;
    private WebView inboxWebView;
    private FrameLayout root;
    private LinearLayout inboxLayer;
    private PermissionRequest pendingInboxPermissionRequest;
    private String[] pendingInboxPermissionResources;
    private ValueCallback<Uri[]> pendingFileChooser;
    private BroadcastReceiver nativeRadioStateReceiver;
    private boolean nativeRadioReceiverRegistered = false;
    private Runnable dismissWelcomeSplash;
    private static final int INBOX_PERMISSION_REQUEST = 7101;
    private static final int INBOX_FILE_CHOOSER_REQUEST = 7102;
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
        // Re-apply periodically so TV playback never loses the screen-awake flag.
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!isFinishing()) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    handler.postDelayed(this, 15000);
                }
            }
        }, 15000);

        root = new FrameLayout(this);
        root.setKeepScreenOn(true);
        webView = new WebView(this);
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
        installNativeRadioBridge();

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

            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (view == webView) {
                    String configuredOrigin = BuildConfig.JON_PREMIUM_API_ORIGIN;
                    view.evaluateJavascript("window.JON_STREAM_API_BASE=" + JSONObject.quote(configuredOrigin) + ";window.JON_PREMIUM_API_ORIGIN=" + JSONObject.quote(configuredOrigin) + ";", null);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri=request.getUrl();
                if (isHomeUrl(uri)) return false;
                if (request.isForMainFrame() && isInboxUrl(uri)) {
                    openInboxInApp(uri);
                    return true;
                }
                if (!request.isForMainFrame()) return false;
                openExternalUrl(uri);
                return true;
            }
        });

        setContentView(root);
        showWelcomeSplash();
        registerNativeRadioStateReceiver();
        if (savedInstanceState != null && savedInstanceState.getBundle("webview_state") != null) {
            webView.restoreState(savedInstanceState.getBundle("webview_state"));
        } else {
            loadHome();
        }
    }

    private void showWelcomeSplash() {
        if (root == null) return;
        FrameLayout splash = new FrameLayout(this);
        GradientDrawable background = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb(5, 18, 42), Color.rgb(3, 9, 22), Color.rgb(0, 29, 52)}
        );
        splash.setBackground(background);
        splash.setClickable(true);
        splash.setFocusable(true);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(android.view.Gravity.CENTER);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.jon_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        content.addView(logo, new LinearLayout.LayoutParams(dp(164), dp(164)));

        TextView title = new TextView(this);
        title.setText("JON STREAM PLUS");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(0.14f);
        title.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.topMargin = dp(14);
        content.addView(title, titleParams);

        TextView welcome = new TextView(this);
        welcome.setText("Welcome");
        welcome.setTextColor(Color.WHITE);
        welcome.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
        welcome.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams welcomeParams = new LinearLayout.LayoutParams(-2, -2);
        welcomeParams.topMargin = dp(20);
        content.addView(welcome, welcomeParams);

        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String greeting = hour < 12 ? "Good morning" : (hour < 17 ? "Good afternoon" : "Good evening");
        TextView timeGreeting = new TextView(this);
        timeGreeting.setText(greeting);
        timeGreeting.setTextColor(Color.rgb(75, 205, 255));
        timeGreeting.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        timeGreeting.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams greetingParams = new LinearLayout.LayoutParams(-2, -2);
        greetingParams.topMargin = dp(6);
        content.addView(timeGreeting, greetingParams);

        splash.addView(content, new FrameLayout.LayoutParams(-1, -1));
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        splash.bringToFront();

        dismissWelcomeSplash = () -> {
            if (root != null) root.removeView(splash);
            dismissWelcomeSplash = null;
        };
        handler.postDelayed(dismissWelcomeSplash, 2000L);
    }

    private boolean isTrustedAppOrigin(Uri uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
            && "appassets.androidplatform.net".equalsIgnoreCase(uri.getHost())
            && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    private void installNativeRadioBridge() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        WebViewCompat.addWebMessageListener(webView, "JONNativeRadio",
            Collections.singleton("https://appassets.androidplatform.net"),
            (view, message, sourceOrigin, isMainFrame, replyProxy) -> {
                if (isMainFrame && isTrustedAppOrigin(sourceOrigin)) handleNativeRadioMessage(message.getData());
            });
    }

    private void handleNativeRadioMessage(String message) {
        try {
            JSONObject data = new JSONObject(message);
            String action = data.optString("action", "");
            Intent intent = new Intent(this, MobileRadioPlaybackService.class).setPackage(getPackageName());
            if ("play".equals(action)) {
                String url = data.optString("url", "");
                Uri uri = Uri.parse(url);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                    dispatchNativeRadioState("error", false, "This radio stream is not a secure HTTPS URL");
                    return;
                }
                intent.setAction(MobileRadioPlaybackService.ACTION_PLAY);
                intent.putExtra(MobileRadioPlaybackService.EXTRA_URL, url);
                intent.putExtra(MobileRadioPlaybackService.EXTRA_TITLE, data.optString("title", "JON Stream Radio"));
                intent.putExtra(MobileRadioPlaybackService.EXTRA_VOLUME, (float) data.optDouble("volume", 1.0));
                intent.putExtra(MobileRadioPlaybackService.EXTRA_HLS, data.optBoolean("hls", false));
                RadioCommandAuthenticator.sign(this, intent);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
                else startService(intent);
                return;
            }
            if ("pause".equals(action)) intent.setAction(MobileRadioPlaybackService.ACTION_PAUSE);
            else if ("stop".equals(action)) intent.setAction(MobileRadioPlaybackService.ACTION_STOP);
            else if ("volume".equals(action)) {
                intent.setAction(MobileRadioPlaybackService.ACTION_VOLUME);
                intent.putExtra(MobileRadioPlaybackService.EXTRA_VOLUME, (float) data.optDouble("volume", 1.0));
            } else return;
            RadioCommandAuthenticator.sign(this, intent);
            startService(intent);
        } catch (Exception error) {
            dispatchNativeRadioState("error", false, "Unable to start native radio playback");
        }
    }

    private void registerNativeRadioStateReceiver() {
        nativeRadioStateReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (webView == null || intent == null) return;
                if (MobileRadioPlaybackService.ACTION_NEXT.equals(intent.getAction())) {
                    dispatchNativeRadioCommand("next");
                    return;
                }
                if (MobileRadioPlaybackService.ACTION_PREVIOUS.equals(intent.getAction())) {
                    dispatchNativeRadioCommand("previous");
                    return;
                }
                JSONObject state = new JSONObject();
                try {
                    state.put("state", intent.getStringExtra("state"));
                    state.put("playing", intent.getBooleanExtra("playing", false));
                    state.put("title", intent.getStringExtra("title"));
                    state.put("message", intent.getStringExtra("message"));
                } catch (Exception ignored) {}
                String script = "window.dispatchEvent(new CustomEvent('jon-native-radio-state',{detail:JSON.parse("
                    + JSONObject.quote(state.toString()) + ")}));";
                webView.evaluateJavascript(script, null);
            }
        };
        IntentFilter filter = new IntentFilter(MobileRadioPlaybackService.ACTION_STATE);
        filter.addAction(MobileRadioPlaybackService.ACTION_NEXT);
        filter.addAction(MobileRadioPlaybackService.ACTION_PREVIOUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(nativeRadioStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(nativeRadioStateReceiver, filter);
        nativeRadioReceiverRegistered = true;
    }

    private void dispatchNativeRadioCommand(String action) {
        if (webView == null) return;
        String script = "window.dispatchEvent(new CustomEvent('jon-native-radio-command',{detail:{action:"
            + JSONObject.quote(action) + "}}));";
        webView.evaluateJavascript(script, null);
    }

    private void dispatchNativeRadioState(String state, boolean playing, String message) {
        if (webView == null) return;
        JSONObject payload = new JSONObject();
        try {
            payload.put("state", state);
            payload.put("playing", playing);
            payload.put("message", message == null ? "" : message);
        } catch (Exception ignored) {}
        String script = "window.dispatchEvent(new CustomEvent('jon-native-radio-state',{detail:JSON.parse("
            + JSONObject.quote(payload.toString()) + ")}));";
        webView.evaluateJavascript(script, null);
    }

    private boolean isHomeUrl(Uri uri) {
        return uri != null
            && "https".equalsIgnoreCase(uri.getScheme())
            && "appassets.androidplatform.net".equalsIgnoreCase(uri.getHost())
            && uri.getPath() != null
            && uri.getPath().startsWith("/assets/");
    }

    private boolean isInboxUrl(Uri uri) {
        return uri != null
            && "https".equalsIgnoreCase(uri.getScheme())
            && "jon-stream-inbox.vercel.app".equalsIgnoreCase(uri.getHost())
            && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    private int dp(float value) {
        return (int) TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        );
    }

    private TextView makeInboxToolbarButton(String label, String description) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
        button.setGravity(android.view.Gravity.CENTER);
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setClickable(true);
        button.setMinWidth(dp(52));
        button.setBackgroundColor(Color.TRANSPARENT);
        return button;
    }

    /*
     * Keep the original Home WebView alive underneath Inbox. This is deliberate:
     * destroying or navigating the Home WebView would stop its HTML radio player.
     */
    private void openInboxInApp(Uri uri) {
        if (root == null || !isInboxUrl(uri)) return;
        if (inboxLayer == null) {
            inboxLayer = new LinearLayout(this);
            inboxLayer.setOrientation(LinearLayout.VERTICAL);
            inboxLayer.setBackgroundColor(Color.rgb(5, 13, 26));

            LinearLayout toolbar = new LinearLayout(this);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
            toolbar.setPadding(dp(4), 0, dp(8), 0);
            toolbar.setBackgroundColor(Color.rgb(8, 24, 43));
            toolbar.setElevation(dp(4));

            TextView back = makeInboxToolbarButton("‹", "Back in JON Inbox");
            back.setOnClickListener(v -> {
                if (inboxWebView != null && inboxWebView.canGoBack()) inboxWebView.goBack();
                else closeInboxInApp();
            });

            TextView title = new TextView(this);
            title.setText("JON STREAM INBOX");
            title.setTextColor(Color.WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setLetterSpacing(0.06f);
            title.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -1, 1f);

            TextView close = makeInboxToolbarButton("×", "Close JON Inbox");
            close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
            close.setOnClickListener(v -> closeInboxInApp());

            toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), -1));
            toolbar.addView(title, titleParams);
            toolbar.addView(close, new LinearLayout.LayoutParams(dp(48), -1));
            inboxLayer.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(54)));

            inboxWebView = new WebView(this);
            WebSettings inboxSettings = inboxWebView.getSettings();
            inboxSettings.setJavaScriptEnabled(true);
            inboxSettings.setDomStorageEnabled(true);
            inboxSettings.setDatabaseEnabled(true);
            inboxSettings.setMediaPlaybackRequiresUserGesture(false);
            inboxSettings.setAllowFileAccess(false);
            inboxSettings.setAllowContentAccess(false);
            inboxSettings.setSupportZoom(false);
            inboxSettings.setJavaScriptCanOpenWindowsAutomatically(false);
            inboxSettings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            inboxWebView.setBackgroundColor(Color.rgb(5, 13, 26));
            inboxWebView.setWebChromeClient(new WebChromeClient() {
                @Override public void onPermissionRequest(PermissionRequest request) {
                    Uri origin = request.getOrigin();
                    if (!isInboxUrl(origin)) {
                        request.deny();
                        return;
                    }
                    ArrayList<String> needed = new ArrayList<>();
                    ArrayList<String> allowedResources = new ArrayList<>();
                    for (String resource : request.getResources()) {
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                            allowedResources.add(resource);
                            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                needed.add(Manifest.permission.RECORD_AUDIO);
                            }
                        } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                            allowedResources.add(resource);
                            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                needed.add(Manifest.permission.CAMERA);
                            }
                        } else {
                            request.deny();
                            return;
                        }
                    }
                    if (allowedResources.isEmpty()) {
                        request.deny();
                    } else if (needed.isEmpty()) {
                        request.grant(allowedResources.toArray(new String[0]));
                    } else {
                        if (pendingInboxPermissionRequest != null) pendingInboxPermissionRequest.deny();
                        pendingInboxPermissionRequest = request;
                        pendingInboxPermissionResources = allowedResources.toArray(new String[0]);
                        requestPermissions(needed.toArray(new String[0]), INBOX_PERMISSION_REQUEST);
                    }
                }

                @Override public boolean onShowFileChooser(
                        WebView view,
                        ValueCallback<Uri[]> filePathCallback,
                        FileChooserParams fileChooserParams) {
                    if (pendingFileChooser != null) pendingFileChooser.onReceiveValue(null);
                    pendingFileChooser = filePathCallback;
                    try {
                        startActivityForResult(fileChooserParams.createIntent(), INBOX_FILE_CHOOSER_REQUEST);
                        return true;
                    } catch (Exception error) {
                        pendingFileChooser = null;
                        filePathCallback.onReceiveValue(null);
                        return false;
                    }
                }
            });
            inboxWebView.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Uri target = request.getUrl();
                    if (!request.isForMainFrame()) return false;
                    if (isInboxUrl(target)) return false;
                    openExternalUrl(target);
                    return true;
                }
            });
            inboxLayer.addView(inboxWebView, new LinearLayout.LayoutParams(-1, 0, 1f));
            root.addView(inboxLayer, new FrameLayout.LayoutParams(-1, -1));
        }

        inboxLayer.setVisibility(View.VISIBLE);
        inboxLayer.bringToFront();
        inboxWebView.onResume();
        if (inboxWebView.getUrl() == null || !uri.toString().equals(inboxWebView.getUrl())) {
            inboxWebView.loadUrl(uri.toString());
        } else {
            inboxWebView.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'));", null);
        }
        inboxWebView.requestFocus(View.FOCUS_DOWN);
    }

    private void pauseInboxWebView() {
        if (inboxWebView == null) return;
        // Let Inbox send its existing offline-presence signal before pausing its timers.
        inboxWebView.evaluateJavascript("window.dispatchEvent(new Event('pagehide'));", null);
        inboxWebView.onPause();
    }

    private void closeInboxInApp() {
        if (inboxLayer != null && inboxLayer.getVisibility() == View.VISIBLE) {
            pauseInboxWebView();
            inboxLayer.setVisibility(View.GONE);
        }
        if (webView != null) webView.requestFocus(View.FOCUS_DOWN);
    }

    private void openExternalUrl(Uri uri) {
        if (uri == null) return;
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)
                && !"mailto".equalsIgnoreCase(scheme) && !"tel".equalsIgnoreCase(scheme)) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {
        }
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
        String configuredOrigin = BuildConfig.JON_PREMIUM_API_ORIGIN;
        String launchUrl = HOME;
        if (BuildConfig.DEBUG) {
            launchUrl += "?jonPreview=1";
        }
        if (configuredOrigin != null && !configuredOrigin.isEmpty()) {
            launchUrl += (launchUrl.contains("?") ? "&" : "?") + "apiOrigin=" + Uri.encode(configuredOrigin);
        }
        webView.loadUrl(launchUrl);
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
        if (inboxLayer != null && inboxLayer.getVisibility() == View.VISIBLE && inboxWebView != null) {
            inboxWebView.onResume();
            inboxWebView.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'));", null);
        }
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
        if (inboxLayer != null && inboxLayer.getVisibility() == View.VISIBLE) {
            if (inboxWebView != null && inboxWebView.canGoBack()) inboxWebView.goBack();
            else closeInboxInApp();
            return;
        }
        if(webView!=null&&webView.canGoBack())webView.goBack(); else super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != INBOX_PERMISSION_REQUEST || pendingInboxPermissionRequest == null) return;
        boolean granted = grantResults.length > 0;
        for (int result : grantResults) granted = granted && result == PackageManager.PERMISSION_GRANTED;
        PermissionRequest request = pendingInboxPermissionRequest;
        String[] resources = pendingInboxPermissionResources;
        pendingInboxPermissionRequest = null;
        pendingInboxPermissionResources = null;
        if (granted && isInboxUrl(request.getOrigin())) request.grant(resources);
        else request.deny();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != INBOX_FILE_CHOOSER_REQUEST || pendingFileChooser == null) return;
        Uri[] results = resultCode == RESULT_OK
            ? WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            : null;
        pendingFileChooser.onReceiveValue(results);
        pendingFileChooser = null;
    }

    @Override
    protected void onPause() {
        if (inboxLayer != null && inboxLayer.getVisibility() == View.VISIBLE) pauseInboxWebView();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        Bundle webState = new Bundle();
        if (webView != null) webView.saveState(webState);
        outState.putBundle("webview_state", webState);
        if (inboxWebView != null) {
            Bundle inboxState = new Bundle();
            inboxWebView.saveState(inboxState);
            outState.putBundle("inbox_webview_state", inboxState);
            outState.putBoolean("inbox_visible", inboxLayer != null && inboxLayer.getVisibility() == View.VISIBLE);
        }
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (pendingInboxPermissionRequest != null) {
            pendingInboxPermissionRequest.deny();
            pendingInboxPermissionRequest = null;
        }
        pendingInboxPermissionResources = null;
        if (pendingFileChooser != null) {
            pendingFileChooser.onReceiveValue(null);
            pendingFileChooser = null;
        }
        if (nativeRadioReceiverRegistered && nativeRadioStateReceiver != null) {
            unregisterReceiver(nativeRadioStateReceiver);
            nativeRadioReceiverRegistered = false;
        }
        if (inboxWebView != null) {
            inboxWebView.stopLoading();
            inboxWebView.destroy();
            inboxWebView = null;
        }
        if(webView!=null){webView.stopLoading();webView.destroy();}
        super.onDestroy();
    }
}