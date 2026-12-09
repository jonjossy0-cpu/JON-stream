package com.jonstream.app;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.webkit.WebSettings;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.Tracks;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Format;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Mobile-only inline Media3 surface. The WebView remains above it for JON UI controls. */
final class NativeInlinePlayer {
    private final Context context;
    private final FrameLayout container;
    private final AspectRatioFrameLayout videoFrame;
    private final TextureView textureView;
    private ExoPlayer player;
    private DefaultBandwidthMeter bandwidthMeter;
    private JSONArray sources = new JSONArray();
    private int sourceIndex = -1;
    private boolean userPaused;
    private float volume = 1f;
    private float lastAudibleVolume = 1f;
    private float speed = 1f;
    private float videoAspectRatio = 16f / 9f;
    private boolean muted;
    private String latencyMode = "balanced";
    private int preferredQualityHeight = -1;
    private long playbackStartedAtMs;
    private long firstFrameAtMs;
    private long bufferingStartedAtMs;
    private long totalBufferingMs;
    private int bufferEventCount;
    private long droppedVideoFrames;
    private static final int MAX_SAME_SOURCE_RETRIES = 2;
    private final Handler retryHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingRetry;
    private int sourceRetryCount;
    private int retryCount;
    private boolean waitingForNetwork;
    // Allow a new channel's probe to start immediately even if an older CDN probe is slow.
    private final ExecutorService mimeProbeExecutor = Executors.newFixedThreadPool(3);
    private Future<?> pendingMimeProbe;
    private int playbackRequestId;

