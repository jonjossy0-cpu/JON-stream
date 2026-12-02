package com.jonstream.app;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Quota-conscious reader for the existing public JON Stream app-data API.
 *
 * This class performs no request until load() is explicitly called. Successful
 * responses are cached in memory for 60 seconds and concurrent callers share
 * one in-flight request. It never writes Firebase data.
 */
public final class NativeCatalogRepository {
    // Deliberately unset by default: Preview must never read Production Firestore.
    private String apiOrigin = "";
    private static final long CACHE_TTL_MS = 60_000L;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    public interface Callback {
        void onSuccess(JSONObject data, boolean fromCache);
        void onError(String message);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Callback> waiting = new ArrayList<>();

    private JSONObject cachedData;
    private long cachedAt;
    private boolean requestInFlight;
    private boolean closed;

    /**
     * Configure an explicitly approved Vercel Preview origin. There is no
     * Production fallback and no request is possible until this is configured.
     * Pass an origin only (scheme + host), not an API path.
     */
    public synchronized void configureApiOrigin(String rawOrigin) {
        String value = rawOrigin == null ? "" : rawOrigin.trim();
        if (value.isEmpty()) {
            apiOrigin = "";
            return;
        }
        Uri parsed = Uri.parse(value);
        String scheme = parsed.getScheme();
        String host = parsed.getHost();
        if (!"https".equalsIgnoreCase(scheme) || host == null
                || parsed.getUserInfo() != null
                || (parsed.getPort() != -1 && parsed.getPort() != 443)
                || (parsed.getPath() != null && !parsed.getPath().isEmpty() && !"/".equals(parsed.getPath()))
                || parsed.getQuery() != null || parsed.getFragment() != null) {
            throw new IllegalArgumentException("A valid HTTPS Vercel Preview origin is required.");
        }
        String normalizedHost = host.toLowerCase(java.util.Locale.ROOT);
        if (!normalizedHost.endsWith(".vercel.app")
                || "jon-stream.vercel.app".equals(normalizedHost)
                || normalizedHost.contains("git-mainv")) {
            throw new IllegalArgumentException("Production and non-Vercel API origins are blocked in this Preview build.");
        }
        apiOrigin = "https://" + normalizedHost;
    }

    /**
     * Loads the public catalog only when called by an explicit app lifecycle
     * or user action. Set forceRefresh only for a deliberate refresh.
     */
    public void load(boolean forceRefresh, Callback callback) {
        if (callback == null) return;
        JSONObject snapshot = null;
        boolean cached = false;
        synchronized (this) {
            if (closed) {
                deliverError(callback, "Catalog repository is closed.");
                return;
            }
            if (!forceRefresh && cachedData != null
                    && System.currentTimeMillis() - cachedAt < CACHE_TTL_MS) {
                snapshot = copy(cachedData);
                cached = true;
            } else {
                waiting.add(callback);
                if (requestInFlight) return;
                requestInFlight = true;
                executor.execute(this::fetch);
            }
        }
        if (snapshot != null) deliverSuccess(callback, snapshot, cached);
    }

    /**
     * Combines the exact bundled channel lists with the existing public API
     * projection. Remote TV metadata takes precedence by stable ID; Radio
     * retains the existing URL-based de-duplication behavior.
     */
    public void loadMerged(Context context, boolean forceRefresh, Callback callback) {
        if (context == null || callback == null) return;
        Context appContext = context.getApplicationContext();
        load(forceRefresh, new Callback() {
            @Override public void onSuccess(JSONObject remote, boolean fromCache) {
                try {
                    JSONObject bundled = loadBundledCatalog(appContext);
                    callback.onSuccess(mergeCatalogs(bundled, remote), fromCache);
                } catch (Exception error) {
                    String message = error.getMessage();
                    callback.onError(message == null ? "Could not prepare the native channel catalog." : message);
                }
            }

            @Override public void onError(String message) {
                // Preserve the bundled channel experience when the public API is offline.
                try {
                    JSONObject bundled = loadBundledCatalog(appContext);
                    bundled.put("_nativeRemoteCatalogUnavailable", true);
                    callback.onSuccess(bundled, false);
                } catch (Exception localError) {
                    callback.onError(message);
                }
            }
        });
    }

    /** Reads only packaged APK assets; this method performs no network request. */
    public static JSONObject loadBundledCatalog(Context context) throws Exception {
        JSONObject bundled = new JSONObject();
        bundled.put("tv", readAssetArray(context, "native-tv-channels.json"));
        bundled.put("radio", readAssetArray(context, "native-radio-stations.json"));
        return bundled;
    }

    /** Pure in-memory merge; it never contacts Firebase or changes remote data. */
    public static JSONObject mergeCatalogs(JSONObject bundled, JSONObject remote) throws Exception {
        JSONObject output = copy(remote == null ? new JSONObject() : remote);

        LinkedHashMap<String, JSONObject> tv = new LinkedHashMap<>();
        JSONArray remoteTv = remote == null ? null : remote.optJSONArray("tv");
        JSONArray bundledTv = bundled == null ? null : bundled.optJSONArray("tv");

        // Match the existing web behavior: fresh remote rows win on stable ID.
        addRemoteTv(tv, remoteTv);
        addBundledTv(tv, bundledTv);
        JSONArray mergedTv = new JSONArray();
        for (JSONObject channel : tv.values()) mergedTv.put(channel);
        output.put("tv", mergedTv);

        // Match the existing web behavior: bundled Radio rows win duplicate URLs.
        LinkedHashMap<String, JSONObject> radio = new LinkedHashMap<>();
        addBundledRadio(radio, bundled == null ? null : bundled.optJSONArray("radio"));
        addRemoteRadio(radio, remote == null ? null : remote.optJSONArray("radio"));
        JSONArray mergedRadio = new JSONArray();
        for (JSONObject station : radio.values()) mergedRadio.put(station);
        output.put("radio", mergedRadio);
        return output;
    }

    private static JSONArray readAssetArray(Context context, String name) throws Exception {
        try (InputStream input = context.getAssets().open(name);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new JSONArray(new String(output.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    private static void addRemoteTv(LinkedHashMap<String, JSONObject> target, JSONArray rows) {
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || row.optBoolean("enabled", true) == false) continue;
            String name = row.optString("name", "").trim();
            String url = cleanHttpUrl(row.optString("url", ""));
            if (name.isEmpty() || url.isEmpty()) continue;
            try {
                JSONObject item = new JSONObject();
                item.put("name", name);
                item.put("url", url);
                item.put("logo", row.optString("logo", ""));
                item.put("country", row.optString("country", ""));
                String category = row.optString("category", "").trim();
                String group = row.optString("group", "TV Channel").trim();
                item.put("group", category.isEmpty() ? (group.isEmpty() ? "TV Channel" : group) : category);
                item.put("accessTier", "premium".equalsIgnoreCase(row.optString("accessTier", "free")) ? "premium" : "free");
                item.put("id", row.optString("id", ""));
                item.put("premiumChannelId", row.optString("premiumChannelId", ""));
                item.put("playbackChannelId", row.optString("playbackChannelId", ""));
                item.put("channelId", row.optString("channelId", ""));
                item.put("backupUrl", cleanHttpUrl(row.optString("backupUrl", "")));
                item.put("backupUrls", cleanHttpArray(row.optJSONArray("backupUrls")));
                item.put("backupStreams", cleanHttpArray(row.optJSONArray("backupStreams")));
                String key = tvKey(item);
                if (!key.isEmpty() && !target.containsKey(key)) target.put(key, item);
            } catch (Exception ignored) {
            }
        }
    }

    private static void addBundledTv(LinkedHashMap<String, JSONObject> target, JSONArray rows) {
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String name = row.optString("name", "").trim();
            String url = cleanHttpUrl(row.optString("url", ""));
            if (name.isEmpty() || url.isEmpty()) continue;
            try {
                JSONObject item = new JSONObject(row.toString());
                item.put("name", name);
                item.put("url", url);
                if (!item.has("accessTier")) item.put("accessTier", "free");
                String key = tvKey(item);
                if (!key.isEmpty() && !target.containsKey(key)) target.put(key, item);
            } catch (Exception ignored) {
            }
        }
    }

    private static String tvKey(JSONObject channel) {
        String id = channel.optString("id", "").trim();
        if (!id.isEmpty()) return "firebase:" + id;
        JSONArray fallback = new JSONArray();
        fallback.put(channel.optString("name", ""));
        fallback.put(channel.optString("url", ""));
        return fallback.toString();
    }

    private static void addBundledRadio(LinkedHashMap<String, JSONObject> target, JSONArray rows) {
        addRadioRows(target, rows, false);
    }

    private static void addRemoteRadio(LinkedHashMap<String, JSONObject> target, JSONArray rows) {
        addRadioRows(target, rows, true);
    }

    private static void addRadioRows(LinkedHashMap<String, JSONObject> target, JSONArray rows, boolean remote) {
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || (remote && !row.optBoolean("enabled", true))) continue;
            String name = row.optString("name", "").trim();
            String url = cleanHttpUrl(row.optString("url", ""));
            if (name.isEmpty() || url.isEmpty() || target.containsKey(url)) continue;
            try {
                JSONObject item = new JSONObject();
                item.put("name", name);
                item.put("url", url);
                item.put("logo", row.optString("logo", ""));
                item.put("accessTier", "premium".equalsIgnoreCase(row.optString("accessTier", "free")) ? "premium" : "free");
                target.put(url, item);
            } catch (Exception ignored) {
            }
        }
    }

