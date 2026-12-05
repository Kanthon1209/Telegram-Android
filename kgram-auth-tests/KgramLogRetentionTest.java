import org.telegram.messenger.kgram.KgramLogRetention;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offline unit tests for log retention (no Android runtime). */
public class KgramLogRetentionTest {
    public static void main(String[] args) {
        int failed = 0;
        failed += check("managed names", expectManaged());
        failed += check("drops oldest over count", expectCountCap());
        failed += check("drops large hprof over bytes", expectBytesCap());
        failed += check("protects open file", expectProtect());
        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramLogRetentionTest OK");
    }

    private static boolean expectManaged() {
        return KgramLogRetention.isManagedName("01_01_2026_12_00_00.txt")
                && KgramLogRetention.isManagedName("latest_heap.hprof")
                && KgramLogRetention.isManagedName("x_net.txt")
                && !KgramLogRetention.isManagedName("cache4.db")
                && !KgramLogRetention.isManagedName(null);
    }

    private static boolean expectCountCap() {
        List<KgramLogRetention.Entry> files = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            files.add(new KgramLogRetention.Entry("log" + i + ".txt", 100, i * 1000L));
        }
        List<String> victims = KgramLogRetention.selectVictims(files, null, 1024L * 1024L, 3);
        // 10 files, max 3 → 7 victims, oldest names
        return victims.size() == 7
                && victims.contains("log0.txt")
                && victims.contains("log6.txt")
                && !victims.contains("log9.txt");
    }

    private static boolean expectBytesCap() {
        List<KgramLogRetention.Entry> files = Arrays.asList(
                new KgramLogRetention.Entry("old.txt", 100, 1),
                new KgramLogRetention.Entry("fat.hprof", 50_000_000L, 2),
                new KgramLogRetention.Entry("new.txt", 100, 3)
        );
        List<String> victims = KgramLogRetention.selectVictims(files, null, 1_000_000L, 24);
        return victims.size() == 1 && victims.contains("fat.hprof");
    }

    private static boolean expectProtect() {
        List<KgramLogRetention.Entry> files = Arrays.asList(
                new KgramLogRetention.Entry("keep.txt", 9_000_000L, 1),
                new KgramLogRetention.Entry("old.txt", 9_000_000L, 0)
        );
        Set<String> protect = new HashSet<>();
        protect.add("keep.txt");
        List<String> victims = KgramLogRetention.selectVictims(files, protect, 1_000_000L, 24);
        return victims.equals(Arrays.asList("old.txt"));
    }

    private static int check(String name, boolean ok) {
        if (!ok) {
            System.err.println("FAIL: " + name);
            return 1;
        }
        System.out.println("ok: " + name);
        return 0;
    }
}