    NativeInlinePlayer(Context context) {
        this.context = context;
        container = new FrameLayout(context);
        container.setBackgroundColor(Color.BLACK);
        container.setVisibility(View.GONE);
        videoFrame = new AspectRatioFrameLayout(context);
        videoFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        textureView = new TextureView(context);
        textureView.setKeepScreenOn(true);
        videoFrame.addView(textureView, new FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER));
        /* AspectRatioFrameLayout shrinks itself to the video's aspect ratio in FIT mode.
           Center that measured frame in the fullscreen container instead of anchoring it at top-left. */
        container.addView(videoFrame, new FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER));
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
                if (!(mime.isEmpty()
                        || "application/x-mpegURL".equalsIgnoreCase(mime)
                        || "application/vnd.apple.mpegurl".equalsIgnoreCase(mime)
                        || "application/dash+xml".equalsIgnoreCase(mime)
                        || "video/mp4".equalsIgnoreCase(mime)
                        || "video/webm".equalsIgnoreCase(mime)
                        || "video/mp2t".equalsIgnoreCase(mime))) return false;
                JSONObject safe = new JSONObject();
                safe.put("url", url);
                safe.put("mimeType", mime);
                safe.put("mimeProbeDone", item.optBoolean("mimeProbeDone", false));
                safe.put("mimeTypeGuessed", item.optBoolean("mimeTypeGuessed", false));
                safe.put("mimeTypeFallbackAttempted", item.optBoolean("mimeTypeFallbackAttempted", false));
                checked.put(safe);
            }
            playbackRequestId++;
            if (pendingMimeProbe != null) { pendingMimeProbe.cancel(true); pendingMimeProbe = null; }
            retryHandler.removeCallbacksAndMessages(null);
            pendingRetry = null;
            sourceRetryCount = 0;
            retryCount = 0;
            waitingForNetwork = false;
            sources = checked;
            preferredQualityHeight = data.optInt("qualityHeight", -1);
            String requestedMode = data.optString("latencyMode", "balanced");
            latencyMode = ("low".equals(requestedMode) || "data".equals(requestedMode)) ? requestedMode : "balanced";
            playbackStartedAtMs = SystemClock.elapsedRealtime();
            firstFrameAtMs = 0L;
            bufferingStartedAtMs = 0L;
            totalBufferingMs = 0L;
            bufferEventCount = 0;
            droppedVideoFrames = 0L;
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
        if (index != sourceIndex) sourceRetryCount = 0;
        sourceIndex = index;
        JSONObject item = sources.optJSONObject(index);
        Uri uri = Uri.parse(item == null ? "" : item.optString("url", ""));
        String mime = item == null ? "" : item.optString("mimeType", "");
        if (item != null && mime.isEmpty() && !item.optBoolean("mimeProbeDone", false)) {
            final int requestId = playbackRequestId;
            releasePlayer();
            pendingMimeProbe = mimeProbeExecutor.submit(() -> {
                String detectedMime = probeMimeType(uri.toString());
                retryHandler.post(() -> {
                    if (requestId != playbackRequestId || sourceIndex != index) return;
                    pendingMimeProbe = null;
                    JSONObject resolved = sources.optJSONObject(index);
                    if (resolved == null) return;
                    try {
                        // If an extensionless endpoint does not expose a useful
                        // Content-Type/body to the probe, try it as HLS first.
                        // Some IPTV origins only reveal the playlist to Media3's
                        // normal request path, despite returning an opaque probe response.
                        boolean guessedHls = detectedMime.isEmpty();
                        resolved.put("mimeType", guessedHls ? "application/x-mpegURL" : detectedMime);
                        resolved.put("mimeProbeDone", true);
                        resolved.put("mimeTypeGuessed", guessedHls);
                        resolved.put("mimeTypeFallbackAttempted", false);
                    } catch (Exception ignored) {}
                    playSource(index);
                });
            });
            return;
        }
        releasePlayer();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(WebSettings.getDefaultUserAgent(context))
                .setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
                .setAllowCrossProtocolRedirects(false);
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(context, http);
        DefaultLoadControl loadControl;
        DefaultLoadControl.Builder loadBuilder = new DefaultLoadControl.Builder();
        if ("low".equals(latencyMode)) loadBuilder.setBufferDurationsMs(1000, 5000, 500, 1000);
        else if ("data".equals(latencyMode)) loadBuilder.setBufferDurationsMs(20000, 60000, 3000, 5000);
        else loadBuilder.setBufferDurationsMs(15000, 50000, 2500, 5000);
        loadControl = loadBuilder.build();
        bandwidthMeter = new DefaultBandwidthMeter.Builder(context).build();
        player = new ExoPlayer.Builder(context)
                .setBandwidthMeter(bandwidthMeter)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(data)).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setVolume(muted ? 0f : volume);
        player.setPlaybackSpeed(speed);
        final ExoPlayer attempt = player;
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int playbackState) {
                if (player != attempt) return;
                long now = SystemClock.elapsedRealtime();
                if (playbackState == Player.STATE_BUFFERING) {
                    if (bufferingStartedAtMs == 0L) { bufferingStartedAtMs = now; bufferEventCount++; }
                } else if (bufferingStartedAtMs != 0L) {
                    totalBufferingMs += Math.max(0L, now - bufferingStartedAtMs);
                    bufferingStartedAtMs = 0L;
                }
                if (playbackState == Player.STATE_READY) sourceRetryCount = 0;
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (player != attempt) return;
                final int failedSourceIndex = sourceIndex;
                if (context instanceof MainActivity && !((MainActivity) context).isOnline()) {
                    waitingForNetwork = true;
                    return;
                }
                // The probe could not classify this URL, so HLS was attempted
                // optimistically. If Media3 rejects it, make one clean fallback
                // to automatic source inference before consuming normal retries
                // or moving to a backup URL.
                JSONObject failedItem = sources.optJSONObject(failedSourceIndex);
                if (failedItem != null
                        && failedItem.optBoolean("mimeTypeGuessed", false)
                        && !failedItem.optBoolean("mimeTypeFallbackAttempted", false)) {
                    try {
                        failedItem.put("mimeType", "");
                        failedItem.put("mimeTypeGuessed", false);
                        failedItem.put("mimeTypeFallbackAttempted", true);
                        sourceRetryCount = 0;
                        playSource(failedSourceIndex);
                        return;
                    } catch (Exception ignored) {}
                }
                if (sourceRetryCount < MAX_SAME_SOURCE_RETRIES) {
                    sourceRetryCount++;
                    retryCount++;
                    final int retryNumber = sourceRetryCount;
                    pendingRetry = () -> {
                        pendingRetry = null;
                        if (player == attempt && sourceIndex == failedSourceIndex) {
                            playSource(failedSourceIndex);
                        }
                    };
                    retryHandler.postDelayed(pendingRetry, 1000L * (1L << (retryNumber - 1)));
                } else {
                    sourceRetryCount = 0;
                    playSource(failedSourceIndex + 1);
                }
            }
            @Override public void onVideoSizeChanged(VideoSize videoSize) {
                if (videoSize.height > 0 && videoSize.width > 0) {
                    videoAspectRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height;
                    videoFrame.setAspectRatio(videoAspectRatio);
                }
            }
            @Override public void onEvents(Player eventPlayer, Player.Events events) {
                if (player != attempt) return;
                if (events.contains(Player.EVENT_TRACKS_CHANGED)) {
                    // Media3 often exposes adaptive video renditions only after prepare().
                    // Re-apply the user's requested height once the actual track groups exist;
                    // the initial request can arrive before those tracks are available.
                    if (preferredQualityHeight > 0) {
                        applyVideoQualityHeight(preferredQualityHeight);
                    } else if ("data".equals(latencyMode)) {
                        applyVideoQualityHeight(480);
                    }
                    if (context instanceof MainActivity) {
                        ((MainActivity) context).onNativeTracksChanged();
                    }
                }
                if (events.containsAny(
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED)
                        && context instanceof MainActivity) {
                    ((MainActivity) context).onNativePlayingChanged(eventPlayer.isPlaying());
                }
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                        && eventPlayer.getPlaybackState() == Player.STATE_READY
                        && context instanceof MainActivity) {
                    ((MainActivity) context).onNativePlaybackReady();
                }
            }
        });
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override public void onRenderedFirstFrame(AnalyticsListener.EventTime eventTime, Object output, long renderTimeMs) {
                if (firstFrameAtMs == 0L) firstFrameAtMs = SystemClock.elapsedRealtime();
            }
            @Override public void onDroppedVideoFrames(AnalyticsListener.EventTime eventTime, int count, long elapsedMs) {
                if (count > 0) droppedVideoFrames += count;
            }
        });
        player.setVideoTextureView(textureView);
        MediaItem.Builder media = new MediaItem.Builder().setUri(uri);
        if (!mime.isEmpty()) media.setMimeType(mime);
        player.setMediaItem(media.build());
        player.prepare();
        if (preferredQualityHeight > 0) setVideoQualityHeight(preferredQualityHeight);
        else if ("data".equals(latencyMode)) setVideoQualityHeight(480);
        if (!userPaused) player.play();
    }

    private String probeMimeType(String rawUrl) {
        // Try a small byte-range request first, then retry as a normal GET.
        // A number of IPTV/CDN endpoints reject Range requests even though the
        // same URL serves a valid playlist to a regular media client.
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(rawUrl).openConnection();
                connection.setRequestMethod("GET");
                connection.setInstanceFollowRedirects(true);
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(context));
                connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl, application/x-mpegURL, application/dash+xml, video/*, */*");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("Cache-Control", "no-cache");
                if (attempt == 0) connection.setRequestProperty("Range", "bytes=0-16383");

                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) continue;
                if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) return "";

                String contentType = connection.getContentType();
                String type = contentType == null ? "" : contentType.split(";", 2)[0].trim().toLowerCase(java.util.Locale.US);
                if (type.equals("application/vnd.apple.mpegurl") || type.equals("application/x-mpegurl")
                        || type.equals("audio/mpegurl") || type.equals("audio/x-mpegurl")) {
                    return "application/x-mpegURL";
                }
                if (type.equals("application/dash+xml")) return "application/dash+xml";

                // Inspect the body before generic video MIME types: some providers
                // incorrectly label extensionless HLS playlists as video/mp2t.
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[2048];
                    int total = 0;
                    int count;
                    while (total < 16384 && (count = input.read(buffer, 0, Math.min(buffer.length, 16384 - total))) != -1) {
                        bytes.write(buffer, 0, count);
                        total += count;
                    }
                }
                String body = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
                String trimmed = body.replace("\uFEFF", "").trim();
                if (trimmed.startsWith("#EXTM3U")) return "application/x-mpegURL";
                if ((trimmed.startsWith("<?xml") || trimmed.startsWith("<MPD")) && trimmed.contains("<MPD")) {
                    return "application/dash+xml";
                }

                if (type.startsWith("video/mp4")) return "video/mp4";
                if (type.equals("video/webm")) return "video/webm";
                if (type.equals("video/mp2t")) return "video/mp2t";
                // An unrecognised successful response is not enough to classify
                // the stream; let the second request try without a Range header.
            } catch (Exception ignored) {
                // Retry without Range; some origins only support ordinary GET.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return "";
    }

    void onNetworkAvailable() {
        if (!waitingForNetwork || sourceIndex < 0 || sources == null || sourceIndex >= sources.length()) return;
        waitingForNetwork = false;
        sourceRetryCount = 0;
        retryCount++;
        playSource(sourceIndex);
    }

    boolean isPlaying() { return player != null && player.isPlaying(); }

    float getVideoAspectRatio() {
        return videoAspectRatio > 0f && Float.isFinite(videoAspectRatio) ? videoAspectRatio : (16f / 9f);
    }
    void play() { userPaused = false; if (player != null) player.play(); }
    void pause() { userPaused = true; if (player != null) player.pause(); }
    void togglePlay() { if (player == null) return; if (player.isPlaying()) pause(); else play(); }
    void stop() { playbackRequestId++; if (pendingMimeProbe != null) { pendingMimeProbe.cancel(true); pendingMimeProbe = null; } userPaused = true; releasePlayer(); container.setVisibility(View.GONE); }
    void mute(boolean value) {
        muted = value;
        if (!muted && volume <= 0f) volume = lastAudibleVolume;
        applyVolume();
    }
    boolean isMuted() { return muted; }
    void setVolume(float value) {
        volume = Math.max(0f, Math.min(1f, value));
        if (volume > 0f) lastAudibleVolume = volume;
        muted = volume == 0f;
        applyVolume();
    }
    private void applyVolume() { if (player != null) player.setVolume(muted ? 0f : volume); }
    void setSpeed(float value) { speed = Math.max(0.25f, Math.min(4f, value)); if (player != null) player.setPlaybackSpeed(speed); }
    void setLatencyMode(String mode) {
        latencyMode = ("low".equals(mode) || "data".equals(mode)) ? mode : "balanced";
        /* Apply the data-mode resolution cap immediately. LoadControl buffer durations
           are selected when ExoPlayer is constructed and apply to the next player instance. */
        if (player != null && preferredQualityHeight <= 0) {
            applyVideoQualityHeight("data".equals(latencyMode) ? 480 : -1);
        }
    }
    void seekBy(long seconds) { if (player != null && player.isCurrentMediaItemSeekable()) player.seekTo(Math.max(0L, player.getCurrentPosition() + seconds * 1000L)); }
    void setFit(String fit) {
        if ("cover".equals(fit)) videoFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        else if ("fill".equals(fit)) videoFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
        else videoFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
    }

    String getTrackOptions(int trackType) {
        JSONArray options = new JSONArray();
        if (player == null) return options.toString();
        int optionIndex = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != trackType) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                String label = format.label;
                if (label == null || label.trim().isEmpty()) label = format.language;
                if (label == null || label.trim().isEmpty()) {
                    if (trackType == C.TRACK_TYPE_VIDEO && format.height > 0) label = format.height + "p";
                    else label = "Track " + (optionIndex + 1);
                }
                JSONObject item = new JSONObject();
                try { item.put("index", optionIndex); item.put("label", label); item.put("height", format.height); }
                catch (Exception ignored) {}
                options.put(item);
                optionIndex++;
            }
        }
        return options.toString();
    }

    void selectTrack(int trackType, int optionIndex) {
        if (player == null) return;
        if (optionIndex < 0) {
            TrackSelectionParameters.Builder reset = player.getTrackSelectionParameters().buildUpon()
                    .clearOverridesOfType(trackType);
            if (trackType == C.TRACK_TYPE_TEXT) reset.setTrackTypeDisabled(trackType, true);
            else reset.setTrackTypeDisabled(trackType, false);
            player.setTrackSelectionParameters(reset.build());
            return;
        }
        int current = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != trackType) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                if (current++ == optionIndex) {
                    TrackGroup mediaGroup = group.getMediaTrackGroup();
                    TrackSelectionOverride override = new TrackSelectionOverride(mediaGroup, i);
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                            .clearOverridesOfType(trackType)
                            .setTrackTypeDisabled(trackType, false)
                            .addOverride(override).build());
                    return;
                }
            }
        }
    }


    String getDiagnostics() {
        JSONObject result = new JSONObject();
        double bufferSeconds = 0d;
        double bitrateMbps = 0d;
        int height = 0;
        TreeSet<Integer> profiles = new TreeSet<>();
        int state = Player.STATE_IDLE;
        if (player != null) {
            state = player.getPlaybackState();
            bufferSeconds = Math.max(0L, player.getBufferedPosition() - player.getCurrentPosition()) / 1000d;
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
                for (int i = 0; i < group.length; i++) {
                    if (!group.isTrackSupported(i)) continue;
                    Format format = group.getTrackFormat(i);
                    if (format.height > 0) profiles.add(format.height);
                    if (group.isTrackSelected(i)) {
                        height = format.height;
                        if (format.bitrate > 0) bitrateMbps = format.bitrate / 1000000d;
                    }
                }
            }
        }
        StringBuilder profileText = new StringBuilder();
        for (Integer profile : profiles) {
            if (profileText.length() > 0) profileText.append(", ");
            profileText.append(profile).append("p");
        }
        try {
            result.put("bufferSeconds", bufferSeconds);
            result.put("bitrateMbps", bitrateMbps);
            long estimatedBitsPerSecond = bandwidthMeter == null ? 0L : bandwidthMeter.getBitrateEstimate();
            result.put("networkMbps", estimatedBitsPerSecond > 0 ? estimatedBitsPerSecond / 1000000d : 0d);
            result.put("height", height);
            result.put("profiles", profileText.length() == 0 ? "—" : profileText.toString());
            result.put("sourceIndex", Math.max(0, sourceIndex));
            result.put("sourceCount", sources == null ? 0 : sources.length());
            result.put("playbackState", state);
            result.put("isPlaying", player != null && player.isPlaying());
            long now = SystemClock.elapsedRealtime();
            long activeBufferMs = bufferingStartedAtMs == 0L ? 0L : Math.max(0L, now - bufferingStartedAtMs);
            result.put("latency", "—");
            result.put("latencyMode", latencyMode);
            result.put("startupSeconds", firstFrameAtMs > 0L && playbackStartedAtMs > 0L ? (firstFrameAtMs - playbackStartedAtMs) / 1000d : -1d);
            result.put("bufferEvents", bufferEventCount);
            result.put("bufferTimeSeconds", (totalBufferingMs + activeBufferMs) / 1000d);
            result.put("droppedFrames", droppedVideoFrames);
            result.put("retryCount", retryCount);
            result.put("sourceRetryCount", sourceRetryCount);
            result.put("waitingForNetwork", waitingForNetwork);
            result.put("networkAvailable", !(context instanceof MainActivity) || ((MainActivity) context).isOnline());
            result.put("stateLabel", waitingForNetwork ? "Waiting for internet" : sourceRetryCount > 0 ? "Retrying source (" + sourceRetryCount + "/" + MAX_SAME_SOURCE_RETRIES + ")" : state == Player.STATE_BUFFERING ? "Buffering" : state == Player.STATE_READY ? (player != null && player.isPlaying() ? "Playing" : "Ready / paused") : state == Player.STATE_IDLE ? "Idle" : "Ended");
        } catch (Exception ignored) {}
        return result.toString();
    }

    String getVideoQualities() {
        TreeSet<Integer> heights = new TreeSet<>();
        if (player != null) {
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
                for (int i = 0; i < group.length; i++) {
                    if (group.isTrackSupported(i) && group.getTrackFormat(i).height > 0) heights.add(group.getTrackFormat(i).height);
                }
            }
        }
        JSONArray result = new JSONArray();
        for (Integer height : heights) {
            JSONObject item = new JSONObject();
            try { item.put("height", height); item.put("label", height + "p"); }
            catch (Exception ignored) {}
            result.put(item);
        }
        return result.toString();
    }

    void setVideoQualityHeight(int height) {
        preferredQualityHeight = height;
        applyVideoQualityHeight(height);
    }

    private void applyVideoQualityHeight(int height) {
        if (player == null) return;
        TrackSelectionParameters.Builder parameters = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE);

        if (height > 0) {
            TrackGroup bestGroup = null;
            int bestTrackIndex = -1;
            int bestBitrate = -1;
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
                for (int i = 0; i < group.length; i++) {
                    if (!group.isTrackSupported(i)) continue;
                    Format format = group.getTrackFormat(i);
                    if (format.height != height) continue;
                    int bitrate = Math.max(0, format.bitrate);
                    if (bestGroup == null || bitrate > bestBitrate) {
                        bestGroup = group.getMediaTrackGroup();
                        bestTrackIndex = i;
                        bestBitrate = bitrate;
                    }
                }
            }
            if (bestGroup != null && bestTrackIndex >= 0) {
                parameters.addOverride(new TrackSelectionOverride(bestGroup, bestTrackIndex));
            } else {
                // Keep a safe ceiling if the requested rendition is not currently exposed.
                parameters.setMaxVideoSize(Integer.MAX_VALUE, height);
            }
        }
        player.setTrackSelectionParameters(parameters.build());
    }

    void release() { playbackRequestId++; if (pendingMimeProbe != null) { pendingMimeProbe.cancel(true); pendingMimeProbe = null; } mimeProbeExecutor.shutdownNow(); releasePlayer(); }
    private void releasePlayer() {
        waitingForNetwork = false;
        if (pendingRetry != null) {
            retryHandler.removeCallbacks(pendingRetry);
            pendingRetry = null;
        }
        if (player != null) {
            try { player.clearVideoTextureView(textureView); } catch (Exception ignored) {}
            player.release();
            player = null;
        }
        bandwidthMeter = null;
    }
}
