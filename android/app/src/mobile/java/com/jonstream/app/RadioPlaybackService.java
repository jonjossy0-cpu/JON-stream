package com.jonstream.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/**
 * Mobile 7.4 native Radio playback service.
 *
 * Mobile-only native Radio playback service, invoked through the guarded
 * WebView JavaScript bridge. Unsupported URLs and native playback failures
 * retain the existing WebView audio/HLS.js fallback. The service accepts
 * HTTPS station URLs and uses Media3 media-session controls for background playback.
 */
public final class RadioPlaybackService extends MediaSessionService {
    public static final String ACTION_PLAY = "com.jonstream.app.radio.PLAY";
    public static final String ACTION_PAUSE = "com.jonstream.app.radio.PAUSE";
    public static final String ACTION_STOP = "com.jonstream.app.radio.STOP";
    public static final String ACTION_RESUME = "com.jonstream.app.radio.RESUME";
    public static final String ACTION_EVENT = "com.jonstream.app.radio.EVENT";
    public static final String ACTION_SET_VOLUME = "com.jonstream.app.radio.SET_VOLUME";
    public static final String ACTION_TIMER_START = "com.jonstream.app.radio.TIMER_START";
    public static final String ACTION_TIMER_CANCEL = "com.jonstream.app.radio.TIMER_CANCEL";
    public static final String ACTION_SET_PREMIUM_ACCESS = "com.jonstream.app.radio.SET_PREMIUM_ACCESS";
    public static final String EXTRA_PREMIUM_ALLOWED = "com.jonstream.app.radio.PREMIUM_ALLOWED";
    public static final String EXTRA_TIMER_MINUTES = "com.jonstream.app.radio.TIMER_MINUTES";
    private static final String RADIO_PREFS = "jon_radio_state";

    public static final String EXTRA_URL = "com.jonstream.app.radio.URL";
    public static final String EXTRA_TITLE = "com.jonstream.app.radio.TITLE";
    public static final String EXTRA_MIME_TYPE = "com.jonstream.app.radio.MIME_TYPE";
    public static final String EXTRA_VOLUME = "com.jonstream.app.radio.VOLUME";
    public static final String EXTRA_ARTWORK_URI = "com.jonstream.app.radio.ARTWORK_URI";
    public static final String EXTRA_PLAYLIST_JSON = "com.jonstream.app.radio.PLAYLIST_JSON";
    public static final String EXTRA_STATION_INDEX = "com.jonstream.app.radio.STATION_INDEX";
    public static final String EXTRA_EVENT = "com.jonstream.app.radio.EVENT_TYPE";
    public static final String EXTRA_ERROR = "com.jonstream.app.radio.ERROR";

    private ExoPlayer player;
    private MediaSession mediaSession;
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private final Runnable sleepTimerRunnable = this::finishSleepTimer;
    private final Set<String> premiumStationUrls = new HashSet<>();
    private volatile boolean premiumAccessAllowed;

