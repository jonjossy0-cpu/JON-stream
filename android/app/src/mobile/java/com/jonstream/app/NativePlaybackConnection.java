package com.jonstream.app;

import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.Executor;

/**
 * Lifecycle helper for attaching native screens to the shared Media3 service.
 * The owner must call release() from its Activity/Fragment teardown.
 */
public final class NativePlaybackConnection {
    public interface Callback {
        void onConnected(MediaController controller);
        void onError(String message);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor mainExecutor = command -> main.post(command);
    private ListenableFuture<MediaController> future;
    private MediaController controller;
    private boolean released;

    public void connect(Context context, Callback callback) {
        if (context == null || callback == null || released) return;
        if (controller != null) {
            callback.onConnected(controller);
            return;
        }
        if (future != null) return;

        SessionToken token = new SessionToken(
                context.getApplicationContext(),
                new ComponentName(context, NativePlaybackService.class)
        );
        future = new MediaController.Builder(context.getApplicationContext(), token).buildAsync();
        ListenableFuture<MediaController> pending = future;
        pending.addListener(() -> {
            if (released) {
                MediaController.releaseFuture(pending);
                return;
            }
            try {
                controller = pending.get();
                callback.onConnected(controller);
            } catch (Exception error) {
                future = null;
                String message = error.getMessage();
                callback.onError(message == null ? "Could not connect to the native player." : message);
            }
        }, mainExecutor);
    }

    public MediaController getController() {
        return controller;
    }

    public void release() {
        released = true;
        controller = null;
        if (future != null) {
            MediaController.releaseFuture(future);
            future = null;
        }
    }
}
