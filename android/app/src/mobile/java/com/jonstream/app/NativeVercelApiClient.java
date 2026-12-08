package com.jonstream.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Preview-only transport for the existing JON Stream protected Vercel API.
 *
 * This class deliberately contains no Firebase/Firestore client and has no
 * default API origin. A caller must explicitly configure an approved Vercel
 * Preview origin and supply a Firebase Authentication ID token. It never
 * falls back to Production and it never calls an endpoint during construction.
 *
 * Important: GET /api/subscription/status can initialize the user's 3-day
 * trial on the server. Call it only from the signed-in account/entitlement
 * lifecycle, never from UI rendering, catalog loading, or list binding.
 * Session heartbeat/claim/release are also explicit operations; this class
 * does not schedule timers or make background requests.
 */
public final class NativeVercelApiClient implements AutoCloseable {
    private static final String SESSION_PREFS = "jon_device_session_store";
    private static final String SESSION_KEY = "jonStreamActiveDeviceSessionV1";
    private static final Pattern PREVIEW_HOST = Pattern.compile(
            "^jon-stream-[a-z0-9-]+-jonjossy0-5772\\.vercel\\.app$");

    public interface Callback {
        void onSuccess(JSONObject data);
        void onError(String message, int httpStatus);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile String apiOrigin = "";
    private volatile boolean closed;

    /**
     * Configure the exact approved Preview origin (scheme + host only).
     * Production, mainv aliases, arbitrary Vercel projects and URL paths are
     * rejected. No request is made by this method.
     */
    public synchronized void configurePreviewOrigin(String rawOrigin) {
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
            throw new IllegalArgumentException("A valid HTTPS JON Stream Preview origin is required.");
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (!PREVIEW_HOST.matcher(normalized).matches()
                || "jon-stream.vercel.app".equals(normalized)
                || normalized.contains("git-mainv")) {
            throw new IllegalArgumentException("Only an approved JON Stream Vercel Preview origin is allowed.");
        }
        apiOrigin = "https://" + normalized;
    }

    public boolean isConfigured() {
        return !apiOrigin.isEmpty() && !closed;
    }

    /**
     * Calls the existing GET /api/subscription/status endpoint with the
     * current Firebase ID token. This endpoint may start the 3-day trial.
     */
    public void getSubscriptionStatus(String firebaseIdToken, Callback callback) {
        execute("GET", "/api/subscription/status", firebaseIdToken, null, callback);
    }

    /**
     * Calls the existing POST /api/session/active contract.
     * action must be claim, check, or release. A replacement claim must only
     * set confirm=true after the user explicitly approves replacing the other
     * active device, matching the web client's confirmation flow.
     */
    public void requestSessionAction(String action, String sessionId,
                                     boolean confirmReplacement,
                                     String firebaseIdToken, Callback callback) {
        String normalized = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        if (!("claim".equals(normalized) || "check".equals(normalized) || "release".equals(normalized))) {
            deliverError(callback, "A valid device session action is required.", 0);
            return;
        }
        if (sessionId == null || !sessionId.matches("(?i)^[a-f0-9]{64}$")) {
            deliverError(callback, "A valid device session ID is required.", 0);
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("action", normalized);
            body.put("sessionId", sessionId);
            body.put("confirm", confirmReplacement);
            execute("POST", "/api/session/active", firebaseIdToken, body, callback);
        } catch (Exception error) {
            deliverError(callback, "Could not prepare the device session request.", 0);
        }
    }

    /**
     * Imports the existing WebView localStorage session ID before a launcher
     * cutover. Android SharedPreferences and WebView localStorage are separate
     * stores; importing preserves this installation's current session identity
     * instead of accidentally presenting the same phone as a second device.
     * This is local-only and does not contact Firebase or Vercel.
     */
    public static synchronized boolean importExistingDeviceSessionId(Context context, String existingId) {
        if (context == null || existingId == null
                || !existingId.matches("(?i)^[a-f0-9]{64}$")) return false;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(SESSION_KEY, existingId.toLowerCase(Locale.ROOT)).apply();
        return true;
    }

    /**
     * Returns the existing 256-bit lowercase-hex session ID format. Android
     * stores it in SharedPreferences; import the old WebView localStorage value
     * first during migration to preserve the same physical-device session.
     * If no value exists, it is generated locally without network access.
     */
    public static synchronized String getOrCreateDeviceSessionId(Context context) {
        if (context == null) throw new IllegalArgumentException("Context is required.");
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE);
        String existing = prefs.getString(SESSION_KEY, "");
        if (existing != null && existing.matches("(?i)^[a-f0-9]{64}$")) {
            return existing.toLowerCase(Locale.ROOT);
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder value = new StringBuilder(64);
        for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        String created = value.toString();
        prefs.edit().putString(SESSION_KEY, created).apply();
        return created;
    }

    private void execute(String method, String path, String token,
                         JSONObject body, Callback callback) {
        if (callback == null) return;
        final String origin = apiOrigin;
        if (closed) {
            deliverError(callback, "The Preview API client is closed.", 0);
            return;
        }
        if (origin.isEmpty()) {
            deliverError(callback, "A Preview API origin has not been configured.", 0);
            return;
        }
        if (token == null || token.trim().isEmpty()) {
            deliverError(callback, "A Firebase sign-in token is required.", 401);
            return;
        }
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(origin + path).openConnection();
                connection.setRequestMethod(method);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);
                connection.setUseCaches(false);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Authorization", "Bearer " + token.trim());
                connection.setRequestProperty("Accept", "application/json");
                if (body != null) {
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(bytes);
                    }
                }
                int status = connection.getResponseCode();
                InputStream stream = status >= 200 && status < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                String responseText = readResponse(stream);
                if (status < 200 || status >= 300) {
                    String message = "JON Stream API request failed (" + status + ").";
                    try {
                        JSONObject error = new JSONObject(responseText);
                        String serverMessage = error.optString("error", "").trim();
                        if (!serverMessage.isEmpty()) message = serverMessage;
                    } catch (Exception ignored) { }
                    deliverError(callback, message, status);
                    return;
                }
                JSONObject response = new JSONObject(responseText);
                deliverSuccess(callback, response);
            } catch (Exception error) {
                deliverError(callback, "Could not reach the configured JON Stream Preview API.", 0);
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private static String readResponse(InputStream stream) throws Exception {
        if (stream == null) return "{}";
        try (InputStream input = stream;
             BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            StringBuilder output = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line);
                if (output.length() > 1024 * 1024) {
                    throw new IllegalStateException("API response exceeded the 1 MB safety limit.");
                }
            }
            return output.toString();
        }
    }

    private void deliverSuccess(Callback callback, JSONObject data) {
        main.post(() -> {
            if (!closed) callback.onSuccess(data);
        });
    }

    private void deliverError(Callback callback, String message, int status) {
        if (callback == null) return;
        main.post(() -> {
            if (!closed) callback.onError(message, status);
        });
    }

    @Override public synchronized void close() {
        closed = true;
        apiOrigin = "";
        executor.shutdownNow();
    }
}
