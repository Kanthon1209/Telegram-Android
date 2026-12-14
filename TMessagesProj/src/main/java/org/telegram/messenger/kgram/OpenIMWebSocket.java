package org.telegram.messenger.kgram;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.Log;

import com.neovisionaries.ws.client.WebSocket;
import com.neovisionaries.ws.client.WebSocketAdapter;
import com.neovisionaries.ws.client.WebSocketException;
import com.neovisionaries.ws.client.WebSocketFactory;
import com.neovisionaries.ws.client.WebSocketFrame;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * OpenIM message-gateway WebSocket (sdkType=js JSON envelope).
 * Official client send path: uplink reqIdentifier=1003 (WSSendMsg).
 * Realtime push: reqIdentifier=2001. Ping / reconnect run on a dedicated
 * HandlerThread so OEM main-looper freezes in background cannot kill keep-alive.
 */
public final class OpenIMWebSocket {
    public static final int WS_SEND_MSG = 1003;
    public static final int WS_PUSH_MSG = 2001;
    public static final int WS_KICK = 2002;
    private static final String TAG = "kgram-ws";
    private static final long DEFAULT_SEND_TIMEOUT_MS = 15_000L;

    public interface Listener {
        void onPushMessages(OpenIMProtoLite.DecodedPush push);
        void onConnected();
        void onDisconnected(String reason);

        /**
         * Socket lifecycle changed. The UI should re-read {@link #phase()}
         * rather than assume the gateway is up.
         */
        default void onConnectionPhase(KgramConnectionPolicy.Phase phase) {}
    }

    private static final OpenIMWebSocket INSTANCE = new OpenIMWebSocket();

    public static OpenIMWebSocket getInstance() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private final AtomicInteger generation = new AtomicInteger(0);
    private final AtomicLong msgIncrSeq = new AtomicLong(1);
    private final ConcurrentHashMap<String, PendingSend> pendingSends = new ConcurrentHashMap<>();
    private WebSocket socket;
    private Listener listener;
    private String userID;
    private String token;
    private boolean running;
    private int backoffMs = 1000;
    /** Real socket lifecycle. UI connection chrome reads this; MTProto does not. */
    private volatile KgramConnectionPolicy.Phase phase = KgramConnectionPolicy.Phase.IDLE;

    private static final class PendingSend {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile int errCode = -1;
        volatile String errMsg = "timeout";
        volatile JSONObject data;
    }

    /** Result of a WSSendMsg ACK (official SendMsgResp has no seq). */
    public static final class SendResult {
        public final int errCode;
        public final String errMsg;
        public final JSONObject data; // serverMsgID / clientMsgID / sendTime

        public SendResult(int errCode, String errMsg, JSONObject data) {
            this.errCode = errCode;
            this.errMsg = errMsg != null ? errMsg : "";
            this.data = data;
        }

        public boolean ok() {
            return errCode == 0;
        }
    }

    private HandlerThread workerThread;
    private Handler workerHandler;

