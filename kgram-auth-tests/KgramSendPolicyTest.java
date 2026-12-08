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

        expect(KgramSendPolicy.requiresMutualFriendshipBeforeSend(), "friendVerify requires mutual friends");
        expect(!KgramSendPolicy.allowsSilentImportFriend(), "no silent import_friend");
        expect(!KgramSendPolicy.friendRequestAloneAuthorizesSend(), "request != authorized send");
        expect(KgramSendPolicy.isMutualFriendship(true, true), "mutual both true");
        expect(!KgramSendPolicy.isMutualFriendship(true, false), "one-way not mutual");
        expect(!KgramSendPolicy.isMutualFriendship(false, true), "reverse one-way not mutual");
        expect(!KgramSendPolicy.isMutualFriendship(false, false), "strangers not mutual");
        expect(KgramSendPolicy.mayAttemptTextSend(true), "friends may send");
        expect(!KgramSendPolicy.mayAttemptTextSend(false), "non-friends must not send");
        expect(KgramSendPolicy.ERR_NOT_PEERS_FRIEND == 1303, "1303 NotPeersFriend");
        expect(KgramSendPolicy.ERR_ALREADY_FRIENDS == 1304, "1304 already friends");
        String blocked = KgramSendPolicy.notFriendUserMessage(true);
        expect(blocked.contains("1303"), "user message names 1303");
        expect(blocked.toLowerCase().contains("friend"), "user message mentions friend");
        expect(KgramSendPolicy.describeSendFailure(1303).contains("1303"), "describe 1303");
        expect(KgramSendPolicy.describeSendFailure(500).contains("500"), "describe other codes");

        System.out.println("OK: all KgramSendPolicy checks passed");
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
