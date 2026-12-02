package com.jonstream.app;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.AudioAttributes;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

/**
 * Isolated native playback surface for Mobile 7.4.
 *
 * This Activity is deliberately not wired into the existing WebView flow yet.
 * It can be integrated only after stream URL, fallback, entitlement and
 * channel-selection contracts have been verified.
 */
public final class NativePlayerActivity extends Activity {
    public static final String EXTRA_STREAM_URL = "com.jonstream.app.extra.STREAM_URL";
    public static final String EXTRA_MIME_TYPE = "com.jonstream.app.extra.MIME_TYPE";
    public static final String EXTRA_TITLE = "com.jonstream.app.extra.TITLE";

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView errorView;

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
        errorView.setTextSize(16);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(24, 16, 24, 16);
        errorView.setBackgroundColor(0xCC202020);
        errorView.setVisibility(View.GONE);
        errorView.setOnClickListener(v -> prepareAndPlay());
        FrameLayout.LayoutParams errorParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        errorParams.setMargins(24, 0, 24, 36);
        root.addView(errorView, errorParams);

        setContentView(root);
        prepareAndPlay();
    }

    private void prepareAndPlay() {
        String streamUrl = getIntent().getStringExtra(EXTRA_STREAM_URL);
        if (streamUrl == null || streamUrl.trim().isEmpty()) {
            showError("No stream URL was supplied.");
            return;
        }

        Uri uri;
        try {
            uri = Uri.parse(streamUrl.trim());
            if (!("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()))) {
                showError("Unsupported stream URL.");
                return;
            }
        } catch (RuntimeException invalidUri) {
            showError("Invalid stream URL.");
            return;
        }

        if (player != null) {
            player.release();
            player = null;
        }

        String mimeType = getIntent().getStringExtra(EXTRA_MIME_TYPE);
        if (mimeType == null || mimeType.trim().isEmpty()) {
            String path = uri.getLastPathSegment();
            String lowerPath = path == null ? "" : path.toLowerCase();
            if (lowerPath.endsWith(".m3u8")) mimeType = MimeTypes.APPLICATION_M3U8;
            else if (lowerPath.endsWith(".mpd")) mimeType = MimeTypes.APPLICATION_MPD;
        }

        MediaItem.Builder mediaItemBuilder = new MediaItem.Builder().setUri(uri);
        if (mimeType != null && !mimeType.trim().isEmpty()) {
            mediaItemBuilder.setMimeType(mimeType.trim());
        }
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title != null && !title.trim().isEmpty()) {
            mediaItemBuilder.setMediaMetadata(
                    new androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(title.trim())
                            .build()
            );
        }

        errorView.setVisibility(View.GONE);
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                true
        );
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                showError("Playback error: " + error.getErrorCodeName()
                        + "\nTap here to retry.");
            }
        });

        playerView.setPlayer(player);
        player.setMediaItem(mediaItemBuilder.build());
        player.prepare();
        player.play();
    }

    private void showError(String message) {
        if (errorView != null) {
            errorView.setText(message);
            errorView.setVisibility(View.VISIBLE);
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
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
