package org.telegram.messenger.kgram;

/**
 * Client message-send policy for kgram / OpenIM.
 * No Android UI dependency — unit-testable on a plain JVM.
 *
 * Official OpenIM clients send over WebSocket uplink (reqIdentifier=1003).
 * Admin REST {@code POST /msg/send_msg} is not a client send channel.
 *
 * With OpenIM friendVerify enabled, text send requires an established mutual
 * friendship. A friend *request* is not the same as being friends; OpenIM
 * returns errCode 1303 (NotPeersFriend) until both sides are friends.
 */
public final class KgramSendPolicy {
    public static final int WS_SEND_MSG = 1003;
    public static final int WS_PUSH_MSG = 2001;

    /** OpenIM: target is not a friend / not mutual friends under friendVerify. */
    public static final int ERR_NOT_PEERS_FRIEND = 1303;
    /** OpenIM: already in a friend relationship (treat add-friend as success). */
    public static final int ERR_ALREADY_FRIENDS = 1304;

    private KgramSendPolicy() {}

    /** Client text send must use the gateway WSS path, not HTTP admin proxy. */
    public static boolean usesOfficialWsUplink() {
        return true;
    }

    public static boolean allowsHttpAdminSendFallback() {
        return false;
    }

    public static boolean tokenAllowedInWebSocketUrl() {
        return false;
    }

    /** Official SendMsgResp / WS send ACK fields — seq is not among them. */
    public static boolean sendAckIncludesSeq() {
        return false;
    }

    public static boolean seqArrivesOnPush() {
        return true;
    }

    public static int officialSendReqIdentifier() {
        return WS_SEND_MSG;
    }

    public static int officialPushReqIdentifier() {
        return WS_PUSH_MSG;
    }

    /**
     * Envelope / MsgData sendID must equal the authenticated user.
     * Claiming another user is not permitted.
     */
    public static boolean isSendIDAllowed(String tokenSubject, String claimedSendID) {
        if (tokenSubject == null || tokenSubject.length() == 0) {
            return false;
        }
        return tokenSubject.equals(claimedSendID);
    }

    /** Product: keep OpenIM friendVerify on; never skip the friendship gate. */
    public static boolean requiresMutualFriendshipBeforeSend() {
        return true;
    }

    /** Never call admin import_friend from the client / send path. */
    public static boolean allowsSilentImportFriend() {
        return false;
    }

    /**
     * A successful {@code /v1/friends/request} (or already-friends 1304) only
     * means a request was recorded — it does not authorize sending.
     */
    public static boolean friendRequestAloneAuthorizesSend() {
        return false;
    }

    /** Mutual friendship: each user appears on the other's friend list. */
    public static boolean isMutualFriendship(boolean inUser1Friends, boolean inUser2Friends) {
        return inUser1Friends && inUser2Friends;
    }

    /** Gate used by the send path after is_friend returns. */
    public static boolean mayAttemptTextSend(boolean mutualFriends) {
        return mutualFriends;
    }

    /** User-visible / log text when send is blocked for non-friend. */
    public static String notFriendUserMessage(boolean friendRequestAttempted) {
        if (friendRequestAttempted) {
            return "Cannot send: not friends yet (1303). Friend request sent — wait for accept.";
        }
        return "Cannot send: not friends yet (1303). Send a friend request first.";
    }

    public static String describeSendFailure(int errCode) {
        if (errCode == ERR_NOT_PEERS_FRIEND) {
            return notFriendUserMessage(false);
        }
        return "Send failed (" + errCode + ")";
    }
}
