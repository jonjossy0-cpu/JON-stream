package com.jonstream.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.net.Uri;

import java.util.ArrayList;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/**
 * Shared Media3 playback owner for the full-native Mobile app.
 *
 * TV and Radio controllers will attach to this one player rather than creating
 * independent ExoPlayer instances. The existing WebView and Radio services are
 * intentionally left active until the native parity tests are complete.
 */
public final class NativePlaybackService extends MediaSessionService {
    private ExoPlayer player;
    private MediaSession mediaSession;

    @Override
    public void onCreate() {
        super.onCreate();

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("JON Stream Android")
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .setAllowCrossProtocolRedirects(false);
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(this, http);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(data))
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true);
        player.setHandleAudioBecomingNoisy(true);

        Intent launch = new Intent(this, NativeAppShellActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent sessionActivity = PendingIntent.getActivity(this, 7410, launch, flags);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(androidx.media3.common.PlaybackException error) {
                // Fail over inside the current logical channel. Previous/Next always
                // move between channels/stations, never between backup URLs.
                int currentIndex = player.getCurrentMediaItemIndex();
                MediaItem current = player.getCurrentMediaItem();
                if (current == null || currentIndex < 0) return;

                Bundle previousExtras = current.mediaMetadata.extras;
                if (previousExtras == null) return;
                ArrayList<String> backups = previousExtras.getStringArrayList(NativeMediaPlayerActivity.EXTRA_BACKUPS);
                int backupIndex = previousExtras.getInt(NativeMediaPlayerActivity.EXTRA_BACKUP_INDEX, 0);
                if (backups == null) return;

                while (backupIndex < backups.size()) {
                    String candidate = backups.get(backupIndex++);
                    Uri uri = Uri.parse(candidate == null ? "" : candidate.trim());
                    if (uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme())) continue;

                    Bundle nextExtras = new Bundle(previousExtras);
                    nextExtras.putInt(NativeMediaPlayerActivity.EXTRA_BACKUP_INDEX, backupIndex);
                    MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                            .setTitle(current.mediaMetadata.title)
                            .setArtist(current.mediaMetadata.artist)
                            .setExtras(nextExtras);
                    if (current.mediaMetadata.artworkUri != null) {
                        metadata.setArtworkUri(current.mediaMetadata.artworkUri);
                    }

                    MediaItem retry = current.buildUpon()
                            .setUri(uri)
                            .setMediaMetadata(metadata.build())
                            .build();
                    player.replaceMediaItem(currentIndex, retry);
                    player.seekTo(currentIndex, 0L);
                    player.prepare();
                    player.play();
                    return;
                }
                // Keep the failed channel selected; do not silently jump to a
                // different channel or expose a backup as a queue item.
            }
        });

        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(sessionActivity)
                .build();
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    public ExoPlayer getPlayerForServiceDiagnostics() {
        return player;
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
