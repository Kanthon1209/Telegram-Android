package org.telegram.messenger.kgram;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure helpers for message identity / cache merge / outbox unread.
 * Prevents "send → exit → reopen paints a second already-read bubble":
 * send ACK often has seq=0 (clientMsgID only); WS later carries seq. Cache and
 * restore must treat clientMsgID / serverMsgID / seq as one message.
 */
public final class KgramReadDedupPolicy {
    private KgramReadDedupPolicy() {}

    /** Snapshot used by offline tests and {@link KgramMessageCache}. */
    public static final class IdentityMsg {
        public String clientMsgID;
        public String serverMsgID;
        public long seq;
        public long sendTime;
        public String text;
        public String sendID;
        public String recvID;
        public String senderNickname;
        public int contentType;
        public String pictureUrl;
        public int pictureWidth;
        public int pictureHeight;
        public String contentJson;
        public String voiceUrl;
        public long voiceDurationSec;
        public long voiceSize;
        public String voiceType;
        public String fileUrl;
        public String fileName;
        public long fileSize;
        public String fileType;

        public IdentityMsg() {}

        public IdentityMsg(String clientMsgID, String serverMsgID, long seq, long sendTime, String text) {
            this.clientMsgID = clientMsgID;
            this.serverMsgID = serverMsgID;
            this.seq = seq;
            this.sendTime = sendTime;
            this.text = text;
        }
    }

    public static boolean hasClientId(String clientMsgID) {
        return clientMsgID != null && clientMsgID.length() > 0;
    }

    public static boolean hasServerId(String serverMsgID) {
        return serverMsgID != null && serverMsgID.length() > 0;
    }

    /** Disk-cache paint should skip incomplete rows; REST/WS will supply seq. */
    public static boolean shouldPaintFromDiskCache(long seq) {
        return seq > 0;
    }

    /**
     * Outgoing unread (= peer has not read). Negative / zero TG ids are not
     * real seqs — never treat them as peer-read (would paint a false ✓✓).
     */
    public static boolean outUnread(boolean out, int messageId, int peerHasRead) {
        return out && messageId > 0 && messageId > peerHasRead;
    }

    /**
     * Prefer the record that carries a real seq, else the later sendTime.
     * When seqs differ and both &gt; 0, keep the higher seq (newer identity wins).
     */
    public static IdentityMsg prefer(IdentityMsg a, IdentityMsg b) {
        if (a == null) return b;
        if (b == null) return a;
        if (a.seq > 0 && b.seq > 0 && a.seq != b.seq) {
            return a.seq >= b.seq ? mergeFields(a, b) : mergeFields(b, a);
        }
        if (a.seq > 0 && b.seq <= 0) {
            return mergeFields(a, b);
        }
        if (b.seq > 0 && a.seq <= 0) {
            return mergeFields(b, a);
        }
        IdentityMsg newer = a.sendTime >= b.sendTime ? a : b;
        IdentityMsg older = newer == a ? b : a;
        return mergeFields(newer, older);
    }

    /** Fill missing identity / body fields from {@code donor} into {@code base}. */
    public static IdentityMsg mergeFields(IdentityMsg base, IdentityMsg donor) {
        if (base == null) return donor;
        if (donor == null) return base;
        IdentityMsg out = copy(base);
        if (!hasClientId(out.clientMsgID) && hasClientId(donor.clientMsgID)) {
            out.clientMsgID = donor.clientMsgID;
        }
        if (!hasServerId(out.serverMsgID) && hasServerId(donor.serverMsgID)) {
            out.serverMsgID = donor.serverMsgID;
        }
        if (out.seq <= 0 && donor.seq > 0) {
            out.seq = donor.seq;
        }
        if (out.sendTime <= 0 && donor.sendTime > 0) {
            out.sendTime = donor.sendTime;
        }
        if ((out.text == null || out.text.length() == 0) && donor.text != null && donor.text.length() > 0) {
            out.text = donor.text;
        }
        if ((out.sendID == null || out.sendID.length() == 0) && donor.sendID != null) {
            out.sendID = donor.sendID;
        }
        if ((out.recvID == null || out.recvID.length() == 0) && donor.recvID != null) {
            out.recvID = donor.recvID;
        }
        if ((out.senderNickname == null || out.senderNickname.length() == 0) && donor.senderNickname != null) {
            out.senderNickname = donor.senderNickname;
        }
        if (out.contentType == 0 && donor.contentType != 0) {
            out.contentType = donor.contentType;
        }
        if ((out.pictureUrl == null || out.pictureUrl.length() == 0) && donor.pictureUrl != null && donor.pictureUrl.length() > 0) {
            out.pictureUrl = donor.pictureUrl;
        }
        if (out.pictureWidth <= 0 && donor.pictureWidth > 0) {
            out.pictureWidth = donor.pictureWidth;
        }
        if (out.pictureHeight <= 0 && donor.pictureHeight > 0) {
            out.pictureHeight = donor.pictureHeight;
        }
        if ((out.contentJson == null || out.contentJson.length() == 0) && donor.contentJson != null && donor.contentJson.length() > 0) {
            out.contentJson = donor.contentJson;
        }
        if ((out.voiceUrl == null || out.voiceUrl.length() == 0) && donor.voiceUrl != null && donor.voiceUrl.length() > 0) {
            out.voiceUrl = donor.voiceUrl;
        }
        if (out.voiceDurationSec <= 0 && donor.voiceDurationSec > 0) {
            out.voiceDurationSec = donor.voiceDurationSec;
        }
        if (out.voiceSize <= 0 && donor.voiceSize > 0) {
            out.voiceSize = donor.voiceSize;
        }
        if ((out.voiceType == null || out.voiceType.length() == 0) && donor.voiceType != null && donor.voiceType.length() > 0) {
            out.voiceType = donor.voiceType;
        }
        if ((out.fileUrl == null || out.fileUrl.length() == 0) && donor.fileUrl != null && donor.fileUrl.length() > 0) {
            out.fileUrl = donor.fileUrl;
        }
        if ((out.fileName == null || out.fileName.length() == 0) && donor.fileName != null && donor.fileName.length() > 0) {
            out.fileName = donor.fileName;
        }
        if (out.fileSize <= 0 && donor.fileSize > 0) {
            out.fileSize = donor.fileSize;
        }
        if ((out.fileType == null || out.fileType.length() == 0) && donor.fileType != null && donor.fileType.length() > 0) {
            out.fileType = donor.fileType;
        }
        return out;
    }

