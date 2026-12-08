import org.telegram.messenger.kgram.KgramHistoryPolicy;

import java.util.List;

/** Offline unit tests for history/order policy (upward pagination / non-text holes). */
public class KgramHistoryPolicyTest {
    public static void main(String[] args) {
        int failed = 0;
        failed += check("normalize ms", KgramHistoryPolicy.normalizeSendTimeMs(1_700_000_000_000L, 0) == 1_700_000_000_000L);
        failed += check("normalize sec", KgramHistoryPolicy.normalizeSendTimeMs(1_700_000_000L, 0) == 1_700_000_000_000L);
        failed += check("normalize createTime sec", KgramHistoryPolicy.normalizeSendTimeMs(0, 1_700_000_000L) == 1_700_000_000_000L);

        failed += check("isEnd begin1", KgramHistoryPolicy.computeIsEnd(true, 1, 5, null, 3));
        failed += check("isEnd minSeq1", KgramHistoryPolicy.computeIsEnd(true, 10, 1, null, 3));
        failed += check("not end empty mid", !KgramHistoryPolicy.computeIsEnd(true, 50, Long.MAX_VALUE, null, 0));
        failed += check("not end on error", !KgramHistoryPolicy.computeIsEnd(false, 1, 1, true, 0));
        // serverIsEnd alone at begin>1 must NOT seal (hole / per-pull hint).
        failed += check("not end serverIsEnd empty mid", !KgramHistoryPolicy.computeIsEnd(true, 20, Long.MAX_VALUE, true, 0));
        failed += check("isEnd begin1 even if empty", KgramHistoryPolicy.computeIsEnd(true, 1, Long.MAX_VALUE, true, 0));

        failed += check("endCheck error", KgramHistoryPolicy.endCheckCount(false, false, 0) == 0);
        failed += check("endCheck mid", KgramHistoryPolicy.endCheckCount(true, false, 7) == 7);
        failed += check("endCheck seal", KgramHistoryPolicy.endCheckCount(true, true, 7) == 8);
        failed += check("endCheck empty not seal", KgramHistoryPolicy.endCheckCount(true, false, 0) == 0);

        failed += check("id for seq", KgramHistoryPolicy.messageIdForSeq(42, -9) == 42);
        failed += check("id for zero", KgramHistoryPolicy.messageIdForSeq(0, -900001) == -900001);
        failed += check("id never positive synthetic", KgramHistoryPolicy.messageIdForSeq(0, -1) < 0);

        List<long[]> gaps = KgramHistoryPolicy.gapRanges(100, 250, 50);
        failed += check("gap pages", gaps.size() == 3
                && gaps.get(0)[0] == 201 && gaps.get(0)[1] == 250
                && gaps.get(1)[0] == 151 && gaps.get(1)[1] == 200
                && gaps.get(2)[0] == 101 && gaps.get(2)[1] == 150);
        failed += check("no gap", KgramHistoryPolicy.gapRanges(250, 250, 50).isEmpty());
        failed += check("advance", KgramHistoryPolicy.advanceHeldMax(10, 12) == 12
                && KgramHistoryPolicy.advanceHeldMax(10, 0) == 10);

        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramHistoryPolicyTest OK");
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
