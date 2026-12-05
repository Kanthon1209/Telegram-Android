package org.telegram.messenger.kgram;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Applies on-disk retention for Kgram/Telegram diagnostic files and message-cache temps.
 * Safe to call from UI or background; best-effort and never throws to callers.
 */
public final class KgramStorageGuard {
    private KgramStorageGuard() {}

    private static final Object LOCK = new Object();
    private static long lastEnforceMs;

    /** Throttle automatic enforcement so hot paths do not scan the directory constantly. */
    public static final long MIN_ENFORCE_INTERVAL_MS = 60_000L;

    public static void enforceOnStartup() {
        enforce(true, null);
    }

    public static void enforceIfDue() {
        enforce(false, null);
    }

    public static void enforce(boolean force) {
        enforce(force, null);
    }

    /**
     * @param protect names/paths of open log writers that must not be deleted.
     *                When null, only message-cache temps are cleaned unless force-trim of
     *                orphan dumps is still desired — callers that hold open FileLog writers
     *                must pass protect (see FileLog.enforceLogsBudget).
     */
    public static void enforce(boolean force, Set<String> protect) {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            if (!force && now - lastEnforceMs < MIN_ENFORCE_INTERVAL_MS) {
                return;
            }
            lastEnforceMs = now;
        }
        try {
            File logs = AndroidUtilities.getLogsDir();
            if (logs != null) {
                // Never trim the active writers away: if protect is null, skip log trim and
                // only clean message-cache temps. FileLog always passes protect.
                if (protect != null) {
                    trimLogsDir(logs, protect);
                }
            }
        } catch (Throwable ignore) {
        }
        try {
            Context ctx = org.telegram.messenger.ApplicationLoader.applicationContext;
            if (ctx != null) {
                KgramMessageCache.cleanupTemps(ctx);
            }
        } catch (Throwable ignore) {
        }
    }

    /**
     * Delete managed files in {@code dir} until under the default budget.
     * {@code protect} absolute paths or file names currently open for writing.
     */
    public static int trimLogsDir(File dir, Set<String> protect) {
        if (dir == null || !dir.isDirectory()) {
            return 0;
        }
        File[] listed = dir.listFiles();
        if (listed == null || listed.length == 0) {
            return 0;
        }
        ArrayList<KgramLogRetention.Entry> entries = new ArrayList<>(listed.length);
        HashSet<String> protectNames = new HashSet<>();
        if (protect != null) {
            for (String p : protect) {
                if (p == null || p.length() == 0) continue;
                protectNames.add(p);
                int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
                if (slash >= 0 && slash + 1 < p.length()) {
                    protectNames.add(p.substring(slash + 1));
                }
            }
        }
        for (File f : listed) {
            if (f == null || !f.isFile()) continue;
            String name = f.getName();
            if (!KgramLogRetention.isManagedName(name)) continue;
            entries.add(new KgramLogRetention.Entry(name, f.length(), f.lastModified()));
        }
        List<String> victims = KgramLogRetention.selectVictims(
                entries, protectNames,
                KgramLogRetention.DEFAULT_MAX_BYTES,
                KgramLogRetention.DEFAULT_MAX_FILES);
        int deleted = 0;
        for (String name : victims) {
            File f = new File(dir, name);
            try {
                if (f.isFile() && f.delete()) {
                    deleted++;
                }
            } catch (Throwable ignore) {
            }
        }
        return deleted;
    }

    /** Absolute paths FileLog should keep while open. */
    public static Set<String> protectOpenLogFiles(File current, File network, File tonlib, File mtproto) {
        HashSet<String> set = new HashSet<>();
        addPath(set, current);
        addPath(set, network);
        addPath(set, tonlib);
        addPath(set, mtproto);
        return set;
    }

    private static void addPath(Set<String> set, File f) {
        if (f == null) return;
        try {
            set.add(f.getName());
            set.add(f.getAbsolutePath());
        } catch (Throwable ignore) {
        }
    }
}
