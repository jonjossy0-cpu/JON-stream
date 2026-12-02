package com.jonstream.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.webkit.WebSettings;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.AudioAttributes;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Native TV playback surface for Mobile 7.4.
 *
 * This Activity receives a validated, ordered source list from the existing
 * channel-selection flow. Premium and parental gates remain in the existing
 * WebView flow and run before this Activity is launched.
 */
public final class NativePlayerActivity extends Activity {
    public static final String EXTRA_SOURCES_JSON = "com.jonstream.app.extra.SOURCES_JSON";
    public static final String EXTRA_TITLE = "com.jonstream.app.extra.TITLE";
    public static final String EXTRA_FALLBACK_URL = "com.jonstream.app.extra.FALLBACK_URL";
    public static final String EXTRA_FALLBACK_NAME = "com.jonstream.app.extra.FALLBACK_NAME";
    public static final String EXTRA_FALLBACK_INDEX = "com.jonstream.app.extra.FALLBACK_INDEX";
    public static final String EXTRA_FALLBACK_SOURCE_INDEX = "com.jonstream.app.extra.FALLBACK_SOURCE_INDEX";
    public static final String EXTRA_FALLBACK_RESET_RETRY = "com.jonstream.app.extra.FALLBACK_RESET_RETRY";
    public static final String EXTRA_FALLBACK_NAVIGATION = "com.jonstream.app.extra.FALLBACK_NAVIGATION";

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView errorView;
    private Button compatibilityButton;
    private JSONArray sources;
    private int sourceIndex = -1;
    private int fallbackIndex;
    private int fallbackSourceIndex;
    private boolean fallbackResetRetry;
    private boolean fallbackNavigation;
    private String fallbackUrl = "";
    private String fallbackName = "TV Channel";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enterImmersiveMode();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setUseController(true);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        errorView = new TextView(this);
        errorView.setTextColor(Color.WHITE);
        errorView.setTextSize(15);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(24, 16, 24, 16);
        errorView.setBackgroundColor(0xCC202020);
        errorView.setVisibility(View.GONE);
        errorView.setOnClickListener(v -> tryNextSource(sourceIndex + 1));
        FrameLayout.LayoutParams errorParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        errorParams.setMargins(24, 0, 24, 88);
        root.addView(errorView, errorParams);

        compatibilityButton = new Button(this);
        compatibilityButton.setText("TRY COMPATIBILITY PLAYER");
        compatibilityButton.setVisibility(View.GONE);
        compatibilityButton.setOnClickListener(v -> returnToCompatibilityPlayer());
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
        );
        buttonParams.setMargins(16, 0, 16, 24);
        root.addView(compatibilityButton, buttonParams);

        setContentView(root);

        fallbackUrl = getIntent().getStringExtra(EXTRA_FALLBACK_URL);
        fallbackName = getIntent().getStringExtra(EXTRA_FALLBACK_NAME);
        if (fallbackName == null || fallbackName.trim().isEmpty()) fallbackName = "TV Channel";
        fallbackIndex = getIntent().getIntExtra(EXTRA_FALLBACK_INDEX, 0);
        fallbackSourceIndex = getIntent().getIntExtra(EXTRA_FALLBACK_SOURCE_INDEX, 0);
        fallbackResetRetry = getIntent().getBooleanExtra(EXTRA_FALLBACK_RESET_RETRY, true);
        fallbackNavigation = getIntent().getBooleanExtra(EXTRA_FALLBACK_NAVIGATION, false);

        try {
            sources = new JSONArray(getIntent().getStringExtra(EXTRA_SOURCES_JSON));
        } catch (Exception ignored) {
            sources = new JSONArray();
        }
        if (sources.length() == 0) {
            showExhausted("No supported native stream sources were supplied.");
        } else {
            tryNextSource(0);
        }
    }

    private void tryNextSource(int nextIndex) {
        if (nextIndex < 0 || sources == null || nextIndex >= sources.length()) {
            showExhausted("Native playback could not open the available sources.\nTap to retry or use the compatibility player.");
            return;
        }

        JSONObject item = sources.optJSONObject(nextIndex);
        String rawUrl = item == null ? "" : item.optString("url", "").trim();
        String mimeType = item == null ? "" : item.optString("mimeType", "").trim();
        Uri uri = Uri.parse(rawUrl);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            tryNextSource(nextIndex + 1);
            return;
        }

        sourceIndex = nextIndex;
        releasePlayer();
        errorView.setVisibility(View.GONE);
        compatibilityButton.setVisibility(View.GONE);

        MediaItem.Builder mediaBuilder = new MediaItem.Builder().setUri(uri);
        if (!mimeType.isEmpty()) mediaBuilder.setMimeType(mimeType);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title != null && !title.trim().isEmpty()) {
            mediaBuilder.setMediaMetadata(
                    new androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(title.trim())
                            .build()
            );
        }

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(WebSettings.getDefaultUserAgent(this))
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000)
                .setAllowCrossProtocolRedirects(false);
        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(this, httpFactory);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
                .build();
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                true
        );

        final ExoPlayer attemptPlayer = player;
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                if (player != attemptPlayer) return;
                tryNextSource(sourceIndex + 1);
            }
        });

        playerView.setPlayer(player);
        player.setMediaItem(mediaBuilder.build());
        player.prepare();
        player.play();
    }

    private void showExhausted(String message) {
        releasePlayer();
        if (errorView != null) {
            errorView.setText(message);
            errorView.setOnClickListener(v -> tryNextSource(0));
            errorView.setVisibility(View.VISIBLE);
        }
        if (compatibilityButton != null) compatibilityButton.setVisibility(View.VISIBLE);
    }

    private void returnToCompatibilityPlayer() {
        Intent result = new Intent();
        result.putExtra(EXTRA_FALLBACK_URL, fallbackUrl);
        result.putExtra(EXTRA_FALLBACK_NAME, fallbackName);
        result.putExtra(EXTRA_FALLBACK_INDEX, fallbackIndex);
        result.putExtra(EXTRA_FALLBACK_SOURCE_INDEX, fallbackSourceIndex);
        result.putExtra(EXTRA_FALLBACK_RESET_RETRY, fallbackResetRetry);
        result.putExtra(EXTRA_FALLBACK_NAVIGATION, fallbackNavigation);
        setResult(RESULT_FIRST_USER, result);
        finish();
    }

    private void releasePlayer() {
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersiveMode();
        if (player != null) player.play();
    }

    @Override
    protected void onPause() {
        if (player != null) player.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }
}
