import org.telegram.messenger.kgram.KgramSendPolicy;

public final class KgramSendPolicyTest {
    public static void main(String[] args) {
        expect(KgramSendPolicy.usesOfficialWsUplink(), "must use WS uplink");
        expect(!KgramSendPolicy.allowsHttpAdminSendFallback(), "no HTTP admin send fallback");
        expect(!KgramSendPolicy.tokenAllowedInWebSocketUrl(), "token not in WS URL");
        expect(!KgramSendPolicy.sendAckIncludesSeq(), "send ACK has no seq");
        expect(KgramSendPolicy.seqArrivesOnPush(), "seq on push");
        expect(KgramSendPolicy.officialSendReqIdentifier() == 1003, "send reqIdentifier");
        expect(KgramSendPolicy.officialPushReqIdentifier() == 2001, "push reqIdentifier");
        expect(KgramSendPolicy.isSendIDAllowed("alice", "alice"), "self sendID ok");
        expect(!KgramSendPolicy.isSendIDAllowed("alice", "eve"), "impersonation blocked");
        expect(!KgramSendPolicy.isSendIDAllowed("", "alice"), "empty subject blocked");
        System.out.println("OK: all KgramSendPolicy checks passed");
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
