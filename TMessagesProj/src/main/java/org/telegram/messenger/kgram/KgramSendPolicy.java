package org.telegram.messenger.kgram;

/**
 * Client message-send policy for kgram / OpenIM.
 * No Android UI dependency — unit-testable on a plain JVM.
 *
 * Official OpenIM clients send over WebSocket uplink (reqIdentifier=1003).
 * Admin REST {@code POST /msg/send_msg} is not a client send channel.
 */
public final class KgramSendPolicy {
    public static final int WS_SEND_MSG = 1003;
    public static final int WS_PUSH_MSG = 2001;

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
}
