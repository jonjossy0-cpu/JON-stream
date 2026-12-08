package com.jonstream.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    public static final String EXTRA_QUEUE = "com.jonstream.app.player.QUEUE";
    public static final String EXTRA_QUEUE_INDEX = "com.jonstream.app.player.QUEUE_INDEX";
    public static final String EXTRA_BACKUPS = "com.jonstream.app.player.BACKUPS";
    public static final String EXTRA_BACKUP_INDEX = "com.jonstream.app.player.BACKUP_INDEX";
    public static final String EXTRA_RESULT_QUEUE_INDEX = "com.jonstream.app.player.RESULT_QUEUE_INDEX";
    public static final String EXTRA_PROMO_JSON = "com.jonstream.app.player.PROMO_JSON";
    private static final int BG = Color.rgb(7, 17, 31);
    private static final int PANEL = Color.rgb(17, 29, 46);
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = Color.rgb(135, 151, 170);
    private static final int CYAN = Color.rgb(47, 196, 255);
    private static final int RED = Color.rgb(227, 27, 35);

    private boolean radio;
    private boolean mediaSubmitted;
    private NativePlaybackConnection connection;
    private MediaController controller;
    private PlayerView playerView;
    private TextView status;
    private TextView title;
    private Button previousButton;
    private Button nextButton;
    private LinearLayout sponsorCard;
    private ImageView sponsorImage;
    private ImageView newsLogo;
    private TextView newsTicker;
    private final Handler promoHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final ArrayList<String> sponsorPhotos = new ArrayList<>();
    private boolean sponsorEnabled;
    private boolean newsEnabled;
    private String newsText = "";
    private String newsLogoUrl = "";
    private int sponsorIndex;
    private String currentSponsorUrl = "";
    private final Runnable sponsorStep = this::showNextSponsor;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        radio = NativeChannelCatalogActivity.KIND_RADIO.equals(getIntent().getStringExtra(EXTRA_KIND));
        readPromoSettings();
        buildScreen();
        if (!radio) startSponsorRotation();
        connection = new NativePlaybackConnection();
        connection.connect(this, new NativePlaybackConnection.Callback() {
            @Override public void onConnected(MediaController connected) {
                controller = connected;
                controller.addListener(new Player.Listener() {
                    @Override public void onPlaybackStateChanged(int playbackState) { updateStatus(); }
                    @Override public void onIsPlayingChanged(boolean isPlaying) { updateStatus(); }
                    @Override public void onMediaItemTransition(MediaItem mediaItem, int reason) {
                        if (title != null && mediaItem != null && mediaItem.mediaMetadata.title != null) {
                            title.setText(mediaItem.mediaMetadata.title);
                        }
                        updateNavigationControls();
                    }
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
        back.setOnClickListener(v -> onBackPressed());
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
            FrameLayout videoStage = new FrameLayout(this);
            videoStage.setBackgroundColor(Color.BLACK);
            videoStage.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
            sponsorCard = new LinearLayout(this);
            sponsorCard.setOrientation(LinearLayout.VERTICAL);
            sponsorCard.setGravity(Gravity.CENTER);
            sponsorCard.setPadding(dp(7), dp(7), dp(7), dp(6));
            sponsorCard.setBackground(round(Color.rgb(10, 42, 67), 13));
            sponsorCard.setVisibility(View.GONE);
            sponsorImage = new ImageView(this);
            sponsorImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
            sponsorCard.addView(sponsorImage, new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView sponsoredLabel = text("SPONSORED", 9, Color.WHITE, true);
            sponsoredLabel.setGravity(Gravity.CENTER);
            sponsoredLabel.setPadding(dp(8), dp(4), dp(8), dp(4));
            sponsoredLabel.setBackground(round(RED, 20));
            sponsorCard.addView(sponsoredLabel);
            FrameLayout.LayoutParams sponsorParams = new FrameLayout.LayoutParams(dp(112), dp(142), Gravity.RIGHT | Gravity.BOTTOM);
            sponsorParams.setMargins(0, 0, dp(12), dp(12));
            videoStage.addView(sponsorCard, sponsorParams);
            LinearLayout.LayoutParams playerParams = new LinearLayout.LayoutParams(-1, 0, 1f);
            playerParams.topMargin = dp(16);
            root.addView(videoStage, playerParams);
        }

        status = text("Connecting to Media3…", 12, MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(14), 0, dp(12));
        root.addView(status);

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        {
            previousButton = actionButton("PREVIOUS", PANEL);
            previousButton.setOnClickListener(v -> {
                if (controller != null && controller.hasPreviousMediaItem()) {
                    controller.seekToPreviousMediaItem();
                }
            });
            controls.addView(previousButton, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        Button playPause = actionButton("PLAY / PAUSE", CYAN);
        playPause.setOnClickListener(v -> {
            if (controller == null) return;
            if (controller.isPlaying()) controller.pause(); else controller.play();
            updateStatus();
        });
        controls.addView(playPause, new LinearLayout.LayoutParams(0, dp(46), 1.25f));
        {
            nextButton = actionButton("NEXT", PANEL);
            nextButton.setOnClickListener(v -> {
                if (controller != null && controller.hasNextMediaItem()) {
                    controller.seekToNextMediaItem();
                }
            });
            controls.addView(nextButton, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        Button stop = actionButton("STOP", RED);
        stop.setOnClickListener(v -> {
            if (controller != null) {
                controller.stop();
                controller.clearMediaItems();
                updateNavigationControls();
                updateStatus();
            }
        });
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        stopParams.leftMargin = dp(8);
        controls.addView(stop, stopParams);
        root.addView(controls);
        if (!radio && newsEnabled && !newsText.trim().isEmpty()) {
            LinearLayout ticker = new LinearLayout(this);
            ticker.setGravity(Gravity.CENTER_VERTICAL);
            ticker.setPadding(dp(9), dp(5), dp(9), dp(5));
            ticker.setBackground(round(Color.rgb(5, 18, 42), 9));
            ticker.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(5, 18, 42)));
            newsLogo = new ImageView(this);
            newsLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ticker.addView(newsLogo, new LinearLayout.LayoutParams(dp(25), dp(25)));
            TextView newsLabel = text("NEWS", 10, Color.WHITE, true);
            newsLabel.setGravity(Gravity.CENTER);
            newsLabel.setPadding(dp(7), dp(4), dp(7), dp(4));
            newsLabel.setBackground(round(RED, 3));
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
            labelParams.leftMargin = dp(7);
            ticker.addView(newsLabel, labelParams);
            newsTicker = text(newsText + "   •   " + newsText, 13, Color.WHITE, true);
            newsTicker.setSingleLine(true);
            newsTicker.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
            newsTicker.setMarqueeRepeatLimit(-1);
            newsTicker.setSelected(true);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
            textParams.leftMargin = dp(8);
            ticker.addView(newsTicker, textParams);
            LinearLayout.LayoutParams tickerParams = new LinearLayout.LayoutParams(-1, dp(38));
            tickerParams.topMargin = dp(10);
            root.addView(ticker, tickerParams);
            loadRemoteImage(newsLogoUrl, newsLogo);
        }
        setContentView(root);
    }

    private void readPromoSettings() {
        try {
            JSONObject promo = new JSONObject(getIntent().getStringExtra(EXTRA_PROMO_JSON) == null ? "{}" : getIntent().getStringExtra(EXTRA_PROMO_JSON));
            newsEnabled = promo.optBoolean("newsEnabled", false);
            newsText = promo.optString("newsText", "").trim();
            newsLogoUrl = safeHttps(promo.optString("newsLogoUrl", ""));
            sponsorEnabled = promo.optBoolean("sponsorEnabled", false);
            JSONArray photos = promo.optJSONArray("sponsorPhotos");
            if (photos != null) {
                for (int i = 0; i < Math.min(20, photos.length()); i++) {
                    String url = safeHttps(photos.optString(i, ""));
                    if (!url.isEmpty() && !sponsorPhotos.contains(url)) sponsorPhotos.add(url);
                }
            }
        } catch (Exception ignored) {
            newsEnabled = false;
            sponsorEnabled = false;
            sponsorPhotos.clear();
        }
    }

    private String safeHttps(String value) {
        try {
            Uri uri = Uri.parse(value == null ? "" : value.trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    ? uri.toString() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private void startSponsorRotation() {
        if (!sponsorEnabled || sponsorPhotos.isEmpty() || sponsorCard == null) return;
        sponsorIndex = 0;
        promoHandler.removeCallbacks(sponsorStep);
        showNextSponsor();
    }

    private void showNextSponsor() {
        if (isFinishing() || sponsorCard == null) return;
        if (!sponsorEnabled || sponsorPhotos.isEmpty()) {
            sponsorCard.setVisibility(View.GONE);
            return;
        }
        if (sponsorIndex >= sponsorPhotos.size()) {
            sponsorCard.setVisibility(View.GONE);
            promoHandler.postDelayed(() -> { sponsorIndex = 0; showNextSponsor(); }, 600_000L);
            return;
        }
        currentSponsorUrl = sponsorPhotos.get(sponsorIndex++);
        sponsorCard.setVisibility(View.VISIBLE);
        sponsorImage.setTag(currentSponsorUrl);
        sponsorImage.setImageDrawable(null);
        loadRemoteImage(currentSponsorUrl, sponsorImage);
        promoHandler.postDelayed(sponsorStep, 10_000L);
    }

    private void loadRemoteImage(String rawUrl, ImageView target) {
        String safe = safeHttps(rawUrl);
        if (safe.isEmpty() || target == null) return;
        target.setTag(safe);
        imageExecutor.execute(() -> {
            HttpURLConnection connection = null;
            Bitmap bitmap = null;
            try {
                URL url = new URL(safe);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(7000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "JON Stream Android");
                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    bitmap = BitmapFactory.decodeStream(connection.getInputStream());
                }
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            final Bitmap result = bitmap;
            if (result != null) runOnUiThread(() -> {
                if (!isFinishing() && safe.equals(target.getTag())) target.setImageBitmap(result);
            });
        });
    }

    private void startRequestedMedia() {
        try {
            String raw = getIntent().getStringExtra(EXTRA_QUEUE);
            JSONArray queue = new JSONArray(raw == null ? "[]" : raw);
            List<MediaItem> items = new ArrayList<>();
            String selectedTitle = "JON Stream";
            int selectedIndex = getIntent().getIntExtra(EXTRA_QUEUE_INDEX, 0);

            for (int i = 0; i < queue.length(); i++) {
                JSONObject row = queue.optJSONObject(i);
                if (row == null) continue;
                String url = row.optString("url", "").trim();
                Uri uri = Uri.parse(url);
                if (uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme())) continue;

                String itemTitle = row.optString("name", "JON Stream");
                String logo = row.optString("logo", "").trim();
                Uri artworkUri = null;
                if (logo.regionMatches(true, 0, "https://", 0, 8)) {
                    try {
                        Uri candidate = Uri.parse(logo);
                        if (candidate.getHost() != null) artworkUri = candidate;
                    } catch (Exception ignored) {
                        artworkUri = null;
                    }
                }

                ArrayList<String> backups = new ArrayList<>();
                JSONArray backupRows = row.optJSONArray("backups");
                if (backupRows != null) {
                    for (int j = 0; j < backupRows.length(); j++) {
                        String backup = backupRows.optString(j, "").trim();
                        Uri backupUri = Uri.parse(backup);
                        if (backupUri.getHost() != null && "https".equalsIgnoreCase(backupUri.getScheme())
                                && !backup.equals(url) && !backups.contains(backup)) {
                            backups.add(backup);
                        }
                    }
                }

                Bundle extras = new Bundle();
                extras.putStringArrayList(EXTRA_BACKUPS, backups);
                extras.putInt(EXTRA_BACKUP_INDEX, 0);
                MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                        .setTitle(itemTitle)
                        .setArtist("JON MEDIA SERVICE")
                        .setExtras(extras);
                if (artworkUri != null) metadata.setArtworkUri(artworkUri);

                MediaItem.Builder builder = new MediaItem.Builder()
                        .setMediaId((radio ? "radio:" : "tv:") + i)
                        .setUri(uri)
                        .setMediaMetadata(metadata.build());
                String mime = inferMimeType(uri);
                if (!mime.isEmpty()) builder.setMimeType(mime);
                items.add(builder.build());

                if (i == selectedIndex) selectedTitle = itemTitle;
            }

            if (items.isEmpty() || selectedIndex < 0 || selectedIndex >= items.size()) {
                status.setText("No valid channel queue is available.");
                return;
            }

            title.setText(selectedTitle);
            controller.setMediaItems(items, selectedIndex, 0L);
            controller.prepare();
            controller.play();
            updateNavigationControls();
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

    private void updateNavigationControls() {
        if (controller == null) return;
        if (previousButton != null) {
            boolean available = controller.hasPreviousMediaItem();
            previousButton.setEnabled(available);
            previousButton.setAlpha(available ? 1f : 0.45f);
        }
        if (nextButton != null) {
            boolean available = controller.hasNextMediaItem();
            nextButton.setEnabled(available);
            nextButton.setAlpha(available ? 1f : 0.45f);
        }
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
        Intent result = new Intent();
        int selected = controller == null ? getIntent().getIntExtra(EXTRA_QUEUE_INDEX, 0)
                : controller.getCurrentMediaItemIndex();
        result.putExtra(EXTRA_RESULT_QUEUE_INDEX, selected);
        setResult(RESULT_OK, result);
        if (controller != null) {
            controller.stop();
            controller.clearMediaItems();
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        promoHandler.removeCallbacksAndMessages(null);
        try { imageExecutor.shutdownNow(); } catch (Exception ignored) {}
        if (connection != null) connection.release();
        super.onDestroy();
    }
}
