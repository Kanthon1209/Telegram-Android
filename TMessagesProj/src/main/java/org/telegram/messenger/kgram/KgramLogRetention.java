package org.telegram.messenger.kgram;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure retention policy for Telegram/Kgram on-disk diagnostic files.
 * Keeps the logs directory from growing without bound on debug builds.
 */
public final class KgramLogRetention {
    private KgramLogRetention() {}

    /** Soft cap for the whole logs directory (text + network + hprof). */
    public static final long DEFAULT_MAX_BYTES = 32L * 1024L * 1024L;

    /** Soft cap on number of files retained in the logs directory. */
    public static final int DEFAULT_MAX_FILES = 24;

    /** Rotate the active text log once it exceeds this size. */
    public static final long DEFAULT_ACTIVE_FILE_MAX_BYTES = 8L * 1024L * 1024L;

    public static final class Entry {
        public final String name;
        public final long size;
        public final long mtimeMs;

        public Entry(String name, long size, long mtimeMs) {
            this.name = name;
            this.size = size;
            this.mtimeMs = mtimeMs;
        }
    }

    /** True for diagnostic dumps we manage (logs, mtproto, net, heap). */
    public static boolean isManagedName(String name) {
        if (name == null || name.length() == 0) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".txt")
                || lower.endsWith(".hprof")
                || lower.endsWith(".log");
    }

    /**
     * Select file names to delete so remaining managed files fit under maxBytes and maxFiles.
     * Protected names are never returned. Oldest managed files are preferred victims;
     * among the same age, larger files (typically hprof) go first.
     */
    public static List<String> selectVictims(List<Entry> files, Set<String> protect,
                                             long maxBytes, int maxFiles) {
        if (files == null || files.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> protectedNames = protect != null ? protect : Collections.emptySet();
        ArrayList<Entry> managed = new ArrayList<>();
        long total = 0;
        for (Entry e : files) {
            if (e == null || e.name == null || !isManagedName(e.name)) {
                continue;
            }
            managed.add(e);
            total += Math.max(0, e.size);
        }
        if (managed.isEmpty()) {
            return Collections.emptyList();
        }
        // Victim order: heap dumps first (largest / least useful to keep many of),
        // then oldest files; tie-break by larger size.
        managed.sort(new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                boolean ah = a.name.toLowerCase(Locale.US).endsWith(".hprof");
                boolean bh = b.name.toLowerCase(Locale.US).endsWith(".hprof");
                if (ah != bh) {
                    return ah ? -1 : 1;
                }
                int c = Long.compare(a.mtimeMs, b.mtimeMs);
                if (c != 0) {
                    return c;
                }
                return Long.compare(b.size, a.size);
            }
        });

        HashSet<String> doomed = new HashSet<>();
        int remaining = managed.size();
        for (Entry e : managed) {
            boolean overCount = maxFiles > 0 && remaining > maxFiles;
            boolean overBytes = maxBytes > 0 && total > maxBytes;
            if (!overCount && !overBytes) {
                break;
            }
            if (protectedNames.contains(e.name)) {
                continue;
            }
            if (doomed.add(e.name)) {
                total -= Math.max(0, e.size);
                remaining--;
            }
        }
        if (doomed.isEmpty()) {
            return Collections.emptyList();
        }
        ArrayList<String> out = new ArrayList<>(doomed);
        Collections.sort(out);
        return out;
    }
}
