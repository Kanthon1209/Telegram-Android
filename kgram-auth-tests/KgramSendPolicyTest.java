import org.telegram.messenger.kgram.KgramSendPolicy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class KgramSendPolicyTest {
    public static void main(String[] args) throws Exception {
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

        testWsWriteSerializationAndSendIdRestart(args.length > 0 ? Paths.get(args[0]) : Paths.get(".."));

        testUplinkUsesBinaryFrames(args.length > 0 ? Paths.get(args[0]) : Paths.get(".."));

        System.out.println("OK: all KgramSendPolicy checks passed");
    }

    /** c76fc756 behavior: ping + business sendText share the session lock; sendID mismatch restarts WS. */
    private static void testWsWriteSerializationAndSendIdRestart(Path root) throws Exception {
        String ws = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMWebSocket.java");
        String ping = braceBody(ws, "private final Runnable pingRunnable");
        int[] pingLock = lockSpanAround(ping, ping.indexOf("ws.sendText("), "ping");
        expect(pingLock != null, "ping sendText must be inside a synchronized (lock) block");
        // Only the business send, not the ping, is in sendTextMessage.
        String send = braceBody(ws, "public SendResult sendTextMessage(String recvID, String groupID, int sessionType");
        int bizSend = send.indexOf("ws.sendBinary(encodeUplinkFrame(frame))");
        int[] sendLock = lockSpanAround(send, bizSend, "business send");
        expect(sendLock != null, "business sendBinary must be inside a synchronized (lock) block");
        String locked = sendLock == null ? "" : send.substring(sendLock[0], sendLock[1]);
        expect(locked.contains("if (socket != ws || !ws.isOpen())"),
                "locked send must verify the socket is still the live one");
        int stale = locked.indexOf("pendingSends.remove(msgIncr);");
        expect(stale >= 0 && stale < locked.indexOf("ws.sendBinary("),
                "stale socket must drop pending send before writing");
        expect(ws.contains("public String getUserID()"), "OpenIMWebSocket exposes session userID");

        String client = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMImClient.java");
        String single = methodBody(client, "public static ApiResult<JSONObject> sendText(String imToken, String sendID");
        String group = methodBody(client, "public static ApiResult<JSONObject> sendGroupText(");
        for (String[] pair : new String[][]{{"single", single}, {"group", group}}) {
            int restart = pair[1].indexOf("restartWebSocketIfUserMismatch(ws, sendID)");
            int start = pair[1].indexOf("ws.start(sendID, imToken)");
            expect(restart >= 0 && start > restart, pair[0] + " send checks WS user before (re)start");
        }
        expect(!single.contains("/v1/messages/send"), "sendText must not POST gateway HTTP /v1/messages/send");
        String helper = methodBody(client, "private static void restartWebSocketIfUserMismatch(");
        expect(helper.contains("!wsUser.equals(sendID)") && helper.contains("ws.stop()"),
                "mismatch between WS session user and sendID stops WS");
        expect(helper.contains("sendID == null || sendID.length() == 0"),
                "empty sendID (legacy caller) does not tear down the session");

        String bridge = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramTgBridge.java");
        expect(bridge.contains("sendTextAsync(token, me, peer, nick, textMsg, clientMsgID"),
                "KgramTgBridge passes sendID to sendTextAsync");
        String livekit = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramLiveKitCalls.java");
        expect(livekit.contains("sendTextAsync(imToken, me, peer, nick, text, null"),
                "KgramLiveKitCalls passes sendID to sendTextAsync");
    }

    /**
     * OpenIM msggateway readMessage() returns only BinaryMessage payloads to the
     * business handler; a TextMessage is accepted only as {"type":"ping"|"pong"}
     * ("not support text message type" otherwise). So every 1003 business frame
     * (text + picture, single + group) must go out via sendBinary, ping stays text.
     */
    private static void testUplinkUsesBinaryFrames(Path root) throws Exception {
        String ws = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMWebSocket.java");
        expect(!ws.contains("ws.sendText(frame.toString())"),
                "no business frame may be sent as a WS text frame");
        String text = braceBody(ws, "public SendResult sendTextMessage(String recvID, String groupID, int sessionType");
        String pic = braceBody(ws, "public SendResult sendPictureMessage(String recvID, String groupID, int sessionType");
        expect(text.contains("ws.sendBinary(encodeUplinkFrame(frame))"), "text send (single/group) uses binary frame");
        expect(pic.contains("ws.sendBinary(encodeUplinkFrame(frame))"), "picture send (single/group) uses binary frame");
        expect(!text.contains("ws.sendText(") && !pic.contains("ws.sendText("), "business sends must not call sendText");
        int binaryWrites = countOccurrences(ws, "ws.sendBinary(");
        expect(binaryWrites == 2, "exactly the two business send paths write binary frames, got " + binaryWrites);
        String ping = braceBody(ws, "private final Runnable pingRunnable");
        expect(ping.contains("ws.sendText(\"{\\\"type\\\":\\\"ping\\\"}\")"), "ping stays a WS text frame (OpenIM accepts text ping)");
        expect(!ping.contains("ws.sendBinary("), "ping must not be switched to binary");
        String enc = braceBody(ws, "static byte[] encodeUplinkFrame(JSONObject frame)");
        expect(enc.contains("frame.toString().getBytes(StandardCharsets.UTF_8)"),
                "uplink frame is the JSON envelope encoded as UTF-8 bytes");
        // Downlink: binary + gzip parsing is unchanged.
        expect(ws.contains("public void onBinaryMessage(WebSocket websocket, byte[] binary)"),
                "downlink binary handler kept");
        expect(ws.contains("new java.util.zip.GZIPInputStream("), "downlink gzip decoding kept");
    }

    private static int countOccurrences(String s, String needle) {
        int n = 0;
        for (int i = s.indexOf(needle); i >= 0; i = s.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static String read(Path root, String rel) throws Exception {
        return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
    }

    /** Body from the given signature to the next top-level (4-space indented) closing brace. */
    private static String methodBody(String src, String signature) {
        int i = src.indexOf(signature);
        if (i < 0) {
            throw new AssertionError("missing " + signature);
        }
        int end = src.indexOf("\n    }\n", i);
        return end < 0 ? src.substring(i) : src.substring(i, end);
    }

    /** Text from the signature through its matching closing brace (brace counting). */
    private static String braceBody(String src, String signature) {
        int i = src.indexOf(signature);
        if (i < 0) {
            throw new AssertionError("missing " + signature);
        }
        int open = src.indexOf('{', i);
        int depth = 0;
        for (int j = open; j < src.length(); j++) {
            char c = src.charAt(j);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(i, j + 1);
                }
            }
        }
        return src.substring(i);
    }

    /**
     * If {@code target} lies inside a {@code synchronized (lock) { ... }} block, returns that
     * block's [start, end]; otherwise null. Braces are matched by counting.
     */
    private static int[] lockSpanAround(String body, int target, String what) {
        if (target < 0) {
            throw new AssertionError("missing target write in " + what);
        }
        String marker = "synchronized (lock)";
        int from = 0;
        while (true) {
            int k = body.indexOf(marker, from);
            if (k < 0 || k > target) {
                return null;
            }
            int open = body.indexOf('{', k);
            int depth = 0;
            int close = -1;
            for (int j = open; j < body.length(); j++) {
                char c = body.charAt(j);
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        close = j;
                        break;
                    }
                }
            }
            if (open < target && target < close) {
                return new int[]{open, close};
            }
            from = k + marker.length();
        }
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