    private final Runnable reconnectRunnable = this::connectInternal;
    private final Runnable pingRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            try {
                synchronized (lock) {
                    WebSocket ws = socket;
                    if (ws != null && ws.isOpen()) {
                        // nv-websocket is not multi-writer safe; share lock with sendTextMessage.
                        ws.sendText("{\"type\":\"ping\"}");
                    }
                }
            } catch (Throwable t) {
                elog("ping failed", t);
            }
            postWorker(this, 15000);
        }
    };


    private static void dlog(String msg) {
        if (BuildVars.LOGS_ENABLED) {
            Log.d(TAG, msg);
            FileLog.d(msg);
        }
    }

    private static void elog(String msg, Throwable tr) {
        if (BuildVars.LOGS_ENABLED) {
            if (tr != null) {
                Log.e(TAG, msg, tr);
            } else {
                Log.e(TAG, msg);
            }
        }
        if (tr != null) {
            FileLog.e(tr);
        } else {
            FileLog.e(msg);
        }
    }

    private OpenIMWebSocket() {}

    public void setListener(Listener listener) {
        this.listener = listener;
        if (listener == null) {
            return;
        }
        final Listener publishedListener = listener;
        final KgramConnectionPolicy.Phase current = phase;
        AndroidUtilities.runOnUIThread(() -> {
            if (this.listener != publishedListener) {
                return;
            }
            try {
                publishedListener.onConnectionPhase(current);
            } catch (Throwable t) {
                elog("phase listener", t);
            }
        });
    }

    /** Current socket lifecycle. {@link KgramConnectionPolicy.Phase#IDLE} until {@link #start}. */
    public KgramConnectionPolicy.Phase phase() {
        return phase;
    }

    /**
     * Publish a lifecycle change. Ignored when the socket is stopped, so a
     * late reconnect callback cannot overwrite {@link KgramConnectionPolicy.Phase#STOPPED}.
     */
    private void setPhase(KgramConnectionPolicy.Phase next) {
        if (next == null) {
            return;
        }
        synchronized (lock) {
            if (!running && next != KgramConnectionPolicy.Phase.STOPPED && next != KgramConnectionPolicy.Phase.IDLE) {
                return;
            }
            if (phase == next) {
                return;
            }
            phase = next;
        }
        final Listener l = listener;
        if (l == null) {
            return;
        }
        final KgramConnectionPolicy.Phase published = next;
        AndroidUtilities.runOnUIThread(() -> {
            try {
                l.onConnectionPhase(published);
            } catch (Throwable t) {
                elog("phase listener", t);
            }
        });
    }

    public void start(String userID, String imToken) {
        if (userID == null || userID.length() == 0 || imToken == null || imToken.length() == 0) {
            elog("start missing creds", null);
            return;
        }
        ensureWorker();
        synchronized (lock) {
            this.userID = userID;
            this.token = imToken;
            this.running = true;
            this.backoffMs = 1000;
        }
        setPhase(KgramConnectionPolicy.Phase.CONNECTING);
        cancelWorker(reconnectRunnable);
        postWorker(this::connectInternal, 0);
        dlog("start requested uid=" + userID);
    }

    public void stop() {
        generation.incrementAndGet();
        synchronized (lock) {
            running = false;
        }
        setPhase(KgramConnectionPolicy.Phase.STOPPED);
        failAllPending("websocket stopped");
        cancelWorker(reconnectRunnable);
        cancelWorker(pingRunnable);
        WebSocket prev;
        synchronized (lock) {
            prev = socket;
            socket = null;
        }
        if (prev != null) {
            try {
                prev.disconnect();
            } catch (Throwable ignore) {
            }
        }
        dlog("stopped");
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isConnected() {
        synchronized (lock) {
            return socket != null && socket.isOpen();
        }
    }

    /** Authenticated OpenIM userID for the current WS session, or null. */
    public String getUserID() {
        synchronized (lock) {
            return userID;
        }
    }

    private void ensureWorker() {
        synchronized (lock) {
            if (workerThread != null && workerThread.isAlive() && workerHandler != null) {
                return;
            }
            workerThread = new HandlerThread("kgram-ws-worker");
            workerThread.start();
            workerHandler = new Handler(workerThread.getLooper());
        }
    }

    private void postWorker(Runnable r, long delayMs) {
        ensureWorker();
        Handler h;
        synchronized (lock) {
            h = workerHandler;
        }
        if (h == null) {
            return;
        }
        if (delayMs <= 0) {
            h.post(r);
        } else {
            h.postDelayed(r, delayMs);
        }
    }

    private void cancelWorker(Runnable r) {
        Handler h;
        synchronized (lock) {
            h = workerHandler;
        }
        if (h != null) {
            h.removeCallbacks(r);
        }
    }


    /**
     * Official OpenIM client send: WS uplink reqIdentifier=1003 with MsgData.
     * Blocks until the matching ACK (same msgIncr) or timeout. Does not fall
     * back to HTTP admin send_msg. Seq is not in the ACK; wait for push 2001.
     */
    public SendResult sendTextMessage(String recvID, String senderNickname, String text,
                                      String clientMsgID) {
        return sendTextMessage(recvID, null, OpenIMProtoLite.SESSION_SINGLE, senderNickname, text, clientMsgID, DEFAULT_SEND_TIMEOUT_MS);
    }

    /** Group text send: sessionType=3 (ReadGroupChatType), groupID set, recvID empty. */
    public SendResult sendGroupTextMessage(String groupID, String senderNickname, String text,
                                           String clientMsgID) {
        return sendTextMessage("", groupID, OpenIMProtoLite.SESSION_GROUP, senderNickname, text, clientMsgID, DEFAULT_SEND_TIMEOUT_MS);
    }

    public SendResult sendTextMessage(String recvID, String senderNickname, String text,
                                      String clientMsgID, long timeoutMs) {
        return sendTextMessage(recvID, null, OpenIMProtoLite.SESSION_SINGLE, senderNickname, text, clientMsgID, timeoutMs);
    }

    public SendResult sendPictureMessage(String recvID, String senderNickname, String pictureContentJson,
                                         String clientMsgID) {
        return sendPictureMessage(recvID, null, OpenIMProtoLite.SESSION_SINGLE, senderNickname,
                pictureContentJson, clientMsgID, DEFAULT_SEND_TIMEOUT_MS, OpenIMProtoLite.CONTENT_PICTURE);
    }

    public SendResult sendGroupPictureMessage(String groupID, String senderNickname, String pictureContentJson,
                                              String clientMsgID) {
        return sendPictureMessage("", groupID, OpenIMProtoLite.SESSION_GROUP, senderNickname,
                pictureContentJson, clientMsgID, DEFAULT_SEND_TIMEOUT_MS, OpenIMProtoLite.CONTENT_PICTURE);
    }

    /** Voice / sound (contentType=103) for single or group; same 1003 uplink as pictures. */
    public SendResult sendVoiceMessage(String recvID, String groupID, int sessionType,
                                       String senderNickname, String soundContentJson,
                                       String clientMsgID, long timeoutMs) {
        return sendPictureMessage(recvID, groupID, sessionType, senderNickname, soundContentJson,
                clientMsgID, timeoutMs, OpenIMProtoLite.CONTENT_VOICE);
    }

    /** File (contentType=105) for single or group; same 1003 uplink as pictures / voice. */
    public SendResult sendFileMessage(String recvID, String groupID, int sessionType,
                                      String senderNickname, String fileContentJson,
                                      String clientMsgID, long timeoutMs) {
        return sendPictureMessage(recvID, groupID, sessionType, senderNickname, fileContentJson,
                clientMsgID, timeoutMs, OpenIMProtoLite.CONTENT_FILE);
    }

    public SendResult sendPictureMessage(String recvID, String groupID, int sessionType,
                                         String senderNickname, String pictureContentJson,
                                         String clientMsgID, long timeoutMs, int contentType) {
        final String uid;
        final WebSocket ws;
        synchronized (lock) {
            uid = userID;
            ws = socket;
        }
        if (uid == null || uid.length() == 0) {
            return new SendResult(-1, "websocket not started", null);
        }
        if (ws == null || !ws.isOpen()) {
            return new SendResult(-1, "websocket not connected", null);
        }
        boolean group = sessionType == OpenIMProtoLite.SESSION_GROUP || sessionType == OpenIMProtoLite.SESSION_WRITE_GROUP;
        if (group) {
            if (groupID == null || groupID.length() == 0 || pictureContentJson == null) {
                return new SendResult(1001, "groupID and picture are required", null);
            }
        } else if (recvID == null || recvID.length() == 0 || pictureContentJson == null) {
            return new SendResult(1001, "recvID and picture are required", null);
        }
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        final String msgIncr = Long.toString(msgIncrSeq.getAndIncrement());
        final String operationID = "kgram-send-pic-" + msgIncr;
        byte[] msgData = OpenIMProtoLite.encodeMediaMsgData(
                uid, recvID, groupID, clientMsgID, senderNickname,
                KgramServerConfig.PLATFORM_ANDROID, sessionType,
                contentType > 0 ? contentType : OpenIMProtoLite.CONTENT_PICTURE, pictureContentJson);
        String dataB64 = Base64.encodeToString(msgData, Base64.NO_WRAP);
        JSONObject frame = new JSONObject();
        try {
            frame.put("reqIdentifier", WS_SEND_MSG);
            frame.put("sendID", uid);
            frame.put("operationID", operationID);
            frame.put("msgIncr", msgIncr);
            frame.put("data", dataB64);
        } catch (Exception e) {
            return new SendResult(-1, "encode frame failed: " + e.getMessage(), null);
        }

        PendingSend pending = new PendingSend();
        pendingSends.put(msgIncr, pending);
        try {
            synchronized (lock) {
                if (socket != ws || !ws.isOpen()) {
                    pendingSends.remove(msgIncr);
                    return new SendResult(-1, "websocket not connected", null);
                }
                // OpenIM msggateway rejects business frames sent as WS text frames
                // ("not support text message type"); uplink must be a binary frame.
                ws.sendBinary(encodeUplinkFrame(frame));
            }
        } catch (Throwable t) {
            pendingSends.remove(msgIncr);
            return new SendResult(-1, "ws send failed: " + t.getMessage(), null);
        }
        long waitMs = timeoutMs > 0 ? timeoutMs : DEFAULT_SEND_TIMEOUT_MS;
        try {
            if (!pending.latch.await(waitMs, TimeUnit.MILLISECONDS)) {
                pendingSends.remove(msgIncr, pending);
                return new SendResult(-1, "send ack timeout", null);
            }
        } catch (InterruptedException e) {
            pendingSends.remove(msgIncr, pending);
            Thread.currentThread().interrupt();
            return new SendResult(-1, "send interrupted", null);
        }
        return new SendResult(pending.errCode, pending.errMsg, pending.data);
    }

    public SendResult sendTextMessage(String recvID, String groupID, int sessionType,
                                      String senderNickname, String text,
                                      String clientMsgID, long timeoutMs) {
        final String uid;
        final WebSocket ws;
        synchronized (lock) {
            uid = userID;
            ws = socket;
        }
        if (uid == null || uid.length() == 0) {
            return new SendResult(-1, "websocket not started", null);
        }
        if (ws == null || !ws.isOpen()) {
            return new SendResult(-1, "websocket not connected", null);
        }
        boolean group = sessionType == OpenIMProtoLite.SESSION_GROUP || sessionType == OpenIMProtoLite.SESSION_WRITE_GROUP;
        if (group) {
            if (groupID == null || groupID.length() == 0 || text == null) {
                return new SendResult(1001, "groupID and text are required", null);
            }
        } else if (recvID == null || recvID.length() == 0 || text == null) {
            return new SendResult(1001, "recvID and text are required", null);
        }
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        final String msgIncr = Long.toString(msgIncrSeq.getAndIncrement());
        final String operationID = "kgram-send-" + msgIncr;
        byte[] msgData = OpenIMProtoLite.encodeTextMsgData(
                uid, recvID, groupID, clientMsgID, senderNickname,
                KgramServerConfig.PLATFORM_ANDROID, sessionType, text);
        String dataB64 = Base64.encodeToString(msgData, Base64.NO_WRAP);
        JSONObject frame = new JSONObject();
        try {
            frame.put("reqIdentifier", WS_SEND_MSG);
            frame.put("sendID", uid);
            frame.put("operationID", operationID);
            frame.put("msgIncr", msgIncr);
            frame.put("data", dataB64);
        } catch (Exception e) {
            return new SendResult(-1, "encode frame failed: " + e.getMessage(), null);
        }

        PendingSend pending = new PendingSend();
        pendingSends.put(msgIncr, pending);
        try {
            synchronized (lock) {
                if (socket != ws || !ws.isOpen()) {
                    pendingSends.remove(msgIncr);
                    return new SendResult(-1, "websocket not connected", null);
                }
                // OpenIM msggateway rejects business frames sent as WS text frames
                // ("not support text message type"); uplink must be a binary frame.
                ws.sendBinary(encodeUplinkFrame(frame));
            }
        } catch (Throwable t) {
            pendingSends.remove(msgIncr);
            return new SendResult(-1, "ws send failed: " + t.getMessage(), null);
        }
        long waitMs = timeoutMs > 0 ? timeoutMs : DEFAULT_SEND_TIMEOUT_MS;
        try {
            if (!pending.latch.await(waitMs, TimeUnit.MILLISECONDS)) {
                pendingSends.remove(msgIncr, pending);
                return new SendResult(-1, "send ack timeout", null);
            }
        } catch (InterruptedException e) {
            pendingSends.remove(msgIncr, pending);
            Thread.currentThread().interrupt();
            return new SendResult(-1, "send interrupted", null);
        }
        return new SendResult(pending.errCode, pending.errMsg, pending.data);
    }

    /**
     * OpenIM msggateway (client_conn.go readMessage) only accepts WS binary
     * frames for business requests; a text frame is parsed only as
     * {"type":"ping"|"pong"} and anything else fails with
     * "not support text message type". The JS-style JSON envelope is therefore
     * sent as UTF-8 bytes in a binary frame. Ping stays a text frame.
     */
    static byte[] encodeUplinkFrame(JSONObject frame) {
        return frame.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void completePendingSend(String msgIncr, int errCode, String errMsg, JSONObject data) {
        if (msgIncr == null || msgIncr.length() == 0) {
            return;
        }
        PendingSend pending = pendingSends.remove(msgIncr);
        if (pending == null) {
            return;
        }
        pending.errCode = errCode;
        pending.errMsg = errMsg != null ? errMsg : "";
        pending.data = data;
        pending.latch.countDown();
    }

    private void failAllPending(String reason) {
        for (String key : pendingSends.keySet()) {
            PendingSend p = pendingSends.remove(key);
            if (p != null) {
                p.errCode = -1;
                p.errMsg = reason != null ? reason : "disconnected";
                p.latch.countDown();
            }
        }
    }

    private void connectInternal() {
        if (!running) {
            return;
        }
        setPhase(KgramConnectionPolicy.Phase.CONNECTING);
        final String uid;
        final String tok;
        synchronized (lock) {
            uid = userID;
            tok = token;
        }
        if (uid == null || tok == null) {
            return;
        }
        final int attempt = generation.incrementAndGet();
        WebSocket prev;
        synchronized (lock) {
            prev = socket;
            socket = null;
        }
        if (prev != null) {
            try {
                prev.disconnect();
            } catch (Throwable ignore) {
            }
        }
        try {
            String op = "kgram-" + UUID.randomUUID();
            // Token must not appear in the URL; the gateway reads it from headers
            // (or a post-connect auth frame). sendID / platform are not secrets.
            String url = KgramServerConfig.IM_WS
                    + "?sendID=" + enc(uid)
                    + "&platformID=" + KgramServerConfig.PLATFORM_ANDROID
                    + "&sdkType=js"
                    + "&isBackground=" + (isAppBackground() ? "true" : "false")
                    + "&isMsgResp=true"
                    + "&operationID=" + enc(op);
            dlog("connecting attempt=" + attempt + " bg=" + isAppBackground());
            WebSocket ws = new WebSocketFactory().setConnectionTimeout(12_000).createSocket(url);
            ws.addHeader("Authorization", "Bearer " + tok);
            ws.addHeader("token", tok);
            ws.addHeader("sendID", uid);
            ws.addListener(new WebSocketAdapter() {
                @Override
                public void onConnected(WebSocket websocket, Map<String, List<String>> headers) {
                    postWorker(() -> {
                        if (!isCurrent(websocket, attempt)) {
                            websocket.disconnect();
                            return;
                        }
                        dlog("connected");
                        backoffMs = 1000;
                        setPhase(KgramConnectionPolicy.Phase.CONNECTED);
                        cancelWorker(pingRunnable);
                        postWorker(pingRunnable, 5000);
                        Listener l = listener;
                        if (l != null) {
                            AndroidUtilities.runOnUIThread(l::onConnected);
                        }
                    }, 0);
                }

                @Override
                public void onTextMessage(WebSocket websocket, String text) {
                    handlePayload(websocket, attempt, text);
                }

                @Override
                public void onBinaryMessage(WebSocket websocket, byte[] binary) {
                    if (binary == null) {
                        return;
                    }
                    String text;
                    try {
                        if (binary.length >= 2 && (binary[0] & 0xff) == 0x1f && (binary[1] & 0xff) == 0x8b) {
                            java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(binary);
                            java.util.zip.GZIPInputStream gis = new java.util.zip.GZIPInputStream(bais);
                            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = gis.read(buf)) > 0) {
                                baos.write(buf, 0, n);
                            }
                            gis.close();
                            text = baos.toString("UTF-8");
                        } else {
                            text = new String(binary, StandardCharsets.UTF_8);
                        }
                    } catch (Exception e) {
                        elog("binary decode fail", e);
                        return;
                    }
                    handlePayload(websocket, attempt, text);
                }

                @Override
                public void onDisconnected(WebSocket websocket, WebSocketFrame serverCloseFrame,
                                           WebSocketFrame clientCloseFrame, boolean closedByServer) {
                    scheduleReconnect(websocket, attempt, "disconnected closedByServer=" + closedByServer);
                }

                @Override
                public void onConnectError(WebSocket websocket, WebSocketException exception) {
                    scheduleReconnect(websocket, attempt, "connectError " + exception);
                }

                @Override
                public void onError(WebSocket websocket, WebSocketException exception) {
                    elog("ws error " + exception, null);
                }
            });
            synchronized (lock) {
                socket = ws;
            }
            ws.connectAsynchronously();
        } catch (Throwable t) {
            elog("create failed", t);
            scheduleReconnect(null, attempt, "create failed");
        }
    }

    private void handlePayload(WebSocket websocket, int attempt, String text) {
        if (text == null) {
            return;
        }
        final String payload = text.trim();
        if (payload.length() == 0) {
            return;
        }
        // Decode on worker; deliver to UI for bridge inject.
        postWorker(() -> {
            if (!isCurrent(websocket, attempt)) {
                return;
            }
            try {
                JSONObject obj = new JSONObject(payload);
                if ("pong".equals(obj.optString("type"))) {
                    return;
                }
                if (!obj.has("reqIdentifier") && obj.optInt("errCode", 0) == 0 && !obj.has("data")) {
                    dlog("handshake ok");
                    return;
                }
                int reqId = obj.optInt("reqIdentifier", 0);
                if (reqId == WS_KICK && !KgramTokenPolicy.requiresReLogin(KgramTokenPolicy.ERR_TOKEN_KICKED)) {
                    elog("kicked ignored; auto re-login disabled, ws kept", null);
                    return;
                }
                if (reqId == WS_KICK) {
                    elog("kicked", null);
                    running = false;
                    KgramSessionExpiry.handleFromBackground(KgramTokenPolicy.ERR_TOKEN_KICKED);
                    return;
                }
                if (reqId == WS_SEND_MSG) {
                    String incr = obj.optString("msgIncr", "");
                    int errCode = obj.optInt("errCode", 0);
                    String errMsg = obj.optString("errMsg", "");
                    JSONObject ackData = null;
                    String dataB64Ack = obj.optString("data", null);
                    if (dataB64Ack != null && dataB64Ack.length() > 0) {
                        try {
                            byte[] rawAck = Base64.decode(dataB64Ack, Base64.DEFAULT);
                            OpenIMProtoLite.SendAck ack = OpenIMProtoLite.decodeSendMsgResp(rawAck);
                            ackData = new JSONObject();
                            if (ack.serverMsgID != null) ackData.put("serverMsgID", ack.serverMsgID);
                            if (ack.clientMsgID != null) ackData.put("clientMsgID", ack.clientMsgID);
                            if (ack.sendTime > 0) ackData.put("sendTime", ack.sendTime);
                        } catch (Throwable t) {
                            elog("send ack decode failed", t);
                        }
                    }
                    completePendingSend(incr, errCode, errMsg, ackData);
                    return;
                }
                int payloadErr = obj.optInt("errCode", 0);
                if (KgramTokenPolicy.isTokenAuthError(payloadErr)
                        && !KgramTokenPolicy.requiresReLogin(payloadErr)) {
                    elog("ws auth error errCode=" + payloadErr
                            + " ignored; auto re-login disabled, ws kept", null);
                } else if (KgramTokenPolicy.requiresReLogin(payloadErr)) {
                    elog("ws auth expired errCode=" + payloadErr, null);
                    running = false;
                    KgramSessionExpiry.handleFromBackground(payloadErr);
                    return;
                }
                if (reqId != WS_PUSH_MSG) {
                    return;
                }
                String dataB64 = obj.optString("data", null);
                if (dataB64 == null || dataB64.length() == 0) {
                    return;
                }
                byte[] raw = Base64.decode(dataB64, Base64.DEFAULT);
                OpenIMProtoLite.DecodedPush push = OpenIMProtoLite.decodePushMessages(raw);
                dlog("push msgs=" + push.messages.size() + " receipts=" + push.receipts.size());
                // Stay on worker — bridge prepares off-UI and only hops for TG model/notify.
                Listener l = listener;
                if (l != null) {
                    l.onPushMessages(push);
                }
            } catch (Throwable t) {
                elog("payload handle failed", t);
            }
        }, 0);
    }

    private void scheduleReconnect(WebSocket websocket, int attempt, String reason) {
        postWorker(() -> {
            if (!running || generation.get() != attempt) {
                return;
            }
            dlog("reconnect: " + reason);
            setPhase(KgramConnectionPolicy.Phase.RECONNECTING);
            failAllPending("websocket " + reason);
            cancelWorker(pingRunnable);
            Listener l = listener;
            if (l != null) {
                AndroidUtilities.runOnUIThread(() -> l.onDisconnected(reason));
            }
            int delay = backoffMs;
            backoffMs = Math.min(30_000, Math.max(1000, backoffMs * 2));
            cancelWorker(reconnectRunnable);
            postWorker(reconnectRunnable, delay);
        }, 0);
    }

    private boolean isCurrent(WebSocket ws, int attempt) {
        synchronized (lock) {
            return running && socket == ws && generation.get() == attempt;
        }
    }

    private static boolean isAppBackground() {
        try {
            return !org.telegram.ui.Components.ForegroundDetector.getInstance().isForeground();
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }
}