    public static IdentityMsg copy(IdentityMsg m) {
        if (m == null) return null;
        IdentityMsg c = new IdentityMsg();
        c.clientMsgID = m.clientMsgID;
        c.serverMsgID = m.serverMsgID;
        c.seq = m.seq;
        c.sendTime = m.sendTime;
        c.text = m.text;
        c.sendID = m.sendID;
        c.recvID = m.recvID;
        c.senderNickname = m.senderNickname;
        c.contentType = m.contentType;
        c.pictureUrl = m.pictureUrl;
        c.pictureWidth = m.pictureWidth;
        c.pictureHeight = m.pictureHeight;
        c.contentJson = m.contentJson;
        c.voiceUrl = m.voiceUrl;
        c.voiceDurationSec = m.voiceDurationSec;
        c.voiceSize = m.voiceSize;
        c.voiceType = m.voiceType;
        c.fileUrl = m.fileUrl;
        c.fileName = m.fileName;
        c.fileSize = m.fileSize;
        c.fileType = m.fileType;
        return c;
    }

    /**
     * Collapse a list so one logical message (shared client / server / seq)
     * appears once. Order follows first-seen of the surviving record's primary key.
     */
    public static List<IdentityMsg> mergeByIdentity(List<IdentityMsg> all) {
        ArrayList<IdentityMsg> out = new ArrayList<>();
        if (all == null || all.isEmpty()) {
            return out;
        }
        // Union-find over indices that share any identity key.
        int n = all.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        Map<String, Integer> keyOwner = new HashMap<>();
        for (int i = 0; i < n; i++) {
            IdentityMsg m = all.get(i);
            if (m == null) continue;
            for (String k : keysOf(m)) {
                Integer prev = keyOwner.putIfAbsent(k, i);
                if (prev != null) {
                    union(parent, prev, i);
                }
            }
        }
        Map<Integer, IdentityMsg> rootBest = new HashMap<>();
        int[] firstIndex = new int[n];
        for (int i = 0; i < n; i++) firstIndex[i] = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            IdentityMsg m = all.get(i);
            if (m == null) continue;
            int r = find(parent, i);
            firstIndex[r] = Math.min(firstIndex[r], i);
            rootBest.put(r, prefer(rootBest.get(r), m));
        }
        ArrayList<Integer> roots = new ArrayList<>(rootBest.keySet());
        roots.sort((a, b) -> Integer.compare(firstIndex[a], firstIndex[b]));
        for (Integer r : roots) {
            IdentityMsg best = rootBest.get(r);
            if (best != null) {
                out.add(best);
            }
        }
        return out;
    }

    /** Same-page restore/load skip set: returns true if this identity was already kept. */
    public static boolean alreadySeen(Set<Long> seenSeq, Set<String> seenClient,
                                     long seq, String clientMsgID, String serverMsgID) {
        if (seenSeq == null) {
            seenSeq = new HashSet<>();
        }
        if (seenClient == null) {
            seenClient = new HashSet<>();
        }
        if (seq > 0 && !seenSeq.add(seq)) {
            return true;
        }
        if (hasClientId(clientMsgID) && !seenClient.add("c:" + clientMsgID)) {
            return true;
        }
        if (hasServerId(serverMsgID) && !seenClient.add("s:" + serverMsgID)) {
            return true;
        }
        return false;
    }

    private static List<String> keysOf(IdentityMsg m) {
        ArrayList<String> keys = new ArrayList<>(3);
        if (m.seq > 0) {
            keys.add("q:" + m.seq);
        }
        if (hasClientId(m.clientMsgID)) {
            keys.add("c:" + m.clientMsgID);
        }
        if (hasServerId(m.serverMsgID)) {
            keys.add("s:" + m.serverMsgID);
        }
        if (keys.isEmpty()) {
            keys.add("t:" + m.sendTime + ":" + (m.text == null ? "" : m.text));
        }
        return keys;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[rb] = ra;
        }
    }
}
