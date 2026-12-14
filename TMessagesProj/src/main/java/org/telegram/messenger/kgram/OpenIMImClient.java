package org.telegram.messenger.kgram;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * OpenIM / kgram-gateway REST helpers: conversations, friends, history, send.
 * Privileged OpenIM admin APIs are never called from the client.
 */
public final class OpenIMImClient {
    private OpenIMImClient() {}

    private static final int ERR_ALREADY_FRIENDS = KgramSendPolicy.ERR_ALREADY_FRIENDS;
    private static final int ERR_NOT_PEERS_FRIEND = KgramSendPolicy.ERR_NOT_PEERS_FRIEND;
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(4);

    public interface Callback<T> {
        void onDone(ApiResult<T> result);
    }

    public static final class ApiResult<T> {
        public final int errCode;
        public final String errMsg;
        public final String errDlt;
        public final T data;
        public final String raw;

        public ApiResult(int errCode, String errMsg, String errDlt, T data, String raw) {
            this.errCode = errCode;
            this.errMsg = errMsg;
            this.errDlt = errDlt;
            this.data = data;
            this.raw = raw;
        }

        public boolean ok() {
            return errCode == 0;
        }
    }

    public static final class Conversation {
        public String conversationID;
        public String userID;
        public String groupID;
        /** OpenIM conversationType / sessionType: 1 single, 3 group. */
        public int sessionType;
        public String showName;
        public String faceURL;
        public String latestMsgContent;
        public long latestMsgSendTime;
        public long latestMsgSeq;
        public String latestMsgSendID;
        public int unreadCount;
        /** Own hasReadSeq for this conversation when returned by seq APIs. */
        public long hasReadSeq;
        public long maxSeq;

        public boolean isGroup() {
            return sessionType == OpenIMProtoLite.SESSION_GROUP
                    || sessionType == OpenIMProtoLite.SESSION_WRITE_GROUP
                    || (groupID != null && groupID.length() > 0)
                    || OpenIMProtoLite.isGroupConversationID(conversationID);
        }
    }

    public static final class GroupInfo {
        public String groupID;
        public String groupName;
        public String faceURL;
        public String ownerUserID;
        public int memberCount;
        public int groupType;
    }

    /** hasReadSeq + maxSeq for one conversation. */
    public static final class SeqInfo {
        public String conversationID;
        public long maxSeq;
        public long hasReadSeq;
        public long maxSeqTime;
    }

    /** Result of OpenIM /friend/is_friend. */
    public static final class FriendCheck {
        public boolean inUser1Friends;
        public boolean inUser2Friends;

        public boolean mutual() {
            return KgramSendPolicy.isMutualFriendship(inUser1Friends, inUser2Friends);
        }
    }

    public static final class Friend {
        public String userID;
        public String nickname;
        public String faceURL;
        public String remark;
    }

    public static final class ChatMessage {
        public String clientMsgID;
        public String serverMsgID;
        public String sendID;
        public String recvID;
        public String senderNickname;
        public String text;
        public long sendTime;
        public int contentType;
        public long seq;
        /** OpenIM picture URL (contentType=102); null for text. */
        public String pictureUrl;
        public int pictureWidth;
        public int pictureHeight;
        /** Raw PictureElem / SoundElem / content JSON when non-text. */
        public String contentJson;
        /** OpenIM voice URL (contentType=103); null otherwise. */
        public String voiceUrl;
        /** Voice duration in seconds. */
        public long voiceDurationSec;
        public long voiceSize;
        public String voiceType;
        /** OpenIM file URL (contentType=105); null otherwise. */
        public String fileUrl;
        public String fileName;
        public long fileSize;
        public String fileType;
    }

    /** pull_msg_by_seq window + pagination metadata (skip non-text holes). */
    public static final class HistoryPage {
        public final List<ChatMessage> messages = new ArrayList<>();
        public long maxSeq;
        /** Inclusive begin of the oldest window touched in this request. */
        public long begin;
        /** Inclusive end of the newest window touched in this request. */
        public long end;
        public Boolean serverIsEnd;
        public long heldMaxSeq;
        public long heldMinSeq;
    }

    public static final class UserInfo {
        public String userID;
        public String nickname;
        public String faceURL;
    }

    public static String singleConversationID(String a, String b) {
        List<String> ids = new ArrayList<>();
        ids.add(a);
        ids.add(b);
        Collections.sort(ids);
        return "si_" + ids.get(0) + "_" + ids.get(1);
    }

