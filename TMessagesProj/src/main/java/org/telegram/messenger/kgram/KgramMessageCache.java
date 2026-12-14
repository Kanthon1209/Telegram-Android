package org.telegram.messenger.kgram;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Lightweight per-conversation recent-message cache so reopening a chat is not empty
 * while OpenIM history is still in flight. No polling — written on load/send/WS inject.
 */
public final class KgramMessageCache {
    private KgramMessageCache() {}

    private static final int MAX_PER_CONV = 300;
    private static final Object LOCK = new Object();

    private static File dir(Context ctx) {
        File d = new File(ctx.getApplicationContext().getFilesDir(), "kgram_msg_cache");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    private static File fileFor(Context ctx, String conversationID) {
        String safe = conversationID == null ? "unknown" : conversationID.replaceAll("[^a-zA-Z0-9_\\-]", "_");
        return new File(dir(ctx), safe + ".json");
    }

    public static void save(Context ctx, String conversationID, List<OpenIMImClient.ChatMessage> msgs) {
        if (ctx == null || conversationID == null || conversationID.length() == 0 || msgs == null || msgs.isEmpty()) {
            return;
        }
        try {
            ArrayList<OpenIMImClient.ChatMessage> sorted = new ArrayList<>(msgs);
            sorted.sort(Comparator.comparingLong(m -> m.seq > 0 ? m.seq : m.sendTime));
            int from = Math.max(0, sorted.size() - MAX_PER_CONV);
            JSONArray arr = new JSONArray();
            for (int i = from; i < sorted.size(); i++) {
                OpenIMImClient.ChatMessage m = sorted.get(i);
                if (m == null) continue;
                JSONObject o = new JSONObject();
                o.put("clientMsgID", nullToEmpty(m.clientMsgID));
                o.put("serverMsgID", nullToEmpty(m.serverMsgID));
                o.put("sendID", nullToEmpty(m.sendID));
                o.put("recvID", nullToEmpty(m.recvID));
                o.put("senderNickname", nullToEmpty(m.senderNickname));
                o.put("text", nullToEmpty(m.text));
                o.put("sendTime", m.sendTime);
                o.put("contentType", m.contentType);
                o.put("seq", m.seq);
                o.put("pictureUrl", nullToEmpty(m.pictureUrl));
                o.put("pictureWidth", m.pictureWidth);
                o.put("pictureHeight", m.pictureHeight);
                o.put("contentJson", nullToEmpty(m.contentJson));
                o.put("voiceUrl", nullToEmpty(m.voiceUrl));
                o.put("voiceDurationSec", m.voiceDurationSec);
                o.put("voiceSize", m.voiceSize);
                o.put("voiceType", nullToEmpty(m.voiceType));
                o.put("fileUrl", nullToEmpty(m.fileUrl));
                o.put("fileName", nullToEmpty(m.fileName));
                o.put("fileSize", m.fileSize);
                o.put("fileType", nullToEmpty(m.fileType));
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("conversationID", conversationID);
            root.put("updatedAt", System.currentTimeMillis());
            root.put("messages", arr);
            byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
            synchronized (LOCK) {
                File f = fileFor(ctx, conversationID);
                File tmp = new File(f.getAbsolutePath() + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
                    fos.write(bytes);
                    fos.flush();
                }
                if (!tmp.renameTo(f)) {
                    // fallback overwrite
                    try (FileOutputStream fos = new FileOutputStream(f, false)) {
                        fos.write(bytes);
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /**
     * Merge incoming messages into existing cache by shared identity
     * (clientMsgID / serverMsgID / seq) and persist. A seq=0 send-ACK row and
     * a later WS row with the same clientMsgID collapse to one record.
     */
    public static void mergeAndSave(Context ctx, String conversationID, List<OpenIMImClient.ChatMessage> incoming) {
        if (ctx == null || conversationID == null || incoming == null || incoming.isEmpty()) {
            return;
        }
        List<OpenIMImClient.ChatMessage> existing = load(ctx, conversationID);
        ArrayList<KgramReadDedupPolicy.IdentityMsg> all = new ArrayList<>();
        if (existing != null) {
            for (OpenIMImClient.ChatMessage m : existing) {
                all.add(toIdentity(m));
            }
        }
        for (OpenIMImClient.ChatMessage m : incoming) {
            all.add(toIdentity(m));
        }
        List<KgramReadDedupPolicy.IdentityMsg> merged = KgramReadDedupPolicy.mergeByIdentity(all);
        ArrayList<OpenIMImClient.ChatMessage> out = new ArrayList<>(merged.size());
        for (KgramReadDedupPolicy.IdentityMsg id : merged) {
            out.add(fromIdentity(id));
        }
        save(ctx, conversationID, out);
    }

    public static List<OpenIMImClient.ChatMessage> load(Context ctx, String conversationID) {
        if (ctx == null || conversationID == null || conversationID.length() == 0) {
            return Collections.emptyList();
        }
        try {
            byte[] bytes;
            synchronized (LOCK) {
                File f = fileFor(ctx, conversationID);
                if (!f.exists() || f.length() == 0) {
                    return Collections.emptyList();
                }
                bytes = new byte[(int) f.length()];
                try (FileInputStream fis = new FileInputStream(f)) {
                    int off = 0;
                    while (off < bytes.length) {
                        int n = fis.read(bytes, off, bytes.length - off);
                        if (n < 0) break;
                        off += n;
                    }
                }
            }
            JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONArray arr = root.optJSONArray("messages");
            if (arr == null || arr.length() == 0) {
                return Collections.emptyList();
            }
            ArrayList<OpenIMImClient.ChatMessage> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                OpenIMImClient.ChatMessage m = new OpenIMImClient.ChatMessage();
                m.clientMsgID = emptyToNull(o.optString("clientMsgID", null));
                m.serverMsgID = emptyToNull(o.optString("serverMsgID", null));
                m.sendID = emptyToNull(o.optString("sendID", null));
                m.recvID = emptyToNull(o.optString("recvID", null));
                m.senderNickname = emptyToNull(o.optString("senderNickname", null));
                m.text = o.optString("text", "");
                m.sendTime = o.optLong("sendTime", 0);
                m.contentType = o.optInt("contentType", OpenIMProtoLite.CONTENT_TEXT);
                m.seq = o.optLong("seq", 0);
                m.pictureUrl = emptyToNull(o.optString("pictureUrl", null));
                m.pictureWidth = o.optInt("pictureWidth", 0);
                m.pictureHeight = o.optInt("pictureHeight", 0);
                m.contentJson = emptyToNull(o.optString("contentJson", null));
                m.voiceUrl = emptyToNull(o.optString("voiceUrl", null));
                m.voiceDurationSec = o.optLong("voiceDurationSec", 0);
                m.voiceSize = o.optLong("voiceSize", 0);
                m.voiceType = emptyToNull(o.optString("voiceType", null));
                m.fileUrl = emptyToNull(o.optString("fileUrl", null));
                m.fileName = emptyToNull(o.optString("fileName", null));
                m.fileSize = o.optLong("fileSize", 0);
                m.fileType = emptyToNull(o.optString("fileType", null));
                out.add(m);
            }
            return out;
        } catch (Throwable t) {
            FileLog.e(t);
            return Collections.emptyList();
        }
    }

    private static KgramReadDedupPolicy.IdentityMsg toIdentity(OpenIMImClient.ChatMessage m) {
        if (m == null) {
            return null;
        }
        KgramReadDedupPolicy.IdentityMsg id = new KgramReadDedupPolicy.IdentityMsg();
        id.clientMsgID = m.clientMsgID;
        id.serverMsgID = m.serverMsgID;
        id.seq = m.seq;
        id.sendTime = m.sendTime;
        id.text = m.text;
        id.sendID = m.sendID;
        id.recvID = m.recvID;
        id.senderNickname = m.senderNickname;
        id.contentType = m.contentType;
        id.pictureUrl = m.pictureUrl;
        id.pictureWidth = m.pictureWidth;
        id.pictureHeight = m.pictureHeight;
        id.contentJson = m.contentJson;
        id.voiceUrl = m.voiceUrl;
        id.voiceDurationSec = m.voiceDurationSec;
        id.voiceSize = m.voiceSize;
        id.voiceType = m.voiceType;
        id.fileUrl = m.fileUrl;
        id.fileName = m.fileName;
        id.fileSize = m.fileSize;
        id.fileType = m.fileType;
        return id;
    }

    private static OpenIMImClient.ChatMessage fromIdentity(KgramReadDedupPolicy.IdentityMsg id) {
        OpenIMImClient.ChatMessage m = new OpenIMImClient.ChatMessage();
        if (id == null) {
            return m;
        }
        m.clientMsgID = id.clientMsgID;
        m.serverMsgID = id.serverMsgID;
        m.seq = id.seq;
        m.sendTime = id.sendTime;
        m.text = id.text != null ? id.text : "";
        m.sendID = id.sendID;
        m.recvID = id.recvID;
        m.senderNickname = id.senderNickname;
        m.contentType = id.contentType != 0 ? id.contentType : OpenIMProtoLite.CONTENT_TEXT;
        m.pictureUrl = id.pictureUrl;
        m.pictureWidth = id.pictureWidth;
        m.pictureHeight = id.pictureHeight;
        m.contentJson = id.contentJson;
        m.voiceUrl = id.voiceUrl;
        m.voiceDurationSec = id.voiceDurationSec;
        m.voiceSize = id.voiceSize;
        m.voiceType = id.voiceType;
        m.fileUrl = id.fileUrl;
        m.fileName = id.fileName;
        m.fileSize = id.fileSize;
        m.fileType = id.fileType;
        return m;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String emptyToNull(String s) {
        return (s == null || s.length() == 0) ? null : s;
    }
}