    private static JSONArray cleanHttpArray(JSONArray input) {
        JSONArray output = new JSONArray();
        if (input == null) return output;
        for (int i = 0; i < input.length(); i++) {
            String value = cleanHttpUrl(input.optString(i, ""));
            if (!value.isEmpty()) output.put(value);
        }
        return output;
    }

    private static String cleanHttpUrl(String value) {
        String url = value == null ? "" : value.trim();
        if (url.isEmpty()) return "";
        try {
            Uri parsed = Uri.parse(url);
            String scheme = parsed.getScheme();
            return parsed.getHost() != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    ? url : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Returns a defensive copy of the last successful response, if available. */
    public synchronized JSONObject getCachedSnapshot() {
        return cachedData == null ? null : copy(cachedData);
    }

    public synchronized void clearMemoryCache() {
        cachedData = null;
        cachedAt = 0L;
    }

    private void fetch() {
        HttpURLConnection connection = null;
        JSONObject result = null;
        String error = null;
        try {
            String configuredOrigin;
            synchronized (this) {
                configuredOrigin = apiOrigin;
            }
            if (configuredOrigin.isEmpty()) {
                throw new IllegalStateException("Vercel Preview API origin is not configured; no network request was sent.");
            }
            connection = (HttpURLConnection) new URL(configuredOrigin + "/api/public/app-data").openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("Public catalog request failed (HTTP " + status + ").");
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_RESPONSE_BYTES) {
                        throw new IllegalStateException("Public catalog response exceeded the size limit.");
                    }
                    output.write(buffer, 0, count);
                }
                String body = new String(output.toByteArray(), StandardCharsets.UTF_8);
                JSONObject payload = new JSONObject(body);
                JSONObject data = payload.optJSONObject("data");
                if (data == null) throw new IllegalStateException("Public catalog response is invalid.");
                result = data;
            }
        } catch (Exception exception) {
            error = exception.getMessage() == null ? "Could not load the public catalog." : exception.getMessage();
        } finally {
            if (connection != null) connection.disconnect();
        }

        final JSONObject success = result == null ? null : copy(result);
        final String failure = error;
        List<Callback> callbacks;
        synchronized (this) {
            requestInFlight = false;
            callbacks = new ArrayList<>(waiting);
            waiting.clear();
            if (success != null && !closed) {
                cachedData = copy(success);
                cachedAt = System.currentTimeMillis();
            }
        }
        for (Callback callback : callbacks) {
            if (success != null) deliverSuccess(callback, copy(success), false);
            else deliverError(callback, failure == null ? "Could not load the public catalog." : failure);
        }
    }

    private void deliverSuccess(Callback callback, JSONObject data, boolean fromCache) {
        main.post(() -> callback.onSuccess(data, fromCache));
    }

    private void deliverError(Callback callback, String message) {
        main.post(() -> callback.onError(message));
    }

    private static JSONObject copy(JSONObject source) {
        if (source == null) return null;
        try {
            return new JSONObject(source.toString());
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    /** Close the repository when its owning application scope is destroyed. */
    public synchronized void close() {
        closed = true;
        waiting.clear();
        executor.shutdownNow();
    }
}
