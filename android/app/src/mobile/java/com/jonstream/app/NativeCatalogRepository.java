package com.jonstream.app;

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
    private static final String ENDPOINT = "https://jon-stream.vercel.app/api/public/app-data";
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
            connection = (HttpURLConnection) new URL(ENDPOINT).openConnection();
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
