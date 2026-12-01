package com.jonstream.app;

import android.content.Context;
import android.content.Intent;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Base64;

import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/**
 * Authenticates in-app commands sent to the exported MediaSessionService.
 * The HMAC key is non-exportable and scoped to this installation in Android Keystore.
 */
final class RadioCommandAuthenticator {
    static final String EXTRA_TIMESTAMP = "radio_command_timestamp";
    static final String EXTRA_SIGNATURE = "radio_command_signature";
    private static final String KEY_ALIAS = "jon_stream_radio_command_v1";
    private static final long MAX_AGE_MS = 30_000L;

    private RadioCommandAuthenticator() {}

    static void sign(Context context, Intent intent) throws Exception {
        long timestamp = System.currentTimeMillis();
        intent.putExtra(EXTRA_TIMESTAMP, timestamp);
        intent.putExtra(EXTRA_SIGNATURE, mac(getKey(), canonicalPayload(intent, timestamp)));
    }

    static boolean verify(Context context, Intent intent) {
        try {
            long timestamp = intent.getLongExtra(EXTRA_TIMESTAMP, 0L);
            if (timestamp <= 0L || Math.abs(System.currentTimeMillis() - timestamp) > MAX_AGE_MS) return false;
            String supplied = intent.getStringExtra(EXTRA_SIGNATURE);
            if (supplied == null || supplied.isEmpty()) return false;
            byte[] expected = Base64.getUrlDecoder().decode(mac(getKey(), canonicalPayload(intent, timestamp)));
            byte[] actual = Base64.getUrlDecoder().decode(supplied);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String canonicalPayload(Intent intent, long timestamp) {
        String action = intent.getAction() == null ? "" : intent.getAction();
        String url = intent.getStringExtra(MobileRadioPlaybackService.EXTRA_URL);
        String title = intent.getStringExtra(MobileRadioPlaybackService.EXTRA_TITLE);
        float volume = intent.getFloatExtra(MobileRadioPlaybackService.EXTRA_VOLUME, 1f);
        boolean hls = intent.getBooleanExtra(MobileRadioPlaybackService.EXTRA_HLS, false);
        return timestamp + "\n" + action + "\n" + (url == null ? "" : url) + "\n"
            + (title == null ? "" : title) + "\n" + Float.toString(volume) + "\n" + hls;
    }

    private static String mac(SecretKey key, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(key);
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }

    private static SecretKey getKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build());
            generator.generateKey();
            keyStore.load(null);
        }
        return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
    }
}
