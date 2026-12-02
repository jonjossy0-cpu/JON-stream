package com.jonstream.app;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.webkit.WebSettings;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Mobile-only inline Media3 surface. The WebView remains above it for JON UI controls. */
final class NativeInlinePlayer {
    private final Context context;
    private final FrameLayout container;
    private final PlayerView playerView;
    private ExoPlayer player;
    private JSONArray sources = new JSONArray();
    private int sourceIndex = -1;
    private boolean userPaused;
    private float volume = 1f;
    private float speed = 1f;
    private boolean muted;

    NativeInlinePlayer(Context context) {
        this.context = context;
        container = new FrameLayout(context);
        container.setBackgroundColor(Color.BLACK);
        container.setVisibility(View.GONE);
        playerView = new PlayerView(context);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setKeepScreenOn(true);
        playerView.setVideoTextureView(new TextureView(context));
        container.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
    }

    View getView() { return container; }

    void setBounds(int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) container.getLayoutParams();
        if (lp == null) lp = new FrameLayout.LayoutParams(width, height);
        lp.width = width;
        lp.height = height;
        lp.leftMargin = left;
        lp.topMargin = top;
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
        container.setLayoutParams(lp);
    }

    void setVisible(boolean visible) {
        container.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) pause();
    }

    boolean open(String payload) {
        try {
            JSONObject data = new JSONObject(payload);
            JSONArray incoming = data.optJSONArray("sources");
            if (incoming == null || incoming.length() == 0 || incoming.length() > 20) return false;
            JSONArray checked = new JSONArray();
            for (int i = 0; i < incoming.length(); i++) {
                JSONObject item = incoming.optJSONObject(i);
                if (item == null) return false;
                String url = item.optString("url", "").trim();
                String mime = item.optString("mimeType", "").trim();
                Uri uri = Uri.parse(url);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return false;
                if (!("application/x-mpegURL".equalsIgnoreCase(mime)
                        || "application/vnd.apple.mpegurl".equalsIgnoreCase(mime)
                        || "application/dash+xml".equalsIgnoreCase(mime)
                        || "video/mp4".equalsIgnoreCase(mime)
                        || "video/webm".equalsIgnoreCase(mime)
                        || "video/mp2t".equalsIgnoreCase(mime))) return false;
                JSONObject safe = new JSONObject();
                safe.put("url", url);
                safe.put("mimeType", mime);
                checked.put(safe);
            }
            sources = checked;
            userPaused = false;
            sourceIndex = -1;
            container.setVisibility(View.VISIBLE);
            playSource(0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void playSource(int index) {
        if (index < 0 || index >= sources.length()) {
            releasePlayer();
            container.setVisibility(View.GONE);
            if (context instanceof MainActivity) ((MainActivity) context).onNativePlaybackFailed();
            return;
        }
        sourceIndex = index;
        JSONObject item = sources.optJSONObject(index);
        Uri uri = Uri.parse(item == null ? "" : item.optString("url", ""));
        String mime = item == null ? "" : item.optString("mimeType", "");
        releasePlayer();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(WebSettings.getDefaultUserAgent(context))
                .setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
                .setAllowCrossProtocolRedirects(false);
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(context, http);
        player = new ExoPlayer.Builder(context)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(data)).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setVolume(muted ? 0f : volume);
        player.setPlaybackSpeed(speed);
        final ExoPlayer attempt = player;
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException error) {
                if (player == attempt) playSource(sourceIndex + 1);
            }
        });
        playerView.setPlayer(player);
        MediaItem.Builder media = new MediaItem.Builder().setUri(uri);
        if (!mime.isEmpty()) media.setMimeType(mime);
        player.setMediaItem(media.build());
        player.prepare();
        if (!userPaused) player.play();
    }

    boolean isPlaying() { return player != null && player.isPlaying(); }
    void play() { userPaused = false; if (player != null) player.play(); }
    void pause() { userPaused = true; if (player != null) player.pause(); }
    void togglePlay() { if (player == null) return; if (player.isPlaying()) pause(); else play(); }
    void stop() { userPaused = true; releasePlayer(); container.setVisibility(View.GONE); }
    void mute(boolean value) { muted = value; applyVolume(); }
    boolean isMuted() { return muted; }
    void setVolume(float value) { volume = Math.max(0f, Math.min(1f, value)); muted = volume == 0f; applyVolume(); }
    private void applyVolume() { if (player != null) player.setVolume(muted ? 0f : volume); }
    void setSpeed(float value) { speed = Math.max(0.25f, Math.min(4f, value)); if (player != null) player.setPlaybackSpeed(speed); }
    void seekBy(long seconds) { if (player != null && player.isCurrentMediaItemSeekable()) player.seekTo(Math.max(0L, player.getCurrentPosition() + seconds * 1000L)); }
    void setFit(String fit) {
        if ("cover".equals(fit)) playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        else if ("fill".equals(fit)) playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
        else playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
    }
    void release() { releasePlayer(); }
    private void releasePlayer() {
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) { player.release(); player = null; }
    }
}
