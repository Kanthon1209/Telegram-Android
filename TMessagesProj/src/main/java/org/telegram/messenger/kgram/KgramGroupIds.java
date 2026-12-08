package org.telegram.messenger.kgram;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stable OpenIM groupID ↔ Telegram negative dialogId mapping.
 * Numeric groupIDs map as {@code -Long.parseLong(groupID)}; non-numeric ones
 * use a positive hash of the string, still stored negative as dialogId, with
 * the original groupID persisted so reverse lookup works after process death.
 */
public final class KgramGroupIds {
    private static final String PREFS = "kgram_group_ids";
    private static final ConcurrentHashMap<Long, String> DIALOG_TO_GROUP = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> GROUP_TO_DIALOG = new ConcurrentHashMap<>();
    private static volatile boolean loaded;

    private KgramGroupIds() {}

    public static synchronized void ensureLoaded(Context ctx) {
        if (loaded || ctx == null) {
            return;
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Map<String, ?> all = sp.getAll();
        if (all != null) {
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (e.getKey() == null || !(e.getValue() instanceof String)) continue;
                if (!e.getKey().startsWith("d:")) continue;
                try {
                    long dialogId = Long.parseLong(e.getKey().substring(2));
                    String groupID = (String) e.getValue();
                    if (dialogId >= 0 || TextUtils.isEmpty(groupID)) continue;
                    DIALOG_TO_GROUP.put(dialogId, groupID);
                    GROUP_TO_DIALOG.put(groupID, dialogId);
                } catch (Exception ignore) {
                }
            }
        }
        loaded = true;
    }

    public static long dialogIdForGroup(Context ctx, String groupID) {
        if (TextUtils.isEmpty(groupID)) {
            return 0;
        }
        ensureLoaded(ctx);
        Long cached = GROUP_TO_DIALOG.get(groupID);
        if (cached != null && cached < 0) {
            return cached;
        }
        long chatId = positiveId(groupID);
        long dialogId = -chatId;
        remember(ctx, dialogId, groupID);
        return dialogId;
    }

    public static String groupIdForDialog(Context ctx, long dialogId) {
        if (dialogId >= 0) {
            return null;
        }
        ensureLoaded(ctx);
        String g = DIALOG_TO_GROUP.get(dialogId);
        if (!TextUtils.isEmpty(g)) {
            return g;
        }
        // Fallback for pure-numeric groupIDs that were never persisted.
        return Long.toString(-dialogId);
    }

    public static long chatIdForGroup(Context ctx, String groupID) {
        long dialogId = dialogIdForGroup(ctx, groupID);
        return dialogId < 0 ? -dialogId : 0;
    }

    public static void remember(Context ctx, long dialogId, String groupID) {
        if (dialogId >= 0 || TextUtils.isEmpty(groupID)) {
            return;
        }
        DIALOG_TO_GROUP.put(dialogId, groupID);
        GROUP_TO_DIALOG.put(groupID, dialogId);
        if (ctx == null) {
            return;
        }
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString("d:" + dialogId, groupID)
                    .apply();
        } catch (Throwable ignore) {
        }
    }

    private static long positiveId(String groupID) {
        try {
            long v = Long.parseLong(groupID.trim());
            if (v > 0) {
                return v;
            }
            if (v < 0) {
                return -v;
            }
        } catch (Exception ignore) {
        }
        long h = groupID.hashCode() & 0x7fffffffL;
        return h == 0 ? 1 : h;
    }
}
