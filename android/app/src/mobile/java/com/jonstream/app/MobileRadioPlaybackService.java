package com.jonstream.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.media3.session.CommandButton;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionResult;
import androidx.media3.common.util.UnstableApi;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.Arrays;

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

@UnstableApi
public final class MobileRadioPlaybackService extends MediaSessionService {
    public static final String ACTION_NEXT = "com.jonstream.app.radio.NEXT";
    public static final String ACTION_PREVIOUS = "com.jonstream.app.radio.PREVIOUS";
    private static final String COMMAND_NEXT = "com.jonstream.app.radio.COMMAND_NEXT";
    private static final String COMMAND_PREVIOUS = "com.jonstream.app.radio.COMMAND_PREVIOUS";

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
        SessionCommand previousCommand = new SessionCommand(COMMAND_PREVIOUS, Bundle.EMPTY);
        SessionCommand nextCommand = new SessionCommand(COMMAND_NEXT, Bundle.EMPTY);
        java.util.List<CommandButton> mediaButtons = Arrays.asList(
            new CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                .setDisplayName("Previous station")
                .setSessionCommand(previousCommand)
                .setSlots(new int[]{CommandButton.SLOT_BACK})
                .build(),
            new CommandButton.Builder(CommandButton.ICON_NEXT)
                .setDisplayName("Next station")
                .setSessionCommand(nextCommand)
                .setSlots(new int[]{CommandButton.SLOT_FORWARD})
                .build()
        );

        MediaSession.Callback callback = new MediaSession.Callback() {
            @Override
            public ListenableFuture<MediaSession.ConnectionResult> onConnectAsync(
                    MediaSession session, MediaSession.ControllerInfo controller) {
                if (!controller.isTrusted()) {
                    return Futures.immediateFuture(MediaSession.ConnectionResult.reject());
                }
                SessionCommands commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(previousCommand)
                    .add(nextCommand)
                    .build();
                MediaSession.ConnectionResult result =
                    new MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailableSessionCommands(commands)
                        .setMediaButtonPreferences(mediaButtons)
                        .build();
                return Futures.immediateFuture(result);
            }

            @Override
            public ListenableFuture<SessionResult> onCustomCommand(
                    MediaSession session, MediaSession.ControllerInfo controller,
                    SessionCommand command, Bundle args) {
                if (!controller.isTrusted()) {
                    return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED));
                }
                if (COMMAND_PREVIOUS.equals(command.customAction)) {
                    sendBroadcast(new Intent(ACTION_PREVIOUS).setPackage(getPackageName()));
                } else if (COMMAND_NEXT.equals(command.customAction)) {
                    sendBroadcast(new Intent(ACTION_NEXT).setPackage(getPackageName()));
                }
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
        };

        mediaSession = new MediaSession.Builder(this, player)
            .setCallback(callback)
            .setMediaButtonPreferences(mediaButtons)
            .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && isAppCommand(intent.getAction())
                && !RadioCommandAuthenticator.verify(this, intent)) {
            publishState("error", false, "Rejected an unauthenticated radio control request");
            // If this was a fresh, unauthenticated start, stop it before the
            // foreground-service start deadline. Never kill an existing stream
            // merely because another app attempted to inject a command.
            if (player == null || player.getMediaItemCount() == 0) stopSelf(startId);
            return START_NOT_STICKY;
        }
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

    private boolean isAppCommand(String action) {
        return ACTION_PLAY.equals(action) || ACTION_PAUSE.equals(action)
            || ACTION_STOP.equals(action) || ACTION_VOLUME.equals(action);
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