    public static void getConversationsAsync(String ownerUserID, String imToken, Callback<List<Conversation>> cb) {
        EXEC.execute(() -> {
            try {
                // Prefer sorted conversation list (same data Dialogs pull-to-refresh should hit).
                ApiResult<List<Conversation>> sorted = getSortedConversations(ownerUserID, imToken);
                if (sorted.ok() && sorted.data != null) {
                    cb.onDone(sorted);
                    return;
                }
                cb.onDone(getConversations(ownerUserID, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void getFriendsAsync(String userID, String imToken, Callback<List<Friend>> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(getFriends(userID, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void searchHistoryAsync(String sendID, String recvID, String imToken, Callback<HistoryPage> cb) {
        searchHistoryAsync(sendID, recvID, imToken, 0, 100, cb);
    }

    /**
     * @param beforeSeq exclusive upper bound (OpenIM seq). 0 = latest window ending at maxSeq.
     * @param limit max text messages to gather (may span multiple seq windows).
     */
    public static void searchHistoryAsync(String sendID, String recvID, String imToken, long beforeSeq, int limit,
                                          Callback<HistoryPage> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(searchHistory(sendID, recvID, imToken, beforeSeq, limit));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void pullHistoryRangeAsync(String sendID, String recvID, String imToken,
                                             long begin, long end, Callback<HistoryPage> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(pullHistoryRange(sendID, recvID, imToken, begin, end));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void sendTextAsync(String imToken, String recvID, String senderNickname, String text, String clientMsgID, Callback<JSONObject> cb) {
        sendTextAsync(imToken, null, recvID, senderNickname, text, clientMsgID, cb);
    }

    public static void sendTextAsync(String imToken, String sendID, String recvID, String senderNickname, String text, String clientMsgID, Callback<JSONObject> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(sendText(imToken, sendID, recvID, senderNickname, text, clientMsgID));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void sendTextAsync(String imToken, String recvID, String senderNickname, String text, Callback<JSONObject> cb) {
        sendTextAsync(imToken, null, recvID, senderNickname, text, null, cb);
    }

    /** Official friend request as the token subject. Does not force-add the peer. */
    public static void requestFriendAsync(String toUserID, String imToken, Callback<Boolean> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(requestFriend(toUserID, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", false, null));
            }
        });
    }

    /** Official mutual-friend check via /friend/is_friend (user token). */
    public static void isFriendAsync(String userID1, String userID2, String imToken, Callback<FriendCheck> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(isFriend(userID1, userID2, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void getUsersInfoAsync(List<String> userIDs, String imToken, Callback<List<UserInfo>> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(getUsersInfo(userIDs, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void getHasReadAndMaxSeqAsync(String ownerUserID, List<String> conversationIDs, String imToken,
                                               Callback<Map<String, SeqInfo>> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(getHasReadAndMaxSeq(ownerUserID, conversationIDs, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void markConversationAsReadAsync(String userID, String conversationID, long hasReadSeq, String imToken,
                                                   Callback<Boolean> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(markConversationAsRead(userID, conversationID, hasReadSeq, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", false, null));
            }
        });
    }

    /** Peer hasReadSeq for a single chat (query peer's own read cursor). */
    public static void getPeerHasReadSeqAsync(String peerUserID, String conversationID, String imToken,
                                             Callback<Long> cb) {
        EXEC.execute(() -> {
            try {
                ApiResult<Map<String, SeqInfo>> res = getPeerHasReadViaGateway(peerUserID, conversationID, imToken);
                long has = 0;
                if (res != null && res.ok() && res.data != null && res.data.containsKey(conversationID)) {
                    has = res.data.get(conversationID).hasReadSeq;
                }
                int code = res == null ? -1 : res.errCode;
                String msg = res == null ? "null" : res.errMsg;
                String dlt = res == null ? "" : res.errDlt;
                String raw = res == null ? null : res.raw;
                cb.onDone(new ApiResult<>(code, msg, dlt, has, raw));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", 0L, null));
            }
        });
    }

    public static ApiResult<List<Conversation>> getSortedConversations(String ownerUserID, String imToken) throws Exception {
        JSONObject pagination = new JSONObject();
        pagination.put("pageNumber", 1);
        pagination.put("showNumber", 200);
        JSONObject body = new JSONObject();
        body.put("userID", ownerUserID);
        body.put("pagination", pagination);
        Raw raw = post(KgramServerConfig.IM_API + "/conversation/get_sorted_conversation_list", body, imToken);
        if (raw.errCode != 0) {
            // Some deployments only expose get_all_conversations.
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        List<Conversation> list = parseConversationArray(raw, ownerUserID);
        return new ApiResult<>(0, "", "", list, raw.raw);
    }

    private static void applyLatestMsg(Conversation c, JSONObject lm) {
        if (c == null || lm == null) {
            return;
        }
        int ct = lm.optInt("contentType", OpenIMProtoLite.CONTENT_TEXT);
        if (KgramMediaPolicy.isVoice(ct)) {
            c.latestMsgContent = KgramMediaPolicy.VOICE_PLACEHOLDER;
        } else if (KgramMediaPolicy.isPicture(ct)) {
            c.latestMsgContent = KgramMediaPolicy.PICTURE_PLACEHOLDER;
        } else if (KgramMediaPolicy.isFile(ct)) {
            c.latestMsgContent = KgramMediaPolicy.FILE_PLACEHOLDER;
        } else {
            String extracted = extractText(lm);
            if (KgramMediaPolicy.looksLikeVoiceJson(extracted)) {
                c.latestMsgContent = KgramMediaPolicy.VOICE_PLACEHOLDER;
            } else if (KgramMediaPolicy.looksLikePictureJson(extracted)) {
                c.latestMsgContent = KgramMediaPolicy.PICTURE_PLACEHOLDER;
            } else if (KgramMediaPolicy.looksLikeFileJson(extracted)) {
                c.latestMsgContent = KgramMediaPolicy.FILE_PLACEHOLDER;
            } else {
                c.latestMsgContent = extracted;
            }
        }
        if (c.latestMsgSendTime <= 0) {
            c.latestMsgSendTime = lm.optLong("sendTime");
        }
        if (c.latestMsgSeq <= 0) {
            c.latestMsgSeq = lm.optLong("seq");
        }
        if (c.latestMsgSendID == null || c.latestMsgSendID.length() == 0) {
            c.latestMsgSendID = lm.optString("sendID");
        }
    }


    private static void fillConversationIdentity(Conversation c, String ownerUserID) {
        if (c == null) {
            return;
        }
        if (c.sessionType <= 0 && c.conversationID != null) {
            c.sessionType = OpenIMProtoLite.sessionTypeForConversationID(c.conversationID);
        }
        if ((c.groupID == null || c.groupID.length() == 0) && c.conversationID != null) {
            c.groupID = OpenIMProtoLite.groupIDFromConversationID(c.conversationID);
        }
        if (c.isGroup()) {
            if (c.sessionType <= 0) {
                c.sessionType = OpenIMProtoLite.SESSION_GROUP;
            }
            if ((c.showName == null || c.showName.length() == 0) && c.groupID != null) {
                c.showName = c.groupID;
            }
            return;
        }
        if ((c.userID == null || c.userID.length() == 0) && c.conversationID != null && c.conversationID.startsWith("si_")) {
            String rest = c.conversationID.substring(3);
            int idx = rest.indexOf('_');
            if (idx > 0 && idx < rest.length() - 1) {
                String a = rest.substring(0, idx);
                String b = rest.substring(idx + 1);
                if (a.equals(ownerUserID)) {
                    c.userID = b;
                } else if (b.equals(ownerUserID)) {
                    c.userID = a;
                } else {
                    c.userID = b;
                }
            }
        }
        if (c.showName == null || c.showName.length() == 0) {
            c.showName = c.userID;
        }
    }

    private static List<Conversation> parseConversationArray(Raw raw, String ownerUserID) throws Exception {
        List<Conversation> list = new ArrayList<>();
        if (raw == null || raw.data == null) {
            return list;
        }
        JSONArray arr = raw.data.optJSONArray("conversations");
        if (arr == null) {
            arr = raw.data.optJSONArray("conversationElems");
        }
        if (arr == null) {
            Object v = raw.data.opt("value");
            if (v instanceof JSONArray) {
                arr = (JSONArray) v;
            }
        }
        if (arr == null) {
            return list;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Conversation c = new Conversation();
            c.conversationID = o.optString("conversationID");
            c.userID = o.optString("userID");
            c.showName = o.optString("showName");
            c.faceURL = KgramObjectUrlPolicy.rewrite(o.optString("faceURL"));
            c.unreadCount = o.optInt("unreadCount");
            c.latestMsgSendTime = o.optLong("latestMsgSendTime");
            c.latestMsgSeq = o.optLong("maxSeq");
            Object latest = o.opt("latestMsg");
            if (latest instanceof JSONObject) {
                applyLatestMsg(c, (JSONObject) latest);
            } else if (latest instanceof String) {
                String s = (String) latest;
                if (s.startsWith("{")) {
                    try {
                        applyLatestMsg(c, new JSONObject(s));
                    } catch (Exception ignore) {
                        c.latestMsgContent = s;
                    }
                } else {
                    c.latestMsgContent = s;
                }
            }
            c.sessionType = o.optInt("conversationType", o.optInt("sessionType", 0));
            c.groupID = o.optString("groupID", "");
            fillConversationIdentity(c, ownerUserID);
            list.add(c);
        }
        return list;
    }

    public static ApiResult<List<Conversation>> getConversations(String ownerUserID, String imToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("ownerUserID", ownerUserID);
        Raw raw = post(KgramServerConfig.IM_API + "/conversation/get_all_conversations", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        List<Conversation> list = new ArrayList<>();
        if (raw.data != null) {
            JSONArray arr = raw.data.optJSONArray("conversations");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Conversation c = new Conversation();
                    c.conversationID = o.optString("conversationID");
                    c.userID = o.optString("userID");
                    c.showName = o.optString("showName");
                    c.faceURL = KgramObjectUrlPolicy.rewrite(o.optString("faceURL"));
                    c.unreadCount = o.optInt("unreadCount");
                    c.latestMsgSendTime = o.optLong("latestMsgSendTime");
                    if (c.latestMsgSendTime <= 0) {
                        c.latestMsgSendTime = o.optLong("latestMsgSendTime", 0);
                    }
                    Object latest = o.opt("latestMsg");
                    if (latest instanceof JSONObject) {
                        JSONObject lm = (JSONObject) latest;
                        applyLatestMsg(c, lm);
                    } else if (latest instanceof String) {
                        String s = (String) latest;
                        if (s.startsWith("{")) {
                            try {
                                applyLatestMsg(c, new JSONObject(s));
                            } catch (Exception ignore) {
                                c.latestMsgContent = s;
                            }
                        } else {
                            c.latestMsgContent = s;
                        }
                    }
                    if (c.latestMsgSeq <= 0) {
                        c.latestMsgSeq = o.optLong("maxSeq");
                    }
                    c.sessionType = o.optInt("conversationType", o.optInt("sessionType", 0));
                    c.groupID = o.optString("groupID", "");
                    fillConversationIdentity(c, ownerUserID);
                    list.add(c);
                }
            }
        }
        return new ApiResult<>(0, "", "", list, raw.raw);
    }

    public static ApiResult<List<Friend>> getFriends(String userID, String imToken) throws Exception {
        JSONObject pagination = new JSONObject();
        pagination.put("pageNumber", 1);
        pagination.put("showNumber", 200);
        JSONObject body = new JSONObject();
        body.put("userID", userID);
        body.put("pagination", pagination);
        Raw raw = post(KgramServerConfig.IM_API + "/friend/get_friend_list", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        List<Friend> list = new ArrayList<>();
        if (raw.data != null) {
            JSONArray arr = raw.data.optJSONArray("friendsInfo");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Friend f = new Friend();
                    f.remark = o.optString("remark");
                    JSONObject fu = o.optJSONObject("friendUser");
                    if (fu != null) {
                        f.userID = fu.optString("userID");
                        f.nickname = fu.optString("nickname");
                        f.faceURL = KgramObjectUrlPolicy.rewrite(fu.optString("faceURL"));
                    }
                    list.add(f);
                }
            }
        }
        return new ApiResult<>(0, "", "", list, raw.raw);
    }

    public static ApiResult<HistoryPage> searchHistory(String sendID, String recvID, String imToken) throws Exception {
        return searchHistory(sendID, recvID, imToken, 0, 100);
    }

    /**
     * Pull conversation history by seq.
     * beforeSeq==0 → latest window ending at server maxSeq.
     * beforeSeq>0 → older page with end = beforeSeq-1.
     * <p>
     * Within one request, walks older seq windows and aggregates text rows until {@code lim}
     * messages are gathered or seq&lt;=1 is reached. Filtered empty/short windows must not
     * look like end-of-history to the UI.
     */
    public static ApiResult<HistoryPage> searchHistory(String sendID, String recvID, String imToken,
                                                       long beforeSeq, int limit) throws Exception {
        return searchHistoryByConversation(sendID, singleConversationID(sendID, recvID), imToken, beforeSeq, limit);
    }

    public static void searchHistoryByConversationAsync(String ownerUserID, String conversationID, String imToken,
                                                        long beforeSeq, int limit, Callback<HistoryPage> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(searchHistoryByConversation(ownerUserID, conversationID, imToken, beforeSeq, limit));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static ApiResult<HistoryPage> searchHistoryByConversation(String ownerUserID, String convID, String imToken,
                                                                     long beforeSeq, int limit) throws Exception {
        if (convID == null || convID.length() == 0) {
            return new ApiResult<>(1001, "conversationID required", "", null, null);
        }
        int lim = Math.max(1, Math.min(limit <= 0 ? 100 : limit, KgramHistoryPolicy.MAX_PULL_NUM));
        JSONArray conversationIDs = new JSONArray();
        conversationIDs.put(convID);
        JSONObject seqBody = new JSONObject();
        seqBody.put("userID", ownerUserID);
        seqBody.put("conversationIDs", conversationIDs);
        Raw seqRaw = post(KgramServerConfig.IM_API + "/msg/get_conversations_has_read_and_max_seq", seqBody, imToken);
        if (seqRaw.errCode != 0) {
            return new ApiResult<>(seqRaw.errCode, seqRaw.errMsg, seqRaw.errDlt, null, seqRaw.raw);
        }
        long maxSeq = 0;
        if (seqRaw.data != null) {
            JSONObject seqs = seqRaw.data.optJSONObject("seqs");
            if (seqs != null) {
                JSONObject info = seqs.optJSONObject(convID);
                if (info != null) {
                    maxSeq = info.optLong("maxSeq");
                }
            }
        }
        HistoryPage out = new HistoryPage();
        out.maxSeq = maxSeq;
        if (maxSeq <= 0) {
            out.begin = 1;
            out.end = 0;
            out.serverIsEnd = true;
            return new ApiResult<>(0, "", "", out, seqRaw.raw);
        }
        long endSeq;
        if (beforeSeq > 0) {
            endSeq = Math.min(maxSeq, beforeSeq - 1);
        } else {
            endSeq = maxSeq;
        }
        if (endSeq < 1) {
            out.begin = 1;
            out.end = 0;
            out.serverIsEnd = true;
            return new ApiResult<>(0, "", "", out, seqRaw.raw);
        }

        out.end = endSeq;
        String lastRaw = seqRaw.raw;
        HashMap<Long, Boolean> seenSeq = new HashMap<>();
        final int maxWindows = Math.max(KgramHistoryPolicy.MAX_EMPTY_SKIP_PAGES * 4, 32);
        for (int win = 0; win < maxWindows && out.messages.size() < lim && endSeq >= 1; win++) {
            long begin = Math.max(1, endSeq - lim + 1);
            ApiResult<HistoryPage> one = pullHistoryRangeForConversation(convID, imToken, begin, endSeq, maxSeq);
            if (one.raw != null) {
                lastRaw = one.raw;
            }
            if (one.errCode != 0) {
                return one;
            }
            HistoryPage page = one.data != null ? one.data : new HistoryPage();
            out.begin = begin;
            out.maxSeq = Math.max(out.maxSeq, Math.max(page.maxSeq, maxSeq));
            if (page.serverIsEnd != null) {
                out.serverIsEnd = page.serverIsEnd;
            }
            for (ChatMessage m : page.messages) {
                if (m.seq > 0 && seenSeq.put(m.seq, Boolean.TRUE) != null) {
                    continue;
                }
                out.messages.add(m);
                if (m.seq > out.heldMaxSeq) {
                    out.heldMaxSeq = m.seq;
                }
                if (m.seq > 0 && (out.heldMinSeq == 0 || m.seq < out.heldMinSeq)) {
                    out.heldMinSeq = m.seq;
                }
                if (out.messages.size() >= lim) {
                    break;
                }
            }
            if (begin <= 1) {
                out.serverIsEnd = true;
                break;
            }
            endSeq = begin - 1;
            if (endSeq < 1) {
                out.begin = 1;
                out.serverIsEnd = true;
                break;
            }
        }
        // If still empty after the gather loop but not at seq 1, keep draining older
        // all-non-text windows so UI max_id does not get stuck on the same beforeSeq.
        int drain = 0;
        while (out.messages.isEmpty() && out.begin > 1 && drain < 200) {
            long endSeq2 = out.begin - 1;
            if (endSeq2 < 1) {
                out.begin = 1;
                out.serverIsEnd = true;
                break;
            }
            long begin2 = Math.max(1, endSeq2 - lim + 1);
            ApiResult<HistoryPage> one = pullHistoryRangeForConversation(convID, imToken, begin2, endSeq2, maxSeq);
            if (one.raw != null) {
                lastRaw = one.raw;
            }
            if (one.errCode != 0) {
                return one;
            }
            HistoryPage page = one.data != null ? one.data : new HistoryPage();
            out.begin = begin2;
            out.maxSeq = Math.max(out.maxSeq, Math.max(page.maxSeq, maxSeq));
            if (page.serverIsEnd != null) {
                out.serverIsEnd = page.serverIsEnd;
            }
            out.messages.addAll(page.messages);
            if (!page.messages.isEmpty()) {
                long heldMax = 0;
                long heldMin = 0;
                for (ChatMessage m : page.messages) {
                    if (m.seq > heldMax) heldMax = m.seq;
                    if (m.seq > 0 && (heldMin == 0 || m.seq < heldMin)) heldMin = m.seq;
                }
                out.heldMaxSeq = heldMax;
                out.heldMinSeq = heldMin;
                break;
            }
            if (begin2 <= 1) {
                out.begin = 1;
                out.serverIsEnd = true;
                break;
            }
            drain++;
        }
        if (out.begin <= 1) {
            out.serverIsEnd = true;
        }
        return new ApiResult<>(0, "", "", out, lastRaw);
    }

    public static ApiResult<HistoryPage> pullHistoryRange(String sendID, String recvID, String imToken,
                                                          long begin, long end) throws Exception {
        return pullHistoryRangeForConversation(singleConversationID(sendID, recvID), imToken, begin, end, 0L);
    }

    private static ApiResult<HistoryPage> pullHistoryRangeForConversation(String convID, String imToken,
                                                                          long begin, long end,
                                                                          long knownMaxSeq) throws Exception {
        HistoryPage page = new HistoryPage();
        page.begin = begin;
        page.end = end;
        page.maxSeq = knownMaxSeq;
        if (end < begin || end < 1) {
            page.serverIsEnd = begin <= 1;
            return new ApiResult<>(0, "", "", page, null);
        }
        if (convID == null || convID.length() == 0) {
            return new ApiResult<>(1001, "conversationID required", "", page, null);
        }
        long b = Math.max(1, begin);
        long e = end;
        int num = (int) Math.min(KgramHistoryPolicy.MAX_PULL_NUM, Math.max(1, e - b + 1));
        JSONObject range = new JSONObject();
        range.put("conversationID", convID);
        range.put("begin", b);
        range.put("end", e);
        range.put("num", num);
        JSONArray ranges = new JSONArray();
        ranges.put(range);
        JSONObject pullBody = new JSONObject();
        pullBody.put("userID", sendID);
        pullBody.put("seqRanges", ranges);
        Raw raw = post(KgramServerConfig.IM_API + "/msg/pull_msg_by_seq", pullBody, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        page.begin = b;
        page.end = e;
        long heldMax = 0;
        long heldMin = Long.MAX_VALUE;
        if (raw.data != null) {
            JSONObject msgsMap = raw.data.optJSONObject("msgs");
            if (msgsMap != null) {
                JSONObject bucket = msgsMap.optJSONObject(convID);
                if (bucket != null) {
                    if (bucket.has("isEnd")) {
                        page.serverIsEnd = bucket.optBoolean("isEnd");
                    } else if (bucket.has("IsEnd")) {
                        page.serverIsEnd = bucket.optBoolean("IsEnd");
                    }
                    JSONArray arr = bucket.optJSONArray("Msgs");
                    if (arr == null) {
                        arr = bucket.optJSONArray("msgs");
                    }
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            int contentType = o.optInt("contentType");
                            boolean picture = KgramMediaPolicy.isPicture(contentType);
                            boolean voice = KgramMediaPolicy.isVoice(contentType);
                            boolean file = KgramMediaPolicy.isFile(contentType);
                            if (contentType != OpenIMProtoLite.CONTENT_TEXT && !picture && !voice && !file) {
                                // Keep skipping other non-text for now (video…); holes still page.
                                continue;
                            }
                            ChatMessage m = new ChatMessage();
                            m.clientMsgID = o.optString("clientMsgID");
                            m.serverMsgID = o.optString("serverMsgID");
                            m.sendID = o.optString("sendID");
                            m.recvID = o.optString("recvID");
                            m.senderNickname = o.optString("senderNickname");
                            long rawSend = o.optLong("sendTime");
                            long rawCreate = o.optLong("createTime");
                            m.sendTime = KgramHistoryPolicy.normalizeSendTimeMs(rawSend, rawCreate);
                            if (m.sendTime <= 0) {
                                m.sendTime = System.currentTimeMillis();
                            }
                            m.contentType = contentType;
                            m.seq = o.optLong("seq");
                            if (voice) {
                                String rawContent = extractPullRawContent(o.opt("content"));
                                m.contentJson = rawContent;
                                KgramMediaPolicy.Voice v = KgramMediaPolicy.parseVoice(rawContent);
                                m.voiceUrl = v.url;
                                m.voiceDurationSec = v.durationSec;
                                m.voiceSize = v.dataSize;
                                m.voiceType = v.soundType;
                                m.text = KgramMediaPolicy.VOICE_PLACEHOLDER;
                            } else if (file) {
                                String rawContent = extractPullRawContent(o.opt("content"));
                                m.contentJson = rawContent;
                                KgramMediaPolicy.FileMsg f = KgramMediaPolicy.parseFile(rawContent);
                                m.fileUrl = f.url;
                                m.fileName = f.fileName;
                                m.fileSize = f.fileSize;
                                m.fileType = f.fileType;
                                m.text = KgramMediaPolicy.FILE_PLACEHOLDER;
                            } else if (picture) {
                                String rawContent = extractPullRawContent(o.opt("content"));
                                m.contentJson = rawContent;
                                KgramMediaPolicy.Picture pic = KgramMediaPolicy.parsePicture(rawContent);
                                if (!pic.ok() && KgramMediaPolicy.looksLikePictureJson(rawContent) == false) {
                                    // content may already be plain URL
                                    if (rawContent != null && (rawContent.startsWith("http://") || rawContent.startsWith("https://"))) {
                                        pic.url = KgramObjectUrlPolicy.rewrite(rawContent);
                                    }
                                }
                                m.pictureUrl = pic.bestUrl();
                                m.pictureWidth = pic.width;
                                m.pictureHeight = pic.height;
                                m.text = KgramMediaPolicy.PICTURE_PLACEHOLDER;
                                if (m.pictureUrl == null || m.pictureUrl.length() == 0) {
                                    // No usable URL — still keep placeholder so seq is not a hole.
                                    m.text = KgramMediaPolicy.PICTURE_PLACEHOLDER;
                                }
                            } else {
                                m.text = extractPullContent(o.opt("content"));
                            }
                            page.messages.add(m);
                            if (m.seq > heldMax) heldMax = m.seq;
                            if (m.seq > 0 && m.seq < heldMin) heldMin = m.seq;
                        }
                    }
                }
            }
        }
        page.heldMaxSeq = heldMax;
        page.heldMinSeq = heldMin == Long.MAX_VALUE ? 0 : heldMin;
        if (page.serverIsEnd == null && b <= 1 && page.messages.isEmpty()) {
            page.serverIsEnd = true;
        }
        return new ApiResult<>(0, "", "", page, raw.raw);
    }

    private static String extractPullContent(Object content) {
        if (content == null || content == JSONObject.NULL) {
            return "";
        }
        if (content instanceof JSONObject) {
            return ((JSONObject) content).optString("content", content.toString());
        }
        String s = String.valueOf(content);
        // pull_msg_by_seq often returns base64(JSON)
        try {
            byte[] decoded = Base64.decode(s, Base64.DEFAULT);
            String json = new String(decoded, StandardCharsets.UTF_8);
            if (json.startsWith("{")) {
                return new JSONObject(json).optString("content", json);
            }
            return json;
        } catch (Exception ignore) {
            return extractContentField(content);
        }
    }

    /** Decode pull content to raw JSON/string without preferring TextElem.content. */
    private static String extractPullRawContent(Object content) {
        if (content == null || content == JSONObject.NULL) {
            return "";
        }
        if (content instanceof JSONObject) {
            return content.toString();
        }
        String s = String.valueOf(content);
        try {
            byte[] decoded = Base64.decode(s, Base64.DEFAULT);
            String json = new String(decoded, StandardCharsets.UTF_8);
            if (json.startsWith("{") || json.startsWith("http")) {
                return json;
            }
            return json;
        } catch (Exception ignore) {
            return s;
        }
    }

    public static ApiResult<JSONObject> sendText(String imToken, String recvID, String senderNickname, String text) throws Exception {
        return sendText(imToken, null, recvID, senderNickname, text, null);
    }

    public static ApiResult<JSONObject> sendText(String imToken, String recvID, String senderNickname, String text, String clientMsgID) throws Exception {
        return sendText(imToken, null, recvID, senderNickname, text, clientMsgID);
    }

    /**
     * Send text via official OpenIM WSS uplink (reqIdentifier=1003).
     * Does not call admin {@code /msg/send_msg} or gateway HTTP {@code /v1/messages/send}.
     * {@code sendID} must be the logged-in user (token subject).
     */
    public static ApiResult<JSONObject> sendText(String imToken, String sendID, String recvID,
                                                 String senderNickname, String text, String clientMsgID) throws Exception {
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        if (sendID == null || sendID.length() == 0) {
            // Prefer the WS session user; bridge always passes sendID explicitly.
            sendID = "";
        }
        OpenIMWebSocket ws = OpenIMWebSocket.getInstance();
        // If the live WS session belongs to another user, restart it as sendID before sending
        // (c76fc756). Only when sendID is given: legacy callers pass null and reuse the session.
        restartWebSocketIfUserMismatch(ws, sendID);
        if (!ws.isConnected()) {
            if (sendID.length() == 0) {
                return new ApiResult<>(-1, "sendID required to start websocket", "", null, null);
            }
            ws.start(sendID, imToken);
            for (int i = 0; i < 50 && !ws.isConnected(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        OpenIMWebSocket.SendResult sr = ws.sendTextMessage(recvID, senderNickname, text, clientMsgID);
        JSONObject data = sr.data != null ? sr.data : new JSONObject();
        try {
            if (!data.has("clientMsgID") || data.optString("clientMsgID").length() == 0) {
                data.put("clientMsgID", clientMsgID);
            }
        } catch (Exception ignore) {
        }
        return new ApiResult<>(sr.errCode, sr.errMsg, "", data, data.toString());
    }

    /**
     * Ported from c76fc756 (feat/android-use-kgram-gateway): if the current WS session is
     * authenticated as a different user than {@code sendID}, stop it so the caller reconnects
     * as {@code sendID}. No-op when sendID is empty or no session user is known.
     */
    private static void restartWebSocketIfUserMismatch(OpenIMWebSocket ws, String sendID) {
        if (sendID == null || sendID.length() == 0) {
            return;
        }
        String wsUser = ws.getUserID();
        if (wsUser != null && wsUser.length() > 0 && !wsUser.equals(sendID)) {
            ws.stop();
        }
    }

    public static void sendGroupTextAsync(String imToken, String sendID, String groupID, String senderNickname,
                                          String text, String clientMsgID, Callback<JSONObject> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(sendGroupText(imToken, sendID, groupID, senderNickname, text, clientMsgID));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static ApiResult<JSONObject> sendGroupText(String imToken, String sendID, String groupID,
                                                      String senderNickname, String text, String clientMsgID) throws Exception {
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        if (sendID == null || sendID.length() == 0) {
            return new ApiResult<>(-1, "sendID required", "", null, null);
        }
        OpenIMWebSocket ws = OpenIMWebSocket.getInstance();
        restartWebSocketIfUserMismatch(ws, sendID);
        if (!ws.isConnected()) {
            ws.start(sendID, imToken);
            for (int i = 0; i < 50 && !ws.isConnected(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        OpenIMWebSocket.SendResult sr = ws.sendGroupTextMessage(groupID, senderNickname, text, clientMsgID);
        JSONObject data = sr.data != null ? sr.data : new JSONObject();
        try {
            if (!data.has("clientMsgID") || data.optString("clientMsgID").length() == 0) {
                data.put("clientMsgID", clientMsgID);
            }
        } catch (Exception ignore) {
        }
        return new ApiResult<>(sr.errCode, sr.errMsg, "", data, data.toString());
    }

    public static void sendPictureAsync(String imToken, String sendID, String recvID, String groupID,
                                        String senderNickname, String pictureContentJson,
                                        String clientMsgID, Callback<JSONObject> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(sendPicture(imToken, sendID, recvID, groupID, senderNickname, pictureContentJson, clientMsgID));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    /**
     * Send picture MsgData via official OpenIM WSS uplink (reqIdentifier=1003, contentType=102).
     * Does not call admin send_msg. Group when groupID non-empty (sessionType=3).
     */
    public static ApiResult<JSONObject> sendPicture(String imToken, String sendID, String recvID, String groupID,
                                                    String senderNickname, String pictureContentJson,
                                                    String clientMsgID) throws Exception {
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        if (sendID == null || sendID.length() == 0) {
            return new ApiResult<>(-1, "sendID required", "", null, null);
        }
        boolean group = groupID != null && groupID.length() > 0;
        if (!group && (recvID == null || recvID.length() == 0)) {
            return new ApiResult<>(1001, "recvID required", "", null, null);
        }
        if (pictureContentJson == null || pictureContentJson.length() == 0) {
            return new ApiResult<>(1001, "picture content required", "", null, null);
        }
        OpenIMWebSocket ws = OpenIMWebSocket.getInstance();
        restartWebSocketIfUserMismatch(ws, sendID);
        if (!ws.isConnected()) {
            ws.start(sendID, imToken);
            for (int i = 0; i < 50 && !ws.isConnected(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        OpenIMWebSocket.SendResult sr = group
                ? ws.sendGroupPictureMessage(groupID, senderNickname, pictureContentJson, clientMsgID)
                : ws.sendPictureMessage(recvID, senderNickname, pictureContentJson, clientMsgID);
        JSONObject data = sr.data != null ? sr.data : new JSONObject();
        try {
            if (!data.has("clientMsgID") || data.optString("clientMsgID").length() == 0) {
                data.put("clientMsgID", clientMsgID);
            }
        } catch (Exception ignore) {
        }
        return new ApiResult<>(sr.errCode, sr.errMsg, "", data, data.toString());
    }

    public static void sendVoiceAsync(String imToken, String sendID, String recvID, String groupID,
                                      String senderNickname, String soundContentJson,
                                      String clientMsgID, Callback<JSONObject> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(sendVoice(imToken, sendID, recvID, groupID, senderNickname, soundContentJson, clientMsgID));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    /**
     * Send voice MsgData via official OpenIM WSS uplink (reqIdentifier=1003, contentType=103).
     * Does not call admin send_msg. Group when groupID non-empty (sessionType=3).
     */
    public static ApiResult<JSONObject> sendVoice(String imToken, String sendID, String recvID, String groupID,
                                                  String senderNickname, String soundContentJson,
                                                  String clientMsgID) throws Exception {
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        if (sendID == null || sendID.length() == 0) {
            return new ApiResult<>(-1, "sendID required", "", null, null);
        }
        boolean group = groupID != null && groupID.length() > 0;
        if (!group && (recvID == null || recvID.length() == 0)) {
            return new ApiResult<>(1001, "recvID required", "", null, null);
        }
        if (soundContentJson == null || soundContentJson.length() == 0) {
            return new ApiResult<>(1001, "voice content required", "", null, null);
        }
        OpenIMWebSocket ws = OpenIMWebSocket.getInstance();
        restartWebSocketIfUserMismatch(ws, sendID);
        if (!ws.isConnected()) {
            ws.start(sendID, imToken);
            for (int i = 0; i < 50 && !ws.isConnected(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        OpenIMWebSocket.SendResult sr = ws.sendVoiceMessage(group ? "" : recvID, group ? groupID : null,
                group ? OpenIMProtoLite.SESSION_GROUP : OpenIMProtoLite.SESSION_SINGLE,
                senderNickname, soundContentJson, clientMsgID, 0);
        JSONObject data = sr.data != null ? sr.data : new JSONObject();
        try {
            if (!data.has("clientMsgID") || data.optString("clientMsgID").length() == 0) {
                data.put("clientMsgID", clientMsgID);
            }
        } catch (Exception ignore) {
        }
        return new ApiResult<>(sr.errCode, sr.errMsg, "", data, data.toString());
    }

    /**
     * Upload a voice file (Telegram voice notes are Ogg/Opus) to OpenIM object storage.
     * Same /object/* flow as pictures, with an audio content type.
     */
    public static ApiResult<String> uploadVoice(File file, String objectName, String contentType, String imToken) throws Exception {
        if (file == null || !file.exists() || file.length() <= 0) {
            return new ApiResult<>(-1, "missing file", "", null, null);
        }
        String name = objectName;
        if (name == null || name.length() == 0) {
            name = "chat/voice_" + System.currentTimeMillis() + ".ogg";
        }
        if (contentType == null || contentType.length() == 0) {
            contentType = "audio/ogg";
        }
        ApiResult<String> form = uploadViaFormData(file, name, contentType, imToken);
        if (form.ok() && form.data != null && form.data.length() > 0) {
            return form;
        }
        ApiResult<String> multi = uploadViaMultipart(file, name, contentType, imToken);
        if (multi.ok()) {
            return multi;
        }
        return form.errCode != 0 ? form : multi;
    }

    public static void uploadVoiceAsync(File file, String objectName, String contentType, String imToken, Callback<String> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(uploadVoice(file, objectName, contentType, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static void sendFileAsync(String imToken, String sendID, String recvID, String groupID,
                                     String senderNickname, String fileContentJson,
                                     String clientMsgID, Callback<JSONObject> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(sendFile(imToken, sendID, recvID, groupID, senderNickname, fileContentJson, clientMsgID));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    /**
     * Send file MsgData via official OpenIM WSS uplink (reqIdentifier=1003, contentType=105).
     * Does not call admin send_msg. Group when groupID non-empty (sessionType=3).
     */
    public static ApiResult<JSONObject> sendFile(String imToken, String sendID, String recvID, String groupID,
                                                 String senderNickname, String fileContentJson,
                                                 String clientMsgID) throws Exception {
        if (clientMsgID == null || clientMsgID.length() == 0) {
            clientMsgID = UUID.randomUUID().toString();
        }
        if (sendID == null || sendID.length() == 0) {
            return new ApiResult<>(-1, "sendID required", "", null, null);
        }
        boolean group = groupID != null && groupID.length() > 0;
        if (!group && (recvID == null || recvID.length() == 0)) {
            return new ApiResult<>(1001, "recvID required", "", null, null);
        }
        if (fileContentJson == null || fileContentJson.length() == 0) {
            return new ApiResult<>(1001, "file content required", "", null, null);
        }
        OpenIMWebSocket ws = OpenIMWebSocket.getInstance();
        restartWebSocketIfUserMismatch(ws, sendID);
        if (!ws.isConnected()) {
            ws.start(sendID, imToken);
            for (int i = 0; i < 50 && !ws.isConnected(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        OpenIMWebSocket.SendResult sr = ws.sendFileMessage(group ? "" : recvID, group ? groupID : null,
                group ? OpenIMProtoLite.SESSION_GROUP : OpenIMProtoLite.SESSION_SINGLE,
                senderNickname, fileContentJson, clientMsgID, 0);
        JSONObject data = sr.data != null ? sr.data : new JSONObject();
        try {
            if (!data.has("clientMsgID") || data.optString("clientMsgID").length() == 0) {
                data.put("clientMsgID", clientMsgID);
            }
        } catch (Exception ignore) {
        }
        return new ApiResult<>(sr.errCode, sr.errMsg, "", data, data.toString());
    }

    /**
     * Upload an arbitrary file to OpenIM object storage via the same /object/* form_data path
     * used by pictures and voice.
     */
    public static ApiResult<String> uploadFile(File file, String objectName, String contentType, String imToken) throws Exception {
        if (file == null || !file.exists() || file.length() <= 0) {
            return new ApiResult<>(-1, "missing file", "", null, null);
        }
        String name = objectName;
        if (name == null || name.length() == 0) {
            name = "chat/file_" + System.currentTimeMillis() + "_" + (file.getName() != null ? file.getName() : "bin");
        }
        if (contentType == null || contentType.length() == 0) {
            contentType = KgramMediaPolicy.mimeTypeForFileName(file.getName());
        }
        ApiResult<String> form = uploadViaFormData(file, name, contentType, imToken);
        if (form.ok() && form.data != null && form.data.length() > 0) {
            return form;
        }
        ApiResult<String> multi = uploadViaMultipart(file, name, contentType, imToken);
        if (multi.ok()) {
            return multi;
        }
        return form.errCode != 0 ? form : multi;
    }

    public static void uploadFileAsync(File file, String objectName, String contentType, String imToken, Callback<String> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(uploadFile(file, objectName, contentType, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }


    /**
     * Upload an image file to OpenIM object storage (MinIO via /object/*). Returns public URL.
     */
    public static ApiResult<String> uploadImage(File file, String objectName, String imToken) throws Exception {
        if (file == null || !file.exists() || file.length() <= 0) {
            return new ApiResult<>(-1, "missing file", "", null, null);
        }
        String name = objectName;
        if (name == null || name.length() == 0) {
            name = "chat/img_" + System.currentTimeMillis() + ".jpg";
        }
        String contentType = "image/jpeg";
        String lower = file.getName() != null ? file.getName().toLowerCase() : "";
        if (lower.endsWith(".png")) contentType = "image/png";
        else if (lower.endsWith(".webp")) contentType = "image/webp";
        else if (lower.endsWith(".gif")) contentType = "image/gif";
        ApiResult<String> form = uploadViaFormData(file, name, contentType, imToken);
        if (form.ok() && form.data != null && form.data.length() > 0) {
            return form;
        }
        ApiResult<String> multi = uploadViaMultipart(file, name, contentType, imToken);
        if (multi.ok()) {
            return multi;
        }
        return form.errCode != 0 ? form : multi;
    }

    public static void uploadImageAsync(File file, String objectName, String imToken, Callback<String> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(uploadImage(file, objectName, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    /**
     * Official friend request as the logged-in user (user token). Already-friends is success.
     * Does not import the current user onto the peer's friend list.
     */
    public static ApiResult<Boolean> requestFriend(String toUserID, String imToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("toUserID", toUserID);
        Raw raw = post(KgramServerConfig.GATEWAY_API + "/v1/friends/request", body, imToken);
        boolean ok = raw.errCode == 0 || raw.errCode == ERR_ALREADY_FRIENDS;
        return new ApiResult<>(ok ? 0 : raw.errCode, raw.errMsg, raw.errDlt, ok, raw.raw);
    }

    /**
     * Check whether userID1 and userID2 are on each other's friend lists.
     * Does not create a relationship and does not call import_friend.
     */
    public static ApiResult<FriendCheck> isFriend(String userID1, String userID2, String imToken) throws Exception {
        if (userID1 == null || userID1.length() == 0 || userID2 == null || userID2.length() == 0) {
            return new ApiResult<>(1001, "userID1 and userID2 required", "", null, null);
        }
        JSONObject body = new JSONObject();
        body.put("userID1", userID1);
        body.put("userID2", userID2);
        Raw raw = post(KgramServerConfig.IM_API + "/friend/is_friend", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        FriendCheck check = new FriendCheck();
        if (raw.data != null) {
            check.inUser1Friends = raw.data.optBoolean("inUser1Friends", false);
            check.inUser2Friends = raw.data.optBoolean("inUser2Friends", false);
        }
        return new ApiResult<>(0, "", "", check, raw.raw);
    }

    private static ApiResult<Map<String, SeqInfo>> getPeerHasReadViaGateway(String peerUserID, String conversationID, String imToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("peerUserID", peerUserID);
        body.put("conversationID", conversationID);
        Raw raw = post(KgramServerConfig.GATEWAY_API + "/v1/conversations/peer-read", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        Map<String, SeqInfo> map = new HashMap<>();
        if (raw.data != null) {
            JSONObject seqs = raw.data.optJSONObject("seqs");
            if (seqs != null) {
                JSONArray names = seqs.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String cid = names.getString(i);
                        JSONObject info = seqs.optJSONObject(cid);
                        if (info == null) continue;
                        SeqInfo s = new SeqInfo();
                        s.conversationID = cid;
                        s.maxSeq = info.optLong("maxSeq");
                        s.hasReadSeq = info.optLong("hasReadSeq");
                        s.maxSeqTime = info.optLong("maxSeqTime");
                        map.put(cid, s);
                    }
                }
            }
        }
        return new ApiResult<>(0, "", "", map, raw.raw);
    }

    public static ApiResult<List<UserInfo>> getUsersInfo(List<String> userIDs, String imToken) throws Exception {
        JSONArray arr = new JSONArray();
        for (String id : userIDs) {
            arr.put(id);
        }
        JSONObject body = new JSONObject();
        body.put("userIDs", arr);
        Raw raw = post(KgramServerConfig.IM_API + "/user/get_users_info", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        List<UserInfo> list = new ArrayList<>();
        if (raw.data != null) {
            JSONArray users = raw.data.optJSONArray("usersInfo");
            if (users != null) {
                for (int i = 0; i < users.length(); i++) {
                    JSONObject o = users.getJSONObject(i);
                    UserInfo u = new UserInfo();
                    u.userID = o.optString("userID");
                    u.nickname = o.optString("nickname");
                    u.faceURL = KgramObjectUrlPolicy.rewrite(o.optString("faceURL"));
                    list.add(u);
                }
            }
        }
        return new ApiResult<>(0, "", "", list, raw.raw);
    }

    public static ApiResult<Map<String, SeqInfo>> getHasReadAndMaxSeq(String ownerUserID, List<String> conversationIDs, String imToken) throws Exception {
        JSONArray arr = new JSONArray();
        if (conversationIDs != null) {
            for (String id : conversationIDs) {
                if (id != null && id.length() > 0) {
                    arr.put(id);
                }
            }
        }
        JSONObject body = new JSONObject();
        body.put("userID", ownerUserID);
        body.put("conversationIDs", arr);
        Raw raw = post(KgramServerConfig.IM_API + "/msg/get_conversations_has_read_and_max_seq", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        Map<String, SeqInfo> map = new HashMap<>();
        if (raw.data != null) {
            JSONObject seqs = raw.data.optJSONObject("seqs");
            if (seqs != null) {
                JSONArray names = seqs.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String cid = names.getString(i);
                        JSONObject info = seqs.optJSONObject(cid);
                        if (info == null) continue;
                        SeqInfo s = new SeqInfo();
                        s.conversationID = cid;
                        s.maxSeq = info.optLong("maxSeq");
                        s.hasReadSeq = info.optLong("hasReadSeq");
                        s.maxSeqTime = info.optLong("maxSeqTime");
                        map.put(cid, s);
                    }
                }
            }
        }
        return new ApiResult<>(0, "", "", map, raw.raw);
    }

    public static ApiResult<Boolean> markConversationAsRead(String userID, String conversationID, long hasReadSeq, String imToken) throws Exception {
        if (userID == null || conversationID == null || hasReadSeq <= 0) {
            return new ApiResult<>(-1, "bad args", "", false, null);
        }
        JSONObject body = new JSONObject();
        body.put("userID", userID);
        body.put("conversationID", conversationID);
        body.put("hasReadSeq", hasReadSeq);
        Raw raw = post(KgramServerConfig.IM_API + "/msg/mark_conversation_as_read", body, imToken);
        return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, raw.errCode == 0, raw.raw);
    }



    public static void createGroupAsync(String ownerUserID, String groupName, java.util.List<String> memberUserIDs,
                                        String imToken, Callback<GroupInfo> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(createGroup(ownerUserID, groupName, memberUserIDs, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static ApiResult<GroupInfo> createGroup(String ownerUserID, String groupName,
                                                   java.util.List<String> memberUserIDs, String imToken) throws Exception {
        JSONObject groupInfo = new JSONObject();
        groupInfo.put("groupName", groupName != null ? groupName : "Group");
        groupInfo.put("groupType", 2); // WorkingGroup → OpenIM stores as super group
        JSONArray members = new JSONArray();
        if (memberUserIDs != null) {
            for (String id : memberUserIDs) {
                if (id != null && id.length() > 0 && !id.equals(ownerUserID)) {
                    members.put(id);
                }
            }
        }
        JSONObject body = new JSONObject();
        body.put("ownerUserID", ownerUserID);
        body.put("groupInfo", groupInfo);
        body.put("memberUserIDs", members);
        body.put("adminUserIDs", new JSONArray());
        Raw raw = post(KgramServerConfig.IM_API + "/group/create_group", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        GroupInfo g = parseGroupInfo(raw.data != null ? raw.data.optJSONObject("groupInfo") : null);
        return new ApiResult<>(0, "", "", g, raw.raw);
    }

    public static void joinGroupAsync(String groupID, String reqMessage, String imToken, Callback<Boolean> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(joinGroup(groupID, reqMessage, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", false, null));
            }
        });
    }

    public static ApiResult<Boolean> joinGroup(String groupID, String reqMessage, String imToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("groupID", groupID);
        body.put("reqMessage", reqMessage != null ? reqMessage : "");
        body.put("joinSource", 3); // search/join
        Raw raw = post(KgramServerConfig.IM_API + "/group/join_group", body, imToken);
        return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, raw.errCode == 0, raw.raw);
    }

    public static void inviteToGroupAsync(String groupID, java.util.List<String> invitedUserIDs, String reason,
                                          String imToken, Callback<Boolean> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(inviteToGroup(groupID, invitedUserIDs, reason, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", false, null));
            }
        });
    }

    public static ApiResult<Boolean> inviteToGroup(String groupID, java.util.List<String> invitedUserIDs,
                                                   String reason, String imToken) throws Exception {
        JSONArray arr = new JSONArray();
        if (invitedUserIDs != null) {
            for (String id : invitedUserIDs) {
                if (id != null && id.length() > 0) arr.put(id);
            }
        }
        JSONObject body = new JSONObject();
        body.put("groupID", groupID);
        body.put("reason", reason != null ? reason : "");
        body.put("invitedUserIDs", arr);
        Raw raw = post(KgramServerConfig.IM_API + "/group/invite_user_to_group", body, imToken);
        return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, raw.errCode == 0, raw.raw);
    }

    public static void getJoinedGroupsAsync(String userID, String imToken, Callback<java.util.List<GroupInfo>> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(getJoinedGroups(userID, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    public static ApiResult<java.util.List<GroupInfo>> getJoinedGroups(String userID, String imToken) throws Exception {
        JSONObject pagination = new JSONObject();
        pagination.put("pageNumber", 1);
        pagination.put("showNumber", 100);
        JSONObject body = new JSONObject();
        body.put("fromUserID", userID);
        body.put("pagination", pagination);
        Raw raw = post(KgramServerConfig.IM_API + "/group/get_joined_group_list", body, imToken);
        if (raw.errCode != 0) {
            return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, null, raw.raw);
        }
        java.util.List<GroupInfo> list = new java.util.ArrayList<>();
        if (raw.data != null) {
            JSONArray arr = raw.data.optJSONArray("groups");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    GroupInfo g = parseGroupInfo(arr.optJSONObject(i));
                    if (g != null) list.add(g);
                }
            }
        }
        return new ApiResult<>(0, "", "", list, raw.raw);
    }

    private static GroupInfo parseGroupInfo(JSONObject o) {
        if (o == null) return null;
        GroupInfo g = new GroupInfo();
        g.groupID = o.optString("groupID");
        g.groupName = o.optString("groupName");
        g.faceURL = KgramObjectUrlPolicy.rewrite(o.optString("faceURL"));
        g.ownerUserID = o.optString("ownerUserID");
        g.memberCount = o.optInt("memberCount");
        g.groupType = o.optInt("groupType");
        if (g.groupID == null || g.groupID.length() == 0) return null;
        return g;
    }

    public static void updateUserInfoAsync(String userID, String nickname, String faceURL, String imToken,
                                           Callback<Boolean> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(updateUserInfo(userID, nickname, faceURL, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", false, null));
            }
        });
    }

    /** POST /user/update_user_info — nickname and/or faceURL (null keeps server value if omitted empty). */
    public static ApiResult<Boolean> updateUserInfo(String userID, String nickname, String faceURL, String imToken) throws Exception {
        JSONObject userInfo = new JSONObject();
        userInfo.put("userID", userID);
        if (nickname != null) {
            userInfo.put("nickname", nickname);
        }
        if (faceURL != null) {
            userInfo.put("faceURL", faceURL);
        }
        JSONObject body = new JSONObject();
        body.put("userInfo", userInfo);
        Raw raw = post(KgramServerConfig.IM_API + "/user/update_user_info", body, imToken);
        return new ApiResult<>(raw.errCode, raw.errMsg, raw.errDlt, raw.errCode == 0, raw.raw);
    }

    public static void uploadAvatarAsync(File file, String userID, String imToken, Callback<String> cb) {
        EXEC.execute(() -> {
            try {
                cb.onDone(uploadAvatar(file, userID, imToken));
            } catch (Exception e) {
                cb.onDone(new ApiResult<>(-1, e.getMessage(), "", null, null));
            }
        });
    }

    /**
     * Upload avatar via OpenIM object form-data API, returns public faceURL.
     * Falls back to single-part multipart if form-data is unavailable.
     */
    public static ApiResult<String> uploadAvatar(File file, String userID, String imToken) throws Exception {
        String name = (userID != null ? userID : "user") + "/avatar_" + System.currentTimeMillis() + ".jpg";
        return uploadImage(file, name, imToken);
    }

    private static ApiResult<String> uploadViaFormData(File file, String name, String contentType, String imToken) throws Exception {
        JSONObject body = new JSONObject();
        body.put("name", name);
        body.put("size", file.length());
        body.put("contentType", contentType);
        Raw init = post(KgramServerConfig.IM_API + "/object/initiate_form_data", body, imToken);
        if (init.errCode != 0 || init.data == null) {
            return new ApiResult<>(init.errCode, init.errMsg, init.errDlt, null, init.raw);
        }
        String id = init.data.optString("id");
        String uploadUrl = KgramObjectUrlPolicy.rewrite(init.data.optString("url"));
        String fileField = init.data.optString("file", "file");
        JSONObject formData = init.data.optJSONObject("formData");
        if (uploadUrl == null || uploadUrl.length() == 0) {
            return new ApiResult<>(-1, "no form upload url", init.errDlt, null, init.raw);
        }
        String boundary = "----kgram" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(uploadUrl).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            if (init.data.optJSONArray("header") != null) {
                // header is repeated KeyValues in proto; JSON often [{key,value}] or map — skip if unknown shape
            }
            OutputStream os = conn.getOutputStream();
            if (formData != null) {
                JSONArray keys = formData.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i++) {
                        String k = keys.getString(i);
                        String v = formData.optString(k);
                        writeFormField(os, boundary, k, v);
                    }
                }
            }
            writeFormFile(os, boundary, fileField, file.getName(), contentType, file);
            os.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String resp = is != null ? readAll(is) : "";
            boolean okCode = code >= 200 && code < 300;
            JSONArray successCodes = init.data.optJSONArray("successCodes");
            if (successCodes != null) {
                okCode = false;
                for (int i = 0; i < successCodes.length(); i++) {
                    if (successCodes.optInt(i) == code) {
                        okCode = true;
                        break;
                    }
                }
            }
            if (!okCode) {
                return new ApiResult<>(code, "form upload HTTP " + code, resp, null, resp);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
        JSONObject completeBody = new JSONObject();
        completeBody.put("id", id);
        Raw done = post(KgramServerConfig.IM_API + "/object/complete_form_data", completeBody, imToken);
        if (done.errCode != 0 || done.data == null) {
            return new ApiResult<>(done.errCode, done.errMsg, done.errDlt, null, done.raw);
        }
        String url = KgramObjectUrlPolicy.rewrite(done.data.optString("url"));
        return new ApiResult<>(0, "", "", url, done.raw);
    }

    private static ApiResult<String> uploadViaMultipart(File file, String name, String contentType, String imToken) throws Exception {
        byte[] bytes = readFileBytes(file);
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] dig = md.digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : dig) hex.append(String.format("%02x", b));
        String partMd5 = hex.toString(); // hex(md5(content)) for the single part
        // OpenIM initiate hash = md5(join(partMd5s, ","))
        MessageDigest md2 = MessageDigest.getInstance("MD5");
        byte[] dig2 = md2.digest(partMd5.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex2 = new StringBuilder();
        for (byte b : dig2) hex2.append(String.format("%02x", b));
        String hash = hex2.toString();
        long partSize = Math.max(bytes.length, 1);
        JSONObject initBody = new JSONObject();
        initBody.put("hash", hash);
        initBody.put("size", (long) bytes.length);
        initBody.put("partSize", partSize);
        initBody.put("maxParts", 1);
        initBody.put("cause", "avatar");
        initBody.put("name", name);
        initBody.put("contentType", contentType);
        Raw init = post(KgramServerConfig.IM_API + "/object/initiate_multipart_upload", initBody, imToken);
        if (init.errCode != 0 || init.data == null) {
            return new ApiResult<>(init.errCode, init.errMsg, init.errDlt, null, init.raw);
        }
        String existing = KgramObjectUrlPolicy.rewrite(init.data.optString("url"));
        JSONObject upload = init.data.optJSONObject("upload");
        if (upload == null) {
            return new ApiResult<>(0, "", "", existing, init.raw);
        }
        String uploadID = upload.optString("uploadID");
        // Prefer sign from initiate; else auth_sign
        String putUrl = null;
        JSONObject signObj = upload.optJSONObject("sign");
        if (signObj != null) {
            JSONArray signParts = signObj.optJSONArray("parts");
            if (signParts != null && signParts.length() > 0) {
                putUrl = signParts.getJSONObject(0).optString("url");
            }
            if (putUrl == null || putUrl.length() == 0) {
                putUrl = signObj.optString("url");
            }
        }
        if (putUrl == null || putUrl.length() == 0) {
            JSONObject signBody = new JSONObject();
            signBody.put("uploadID", uploadID);
            JSONArray partNums = new JSONArray();
            partNums.put(1);
            signBody.put("partNumbers", partNums);
            Raw sign = post(KgramServerConfig.IM_API + "/object/auth_sign", signBody, imToken);
            if (sign.errCode != 0 || sign.data == null) {
                return new ApiResult<>(sign.errCode, sign.errMsg, sign.errDlt, null, sign.raw);
            }
            JSONArray signParts = sign.data.optJSONArray("parts");
            if (signParts != null && signParts.length() > 0) {
                putUrl = signParts.getJSONObject(0).optString("url");
            }
            if (putUrl == null || putUrl.length() == 0) {
                putUrl = sign.data.optString("url");
            }
        }
        if (putUrl == null || putUrl.length() == 0) {
            return new ApiResult<>(-1, "no put url", "", null, init.raw);
        }
        putUrl = KgramObjectUrlPolicy.rewrite(putUrl);
        HttpURLConnection put = null;
        try {
            put = (HttpURLConnection) new URL(putUrl).openConnection();
            put.setConnectTimeout(20000);
            put.setReadTimeout(60000);
            put.setRequestMethod("PUT");
            put.setDoOutput(true);
            put.setRequestProperty("Content-Type", contentType);
            put.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = put.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            int code = put.getResponseCode();
            if (code < 200 || code >= 300) {
                InputStream es = put.getErrorStream();
                String err = es != null ? readAll(es) : "";
                return new ApiResult<>(code, "PUT part failed", err, null, err);
            }
        } finally {
            if (put != null) put.disconnect();
        }
        JSONObject complete = new JSONObject();
        complete.put("uploadID", uploadID);
        JSONArray partMd5s = new JSONArray();
        partMd5s.put(partMd5);
        complete.put("parts", partMd5s);
        complete.put("name", name);
        complete.put("contentType", contentType);
        complete.put("cause", "avatar");
        Raw done = post(KgramServerConfig.IM_API + "/object/complete_multipart_upload", complete, imToken);
        if (done.errCode != 0 || done.data == null) {
            return new ApiResult<>(done.errCode, done.errMsg, done.errDlt, null, done.raw);
        }
        return new ApiResult<>(0, "", "", KgramObjectUrlPolicy.rewrite(done.data.optString("url")), done.raw);
    }

    private static void writeFormField(OutputStream os, String boundary, String name, String value) throws Exception {
        String part = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + (value != null ? value : "") + "\r\n";
        os.write(part.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFormFile(OutputStream os, String boundary, String field, String filename,
                                      String contentType, File file) throws Exception {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        os.write(head.getBytes(StandardCharsets.UTF_8));
        FileInputStream fis = new FileInputStream(file);
        byte[] buf = new byte[8192];
        int n;
        while ((n = fis.read(buf)) > 0) {
            os.write(buf, 0, n);
        }
        fis.close();
        os.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] readFileBytes(File file) throws Exception {
        FileInputStream fis = new FileInputStream(file);
        byte[] buf = new byte[(int) file.length()];
        int off = 0;
        while (off < buf.length) {
            int n = fis.read(buf, off, buf.length - off);
            if (n < 0) break;
            off += n;
        }
        fis.close();
        return buf;
    }

    private static String extractText(JSONObject msg) {
        if (msg == null) {
            return "";
        }
        Object content = msg.opt("content");
        String t = extractContentField(content);
        if (t != null && t.length() > 0) {
            return t;
        }
        return msg.optString("content", "");
    }

    private static String extractContentField(Object content) {
        if (content == null || content == JSONObject.NULL) {
            return "";
        }
        if (content instanceof JSONObject) {
            return ((JSONObject) content).optString("content", content.toString());
        }
        String s = String.valueOf(content);
        if (s.startsWith("{")) {
            try {
                return new JSONObject(s).optString("content", s);
            } catch (Exception ignore) {
                return s;
            }
        }
        return s;
    }

    private static final class Raw {
        int errCode;
        String errMsg;
        String errDlt;
        JSONObject data;
        String raw;
    }

    private static Raw notifyIfAuthExpired(Raw raw) {
        if (raw != null) {
            KgramSessionExpiry.handleFromBackground(raw.errCode);
        }
        return raw;
    }

    private static Raw post(String urlStr, JSONObject body, String token) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("operationID", "kgram-" + UUID.randomUUID());
            if (token != null && token.length() > 0) {
                conn.setRequestProperty("token", token);
            }
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = conn.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            Raw raw = new Raw();
            if (is == null) {
                raw.errCode = code;
                raw.errMsg = "HTTP " + code;
                raw.errDlt = "";
                return notifyIfAuthExpired(raw);
            }
            raw.raw = readAll(is);
            JSONObject root = new JSONObject(raw.raw);
            raw.errCode = root.optInt("errCode", -1);
            raw.errMsg = root.optString("errMsg", "");
            raw.errDlt = root.optString("errDlt", "");
            if (root.has("data") && !root.isNull("data")) {
                Object d = root.get("data");
                if (d instanceof JSONObject) {
                    raw.data = (JSONObject) d;
                } else {
                    raw.data = new JSONObject();
                    raw.data.put("value", d);
                }
            }
            return notifyIfAuthExpired(raw);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream is) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            sb.append(line);
        }
        br.close();
        return sb.toString();
    }
}
