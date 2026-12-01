package com.jonstream.app;

import android.content.Intent;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

public final class MobileRadioPlaybackService extends MediaSessionService {
    public static final String ACTION_PLAY = "com.jonstream.app.radio.PLAY";
    public static final String ACTION_PAUSE = "com.jonstream.app.radio.PAUSE";
    public static final String ACTION_STOP = "com.jonstream.app.radio.STOP";
    public static final String ACTION_VOLUME = "com.jonstream.app.radio.VOLUME";
    public static final String ACTION_STATE = "com.jonstream.app.radio.STATE";
    public static final String EXTRA_URL = "stream_url";
    public static final String EXTRA_TITLE = "station_title";
    public static final String EXTRA_VOLUME = "volume";
    public static final String EXTRA_HLS = "is_hls";

    private ExoPlayer player;
    private MediaSession mediaSession;
    private String currentUrl = "";
    private String currentTitle = "";

    @Override public void onCreate() {
        super.onCreate();
        AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build();
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(attributes, true);
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) publishState("buffering", false, "Connecting to radio");
                else if (state == Player.STATE_READY) publishState(player.isPlaying() ? "playing" : "ready", player.isPlaying(), "");
                else if (state == Player.STATE_IDLE && currentUrl.isEmpty()) publishState("stopped", false, "");
            }
            @Override public void onIsPlayingChanged(boolean playing) {
                publishState(playing ? "playing" : "paused", playing, "");
            }
            @Override public void onPlayerError(PlaybackException error) {
                publishState("error", false, error.getMessage() == null ? "Radio stream failed" : error.getMessage());
            }
        });
        mediaSession = new MediaSession.Builder(this, player).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        int result = super.onStartCommand(intent, flags, startId);
        if (intent == null || intent.getAction() == null) return result;
        String action = intent.getAction();
        if (ACTION_PLAY.equals(action)) {
            playStation(intent.getStringExtra(EXTRA_URL), intent.getStringExtra(EXTRA_TITLE),
                intent.getFloatExtra(EXTRA_VOLUME, 1f), intent.getBooleanExtra(EXTRA_HLS, false));
        } else if (ACTION_PAUSE.equals(action)) {
            if (player != null && player.getMediaItemCount() > 0) player.pause(); else stopSelf();
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback();
        } else if (ACTION_VOLUME.equals(action)) {
            if (player != null && player.getMediaItemCount() > 0) player.setVolume(clamp(intent.getFloatExtra(EXTRA_VOLUME, 1f)));
            else stopSelf();
        }
        return result;
    }

    private float clamp(float value) { return Math.max(0f, Math.min(1f, value)); }

    private void playStation(String url, String title, float volume, boolean forceHls) {
        if (player == null || url == null) {
            publishState("error", false, "Radio stream URL is missing");
            stopSelf();
            return;
        }
        Uri uri = Uri.parse(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            publishState("error", false, "Only secure HTTPS radio streams are supported");
            stopSelf();
            return;
        }
        currentTitle = title == null || title.trim().isEmpty() ? "JON Stream Radio" : title.trim();
        player.setVolume(clamp(volume));
        if (url.equals(currentUrl) && player.getMediaItemCount() > 0) {
            if (player.getPlaybackState() == Player.STATE_IDLE || player.getPlaybackState() == Player.STATE_ENDED) player.prepare();
            player.play();
            publishState("connecting", false, "Connecting to " + currentTitle);
            return;
        }
        currentUrl = url;
        Uri logo = Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.jon_logo);
        MediaMetadata metadata = new MediaMetadata.Builder()
            .setTitle(currentTitle)
            .setArtist("JON Stream Radio")
            .setAlbumTitle("JON FM Ethiopia")
            .setArtworkUri(logo)
            .build();
        MediaItem.Builder itemBuilder = new MediaItem.Builder()
            .setMediaId(url)
            .setUri(uri)
            .setMediaMetadata(metadata);
        if (forceHls || url.toLowerCase(java.util.Locale.ROOT).contains(".m3u8")) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
        }
        player.setMediaItem(itemBuilder.build());
        player.prepare();
        player.play();
        publishState("connecting", false, "Connecting to " + currentTitle);
    }

    private void stopPlayback() {
        if (player != null) {
            player.pause();
            player.clearMediaItems();
        }
        currentUrl = "";
        currentTitle = "";
        publishState("stopped", false, "");
        stopSelf();
    }

    private void publishState(String state, boolean playing, String message) {
        Intent intent = new Intent(ACTION_STATE).setPackage(getPackageName());
        intent.putExtra("state", state);
        intent.putExtra("playing", playing);
        intent.putExtra("title", currentTitle);
        intent.putExtra("message", message == null ? "" : message);
        sendBroadcast(intent);
    }

    @Nullable @Override public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override public void onDestroy() {
        if (player != null) { player.release(); player = null; }
        if (mediaSession != null) { mediaSession.release(); mediaSession = null; }
        super.onDestroy();
    }
}
