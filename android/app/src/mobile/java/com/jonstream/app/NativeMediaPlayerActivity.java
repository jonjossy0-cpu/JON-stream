package com.jonstream.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.MimeTypes;
import androidx.media3.session.MediaController;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Native TV/Radio playback screen backed by the shared Media3 session. */
public final class NativeMediaPlayerActivity extends Activity {
    public static final String EXTRA_KIND = "com.jonstream.app.player.KIND";
    public static final String EXTRA_TITLE = "com.jonstream.app.player.TITLE";
    public static final String EXTRA_LOGO = "com.jonstream.app.player.LOGO";
    public static final String EXTRA_SOURCES = "com.jonstream.app.player.SOURCES";
    private static final int BG = Color.rgb(7, 15, 28);
    private static final int PANEL = Color.rgb(15, 29, 48);
    private static final int TEXT = Color.rgb(242, 247, 255);
    private static final int MUTED = Color.rgb(151, 171, 195);
    private static final int CYAN = Color.rgb(47, 196, 255);
    private static final int RED = Color.rgb(231, 45, 58);

    private boolean radio;
    private boolean mediaSubmitted;
    private NativePlaybackConnection connection;
    private MediaController controller;
    private PlayerView playerView;
    private TextView status;
    private TextView title;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        radio = NativeChannelCatalogActivity.KIND_RADIO.equals(getIntent().getStringExtra(EXTRA_KIND));
        buildScreen();
        connection = new NativePlaybackConnection();
        connection.connect(this, new NativePlaybackConnection.Callback() {
            @Override public void onConnected(MediaController connected) {
                controller = connected;
                controller.addListener(new Player.Listener() {
                    @Override public void onPlaybackStateChanged(int playbackState) { updateStatus(); }
                    @Override public void onIsPlayingChanged(boolean isPlaying) { updateStatus(); }
                    @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                        if (status != null) status.setText("Stream unavailable — checking backup source…");
                    }
                });
                if (playerView != null) playerView.setPlayer(controller);
                if (!mediaSubmitted) {
                    mediaSubmitted = true;
                    startRequestedMedia();
                }
                updateStatus();
            }

            @Override public void onError(String message) {
                if (status != null) status.setText("Player connection failed: " + message);
            }
        });
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.setBackground(round(PANEL, 16));
        TextView back = text("‹", 30, CYAN, true);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(40), dp(46)));
        title = text(getIntent().getStringExtra(EXTRA_TITLE) == null ? "JON Stream" : getIntent().getStringExtra(EXTRA_TITLE), 16, TEXT, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(header);

        if (radio) {
            LinearLayout audioCard = new LinearLayout(this);
            audioCard.setOrientation(LinearLayout.VERTICAL);
            audioCard.setGravity(Gravity.CENTER);
            audioCard.setPadding(dp(24), dp(34), dp(24), dp(34));
            audioCard.setBackground(gradient());
            TextView icon = text("♫", 58, CYAN, true);
            icon.setGravity(Gravity.CENTER);
            TextView label = text("JON STREAM RADIO", 12, Color.WHITE, true);
            label.setLetterSpacing(0.15f);
            label.setGravity(Gravity.CENTER);
            audioCard.addView(icon);
            audioCard.addView(label);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, dp(230));
            cardParams.topMargin = dp(18);
            root.addView(audioCard, cardParams);
        } else {
            playerView = new PlayerView(this);
            playerView.setUseController(true);
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
            playerView.setBackgroundColor(Color.BLACK);
            LinearLayout.LayoutParams playerParams = new LinearLayout.LayoutParams(-1, 0, 1f);
            playerParams.topMargin = dp(16);
            root.addView(playerView, playerParams);
        }

        status = text("Connecting to Media3…", 12, MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(14), 0, dp(12));
        root.addView(status);

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        Button playPause = actionButton("PLAY / PAUSE", CYAN);
        playPause.setOnClickListener(v -> {
            if (controller == null) return;
            if (controller.isPlaying()) controller.pause(); else controller.play();
            updateStatus();
        });
        Button stop = actionButton("STOP", RED);
        stop.setOnClickListener(v -> {
            if (controller != null) {
                controller.stop();
                controller.clearMediaItems();
                updateStatus();
            }
        });
        controls.addView(playPause, new LinearLayout.LayoutParams(0, dp(46), 1f));
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        stopParams.leftMargin = dp(8);
        controls.addView(stop, stopParams);
        root.addView(controls);
        setContentView(root);
    }

    private void startRequestedMedia() {
        try {
            String raw = getIntent().getStringExtra(EXTRA_SOURCES);
            JSONArray sources = new JSONArray(raw == null ? "[]" : raw);
            List<MediaItem> items = new ArrayList<>();
            String mediaTitle = getIntent().getStringExtra(EXTRA_TITLE);
            String logo = getIntent().getStringExtra(EXTRA_LOGO);
            Uri artworkUri = null;
            if (logo != null && logo.regionMatches(true, 0, "https://", 0, 8)) {
                try {
                    Uri candidate = Uri.parse(logo.trim());
                    if (candidate.getHost() != null) artworkUri = candidate;
                } catch (Exception ignored) {
                    artworkUri = null;
                }
            }
            for (int i = 0; i < sources.length(); i++) {
                JSONObject source = sources.optJSONObject(i);
                if (source == null) continue;
                String url = source.optString("url", "").trim();
                Uri uri = Uri.parse(url);
                if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) continue;
                MediaItem.Builder builder = new MediaItem.Builder().setUri(uri);
                String mime = inferMimeType(uri);
                if (!mime.isEmpty()) builder.setMimeType(mime);
                MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                        .setTitle(mediaTitle == null ? "JON Stream" : mediaTitle)
                        .setArtist("JON MEDIA SERVICE");
                // Carry the selected channel/station artwork into the system media card
                // and lock-screen metadata. Only HTTPS artwork is accepted.
                if (artworkUri != null) metadata.setArtworkUri(artworkUri);
                builder.setMediaMetadata(metadata.build());
                items.add(builder.build());
            }
            if (items.isEmpty()) {
                status.setText("No valid stream source is available.");
                return;
            }
            controller.setMediaItems(items, true);
            controller.prepare();
            controller.play();
            updateStatus();
        } catch (Exception error) {
            status.setText("Could not open this stream.");
        }
    }

    private String inferMimeType(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase();
        if (path.endsWith(".m3u8") || path.endsWith(".m3u")) return MimeTypes.APPLICATION_M3U8;
        if (path.endsWith(".mpd")) return MimeTypes.APPLICATION_MPD;
        if (path.endsWith(".mp4")) return radio ? MimeTypes.AUDIO_MP4 : MimeTypes.VIDEO_MP4;
        if (path.endsWith(".mp3")) return MimeTypes.AUDIO_MPEG;
        if (path.endsWith(".aac")) return MimeTypes.AUDIO_AAC;
        if (path.endsWith(".ogg") || path.endsWith(".opus")) return MimeTypes.AUDIO_OGG;
        return "";
    }

    private void updateStatus() {
        if (controller == null || status == null) return;
        if (controller.getPlaybackState() == androidx.media3.common.Player.STATE_BUFFERING) status.setText("Buffering…");
        else if (controller.isPlaying()) status.setText("●  Playing");
        else if (controller.getPlaybackState() == androidx.media3.common.Player.STATE_READY) status.setText("Ⅱ  Paused");
        else status.setText("Ready");
    }

    private Button actionButton(String label, int color) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(10);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setBackground(round(color, 12));
        return button;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private GradientDrawable gradient() {
        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(13, 55, 86), Color.rgb(15, 30, 55), Color.rgb(63, 20, 37)}
        );
        shape.setCornerRadius(dp(20));
        shape.setStroke(dp(1), Color.rgb(37, 91, 125));
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Video should not continue as audio when its native TV screen is backgrounded.
        if (!radio && controller != null && controller.isPlaying()) controller.pause();
    }

    @Override
    public void onBackPressed() {
        if (!radio && controller != null) {
            controller.stop();
            controller.clearMediaItems();
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        if (connection != null) connection.release();
        super.onDestroy();
    }
}