    @Override
    public void onCreate() {
        super.onCreate();
        RadioCrashDiagnostics.install(this);
        RadioCrashDiagnostics.record(this, "RadioPlaybackService onCreate", null);

        player = new ExoPlayer.Builder(this).build();
        // Keep a live radio station selected when its stream ends; explicit
        // media-session Next/Previous actions still move through the station queue.
        // Keep Next/Previous available for the complete station queue.
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        player.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                true
        );
        player.setHandleAudioBecomingNoisy(true);

        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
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
        // This service is started directly by the app's JavaScript bridge and does not
        // require a MediaController to bind first. Register the session explicitly so
        // MediaSessionService can manage its media notification and foreground state.
        addSession(mediaSession);
        RadioCrashDiagnostics.record(this,
                "Radio MediaSession registered=" + isSessionAdded(mediaSession), null);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_BUFFERING) sendEvent("buffering", null);
                else if (playbackState == Player.STATE_READY) {
                    sendEvent(player.isPlaying() ? "playing" : "paused", null);
                } else if (playbackState == Player.STATE_ENDED) sendEvent("stopped", null);
                persistPlayerState();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying && isCurrentStationPremium() && !premiumAccessAllowed) {
                    player.pause();
                    sendEvent("premium_access_required", null);
                    return;
                }
                persistPlayerState();
                if (player.getPlaybackState() == Player.STATE_READY
                        || player.getPlaybackState() == Player.STATE_BUFFERING) {
                    sendEvent(isPlaying ? "playing" : "paused", null);
                }
            }

            @Override
            public void onMediaItemTransition(MediaItem mediaItem, int reason) {
                if (isCurrentStationPremium() && !premiumAccessAllowed) {
                    // Selection is allowed; Premium audio remains gated.
                    player.pause();
                    sendEvent("premium_access_required", null);
                }
                persistPlayerState();
                sendEvent("station_changed", null);
            }

            @Override
            public void onPlayerError(androidx.media3.common.PlaybackException error) {
                RadioCrashDiagnostics.record(RadioPlaybackService.this,
                        "MEDIA3 PLAYER ERROR code=" + (error == null ? "unknown" : error.errorCode)
                                + " message=" + (error == null ? "unknown" : error.getMessage()), error);
                sendEvent("error", error == null ? "Playback failed" : error.getMessage());
            }
        });
        restoreSleepTimer();
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        boolean appRadioCommand = ACTION_PLAY.equals(action)
                || ACTION_PAUSE.equals(action)
                || ACTION_RESUME.equals(action)
                || ACTION_STOP.equals(action)
                || ACTION_SET_VOLUME.equals(action)
                || ACTION_TIMER_START.equals(action)
                || ACTION_TIMER_CANCEL.equals(action)
                || ACTION_SET_PREMIUM_ACCESS.equals(action);

        // MediaSessionService treats unknown start intents as invalid media-button
        // actions and may stop itself. Pass null for our app-owned commands while still
        // invoking the superclass lifecycle implementation.
        int result = super.onStartCommand(appRadioCommand ? null : intent, flags, startId);
        if (intent == null || action == null) return result;

        RadioCrashDiagnostics.record(this, "RadioPlaybackService onStartCommand action=" + action, null);
        if (ACTION_PLAY.equals(action)) {
            playStation(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            if (player != null) player.pause();
        } else if (ACTION_RESUME.equals(action)) {
            if (player != null) player.play();
        } else if (ACTION_STOP.equals(action)) {
            cancelSleepTimer();
            if (player != null) {
                player.stop();
                player.clearMediaItems();
            }
            persistPlayerState();
            sendEvent("stopped", null);
            stopSelf(startId);
        } else if (ACTION_SET_VOLUME.equals(action)) {
            if (player != null) {
                float volume = intent.getFloatExtra(EXTRA_VOLUME, 1f);
                player.setVolume(Math.max(0f, Math.min(1f, volume)));
            }
        } else if (ACTION_TIMER_START.equals(action)) {
            startSleepTimer(intent.getIntExtra(EXTRA_TIMER_MINUTES, 0));
        } else if (ACTION_TIMER_CANCEL.equals(action)) {
            cancelSleepTimer();
            sendEvent("timer_cancelled", null);
        } else if (ACTION_SET_PREMIUM_ACCESS.equals(action)) {
            premiumAccessAllowed = intent.getBooleanExtra(EXTRA_PREMIUM_ALLOWED, false);
            if (!premiumAccessAllowed && isCurrentStationPremium() && player != null) {
                player.pause();
                sendEvent("premium_access_required", null);
            }
        }
        return result;
    }

    private void sendEvent(String type, String message) {
        Intent event = new Intent(ACTION_EVENT);
        event.setPackage(getPackageName());
        event.putExtra(EXTRA_EVENT, type);
        if (message != null) event.putExtra(EXTRA_ERROR, message);
        sendBroadcast(event);
    }

    private void playStation(Intent intent) {
        String rawUrl = intent.getStringExtra(EXTRA_URL);
        if (rawUrl == null || rawUrl.trim().isEmpty()) { sendEvent("error", "Missing station URL"); return; }

        Uri uri = Uri.parse(rawUrl.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null) {
            sendEvent("error", "Station URL must use HTTPS");
            return;
        }

        float initialVolume = intent.getFloatExtra(EXTRA_VOLUME, 0.8f);
        player.setVolume(Math.max(0f, Math.min(1f, initialVolume)));

        String title = intent.getStringExtra(EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) title = "JON Stream Radio";

        String mimeType = intent.getStringExtra(EXTRA_MIME_TYPE);
        String artwork = intent.getStringExtra(EXTRA_ARTWORK_URI);
        premiumAccessAllowed = intent.getBooleanExtra(EXTRA_PREMIUM_ALLOWED, false);
        String playlistJson = intent.getStringExtra(EXTRA_PLAYLIST_JSON);
        int stationIndex = intent.getIntExtra(EXTRA_STATION_INDEX, 0);
        List<MediaItem> queue = buildStationQueue(playlistJson);
        if (queue != null && !queue.isEmpty() && stationIndex >= 0 && stationIndex < queue.size()) {
            player.setMediaItems(queue, stationIndex, C.TIME_UNSET);
        } else {
            player.setMediaItem(buildMediaItem(uri, title, mimeType, artwork));
        }
        player.prepare();
        player.play();
        persistPlayerState();
    }

    private void persistPlayerState() {
        if (player == null) return;
        MediaItem item = player.getCurrentMediaItem();
        String title = item == null ? "" : String.valueOf(item.mediaMetadata.title == null ? "" : item.mediaMetadata.title);
        String url = item == null || item.localConfiguration == null ? "" : item.localConfiguration.uri.toString();
        getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).edit()
                // "Connected" must reflect actual audio output, not merely a play request.
                .putBoolean("isPlaying", player.isPlaying())
                .putBoolean("isBuffering", player.getPlaybackState() == Player.STATE_BUFFERING)
                .putBoolean("playWhenReady", player.getPlayWhenReady())
                .putString("stationTitle", title)
                .putString("stationUrl", url)
                .putInt("stationIndex", Math.max(0, player.getCurrentMediaItemIndex()))
                .apply();
    }

    private void startSleepTimer(int minutes) {
        if (player == null || player.getMediaItemCount() == 0 || minutes < 1 || minutes > 720) return;
        long endAt = System.currentTimeMillis() + minutes * 60_000L;
        getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).edit()
                .putLong("timerStartAt", System.currentTimeMillis())
                .putLong("timerEndAt", endAt)
                .apply();
        scheduleSleepTimer(endAt);
        sendEvent("timer_started", null);
    }

    private void restoreSleepTimer() {
        long endAt = getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).getLong("timerEndAt", 0L);
        if (endAt > 0L) scheduleSleepTimer(endAt);
    }

    private void scheduleSleepTimer(long endAt) {
        timerHandler.removeCallbacks(sleepTimerRunnable);
        long remaining = endAt - System.currentTimeMillis();
        if (remaining <= 0L) timerHandler.post(sleepTimerRunnable);
        else timerHandler.postDelayed(sleepTimerRunnable, remaining);
    }

    private void cancelSleepTimer() {
        timerHandler.removeCallbacks(sleepTimerRunnable);
        getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).edit()
                .remove("timerStartAt")
                .remove("timerEndAt")
                .apply();
    }

    private void finishSleepTimer() {
        long endAt = getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).getLong("timerEndAt", 0L);
        if (endAt <= 0L) return;
        if (System.currentTimeMillis() < endAt) {
            scheduleSleepTimer(endAt);
            return;
        }
        cancelSleepTimer();
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        getSharedPreferences(RADIO_PREFS, MODE_PRIVATE).edit().putBoolean("isPlaying", false).apply();
        sendEvent("timer_expired", null);
        sendEvent("stopped", null);
        stopSelf();
    }

    private List<MediaItem> buildStationQueue(String raw) {
        premiumStationUrls.clear();
        if (raw == null || raw.length() > 65536) return null;
        try {
            JSONArray stations = new JSONArray(raw);
            if (stations.length() == 0 || stations.length() > 100) return null;
            List<MediaItem> items = new ArrayList<>();
            for (int i = 0; i < stations.length(); i++) {
                JSONObject station = stations.optJSONObject(i);
                if (station == null) return null;
                String url = station.optString("url", "");
                Uri uri = Uri.parse(url);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                        || uri.getUserInfo() != null) return null;
                String name = station.optString("name", "JON Stream Radio");
                if ("premium".equalsIgnoreCase(station.optString("accessTier", "free"))) {
                    premiumStationUrls.add(url);
                }
                String logo = station.optString("logo", "");
                Uri artwork = null;
                if (!logo.isEmpty()) {
                    Uri candidate = Uri.parse(logo);
                    if ("https".equalsIgnoreCase(candidate.getScheme()) && candidate.getHost() != null) {
                        artwork = candidate;
                    }
                }
                items.add(buildMediaItem(uri, name, inferMimeType(url, station.optBoolean("premiumHls")), artwork == null ? null : artwork.toString()));
            }
            return items;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean isCurrentStationPremium() {
        if (player == null || player.getCurrentMediaItem() == null
                || player.getCurrentMediaItem().localConfiguration == null) return false;
        return premiumStationUrls.contains(player.getCurrentMediaItem().localConfiguration.uri.toString());
    }

    private String inferMimeType(String rawUrl, boolean premiumHls) {
        String clean = rawUrl == null ? "" : rawUrl.toLowerCase().split("\\?")[0];
        if (premiumHls || clean.endsWith(".m3u8") || clean.endsWith(".m3u")) return "application/x-mpegURL";
        if (clean.endsWith(".mp3")) return "audio/mpeg";
        if (clean.endsWith(".aac")) return "audio/aac";
        if (clean.endsWith(".m4a") || clean.endsWith(".mp4")) return "audio/mp4";
        if (clean.endsWith(".ogg") || clean.endsWith(".opus")) return "audio/ogg";
        return "";
    }

    private MediaItem buildMediaItem(Uri uri, String title, String mimeType, String artwork) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title == null || title.trim().isEmpty() ? "JON Stream Radio" : title.trim())
                .setArtist("JON MEDIA SERVICE")
                .setAlbumTitle("JON Stream • Live Radio");
        if (artwork != null && !artwork.trim().isEmpty()) {
            metadata.setArtworkUri(Uri.parse(artwork));
        }
        MediaItem.Builder item = new MediaItem.Builder()
                .setUri(uri)
                .setMediaMetadata(metadata.build());
        if (mimeType != null && !mimeType.trim().isEmpty()) item.setMimeType(mimeType.trim());
        return item.build();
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
        RadioCrashDiagnostics.record(this, "RadioPlaybackService onDestroy", null);
        timerHandler.removeCallbacks(sleepTimerRunnable);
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
