package org.telegram.messenger.kgram;

import android.content.Context;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

/**
 * Shows the short explanation for a feature that is hidden or disabled.
 */
public final class KgramUnavailable {
    private KgramUnavailable() {}

    public static void show(KgramFeaturePolicy.Feature feature) {
        showMessage(KgramFeaturePolicy.unavailableMessage(feature));
    }

    /** Toast a short explanation. Empty messages are ignored. */
    public static void showMessage(String message) {
        if (message == null || message.length() == 0) {
            return;
        }
        try {
            AndroidUtilities.runOnUIThread(() -> toast(message));
        } catch (Throwable t) {
            toast(message);
        }
    }

    private static void toast(String message) {
        try {
            Context ctx = ApplicationLoader.applicationContext;
            if (ctx == null) {
                return;
            }
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignore) {
        }
    }
}
