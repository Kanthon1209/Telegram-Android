import org.telegram.messenger.kgram.KgramReadDedupPolicy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offline unit tests: send-ACK seq=0 + WS seq must not become two bubbles on reopen. */
public class KgramReadDedupPolicyTest {
    public static void main(String[] args) {
        int failed = 0;

        failed += check("paint only seq>0", KgramReadDedupPolicy.shouldPaintFromDiskCache(12));
        failed += check("skip seq0 paint", !KgramReadDedupPolicy.shouldPaintFromDiskCache(0));
        failed += check("skip neg paint", !KgramReadDedupPolicy.shouldPaintFromDiskCache(-3));

        failed += check("out unread", KgramReadDedupPolicy.outUnread(true, 10, 5));
        failed += check("out read", !KgramReadDedupPolicy.outUnread(true, 10, 10));
        failed += check("neg id never read-tick as peer-read", !KgramReadDedupPolicy.outUnread(true, -900001, 0));
        failed += check("incoming never outUnread", !KgramReadDedupPolicy.outUnread(false, 10, 0));

        KgramReadDedupPolicy.IdentityMsg ack = new KgramReadDedupPolicy.IdentityMsg(
                "c-uuid-1", null, 0, 1000, "hello");
        KgramReadDedupPolicy.IdentityMsg push = new KgramReadDedupPolicy.IdentityMsg(
                "c-uuid-1", "s-1", 42, 1001, "hello");
        List<KgramReadDedupPolicy.IdentityMsg> merged = KgramReadDedupPolicy.mergeByIdentity(list(ack, push));
        failed += check("ack+push collapse", merged.size() == 1
                && merged.get(0).seq == 42
                && "c-uuid-1".equals(merged.get(0).clientMsgID)
                && "s-1".equals(merged.get(0).serverMsgID));

        KgramReadDedupPolicy.IdentityMsg other = new KgramReadDedupPolicy.IdentityMsg(
                "c-uuid-2", "s-2", 41, 900, "earlier");
        merged = KgramReadDedupPolicy.mergeByIdentity(list(ack, other, push));
        failed += check("two logical msgs", merged.size() == 2);

        // Reverse order: push first, then stale ack must not resurrect a twin.
        merged = KgramReadDedupPolicy.mergeByIdentity(list(push, ack));
        failed += check("push then ack still one", merged.size() == 1 && merged.get(0).seq == 42);

        Set<Long> seenSeq = new HashSet<>();
        Set<String> seenClient = new HashSet<>();
        failed += check("first seen", !KgramReadDedupPolicy.alreadySeen(seenSeq, seenClient, 42, "c-uuid-1", "s-1"));
        failed += check("dup by client", KgramReadDedupPolicy.alreadySeen(seenSeq, seenClient, 0, "c-uuid-1", null));
        failed += check("dup by seq", KgramReadDedupPolicy.alreadySeen(seenSeq, seenClient, 42, null, null));
        failed += check("dup by server", KgramReadDedupPolicy.alreadySeen(seenSeq, seenClient, 0, null, "s-1"));

        // prefer keeps higher seq and fills missing fields
        KgramReadDedupPolicy.IdentityMsg a = new KgramReadDedupPolicy.IdentityMsg("c", null, 0, 1, "x");
        KgramReadDedupPolicy.IdentityMsg b = new KgramReadDedupPolicy.IdentityMsg(null, "s", 9, 2, "x");
        KgramReadDedupPolicy.IdentityMsg p = KgramReadDedupPolicy.prefer(a, b);
        failed += check("prefer fills ids", p.seq == 9 && "c".equals(p.clientMsgID) && "s".equals(p.serverMsgID));

        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramReadDedupPolicyTest OK");
    }

    @SafeVarargs
    private static List<KgramReadDedupPolicy.IdentityMsg> list(KgramReadDedupPolicy.IdentityMsg... msgs) {
        ArrayList<KgramReadDedupPolicy.IdentityMsg> out = new ArrayList<>();
        for (KgramReadDedupPolicy.IdentityMsg m : msgs) {
            out.add(m);
        }
        return out;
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
