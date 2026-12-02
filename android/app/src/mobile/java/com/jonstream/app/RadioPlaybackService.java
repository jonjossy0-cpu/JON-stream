package com.jonstream.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/**
 * Mobile 7.4 native Radio playback service.
 *
 * This is an additive foundation: the existing WebView Radio remains the
 * active playback path until the JavaScript bridge and device tests are ready.
 * The service accepts only HTTPS station URLs and uses Media3's media session
 * notification/transport integration for background playback.
 */
public final class RadioPlaybackService extends MediaSessionService {
    public static final String ACTION_PLAY = "com.jonstream.app.radio.PLAY";
    public static final String ACTION_PAUSE = "com.jonstream.app.radio.PAUSE";
    public static final String ACTION_STOP = "com.jonstream.app.radio.STOP";
    public static final String ACTION_SET_VOLUME = "com.jonstream.app.radio.SET_VOLUME";

    public static final String EXTRA_URL = "com.jonstream.app.radio.URL";
    public static final String EXTRA_TITLE = "com.jonstream.app.radio.TITLE";
    public static final String EXTRA_MIME_TYPE = "com.jonstream.app.radio.MIME_TYPE";
    public static final String EXTRA_VOLUME = "com.jonstream.app.radio.VOLUME";

    private ExoPlayer player;
    private MediaSession mediaSession;

    @Override
    public void onCreate() {
        super.onCreate();

        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                true
        );
        player.setHandleAudioBecomingNoisy(true);

        Intent launchIntent = new Intent(this, MainActivity.class);
        int pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingIntentFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent sessionActivity = PendingIntent.getActivity(
                this, 7402, launchIntent, pendingIntentFlags
        );

        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(sessionActivity)
                .build();
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int result = super.onStartCommand(intent, flags, startId);
        if (intent == null || intent.getAction() == null) return result;

        String action = intent.getAction();
        if (ACTION_PLAY.equals(action)) {
            playStation(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            if (player != null) player.pause();
        } else if (ACTION_STOP.equals(action)) {
            if (player != null) {
                player.stop();
                player.clearMediaItems();
            }
            stopSelf(startId);
        } else if (ACTION_SET_VOLUME.equals(action)) {
            if (player != null) {
                float volume = intent.getFloatExtra(EXTRA_VOLUME, 1f);
                player.setVolume(Math.max(0f, Math.min(1f, volume)));
            }
        }
        return result;
    }

    private void playStation(Intent intent) {
        String rawUrl = intent.getStringExtra(EXTRA_URL);
        if (rawUrl == null || rawUrl.trim().isEmpty()) return;

        Uri uri = Uri.parse(rawUrl.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null) {
            return;
        }

        String title = intent.getStringExtra(EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) title = "JON Stream Radio";

        String mimeType = intent.getStringExtra(EXTRA_MIME_TYPE);
        MediaItem.Builder item = new MediaItem.Builder()
                .setUri(uri)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(title.trim())
                        .setArtist("JON MEDIA SERVICE")
                        .setAlbum("JON Stream • Live Radio")
                        .build());
        if (mimeType != null && !mimeType.trim().isEmpty()) {
            item.setMimeType(mimeType.trim());
        }

        player.setMediaItem(item.build());
        player.prepare();
        player.play();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (player == null || !player.getPlayWhenReady()
                || player.getPlaybackState() == androidx.media3.common.Player.STATE_IDLE
                || player.getPlaybackState() == androidx.media3.common.Player.STATE_ENDED) {
            stopSelf();
        }
        // Keep a playing or buffering radio session alive after the app task is dismissed.
    }

    @Override
    public void onDestroy() {
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
