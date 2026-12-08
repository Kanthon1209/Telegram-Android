package org.telegram.messenger.kgram;

import org.json.JSONObject;

import java.util.UUID;

/**
 * OpenIM non-text media helpers (kgram #7). Picture contentType=102 / PictureElem JSON.
 * Pure logic — unit-tested without Android runtime.
 */
public final class KgramMediaPolicy {
    private KgramMediaPolicy() {}

    public static final int CONTENT_PICTURE = 102;
    public static final String PICTURE_PLACEHOLDER = "[图片]";

    public static final class Picture {
        public String url;
        public String snapshotUrl;
        public int width;
        public int height;
        public long size;
        public String type;
        public String uuid;
        public String sourcePath;
        public String rawJson;

        public String bestUrl() {
            if (url != null && url.length() > 0) return url;
            if (snapshotUrl != null && snapshotUrl.length() > 0) return snapshotUrl;
            return null;
        }

        public boolean ok() {
            return bestUrl() != null;
        }
    }

    public static boolean isPicture(int contentType) {
        return contentType == CONTENT_PICTURE || contentType == OpenIMProtoLite.CONTENT_PICTURE;
    }

    public static boolean looksLikePictureJson(String contentJson) {
        if (contentJson == null || contentJson.length() == 0) {
            return false;
        }
        String s = contentJson;
        return s.contains("sourcePicture") || s.contains("bigPicture") || s.contains("snapshotPicture");
    }

    /** Prefer snapshot for list/bubbles when present; else source/big. */
    public static Picture parsePicture(String contentJson) {
        Picture p = new Picture();
        if (contentJson == null || contentJson.length() == 0) {
            return p;
        }
        p.rawJson = contentJson;
        try {
            String json = contentJson.trim();
            if (!json.startsWith("{")) {
                return p;
            }
            JSONObject root = new JSONObject(json);
            // Sometimes wrapped as {"content":"{...PictureElem...}"} — unwrap once.
            if (!root.has("sourcePicture") && !root.has("bigPicture") && root.has("content")) {
                String inner = root.optString("content", "");
                if (inner != null && inner.trim().startsWith("{")) {
                    root = new JSONObject(inner);
                }
            }
            p.sourcePath = root.optString("sourcePath", null);
            JSONObject source = firstObj(root, "sourcePicture", "SourcePicture");
            JSONObject big = firstObj(root, "bigPicture", "BigPicture");
            JSONObject snap = firstObj(root, "snapshotPicture", "SnapshotPicture");
            if (source != null) {
                p.url = nonEmpty(KgramObjectUrlPolicy.rewrite(source.optString("url", null)));
                p.width = source.optInt("width", 0);
                p.height = source.optInt("height", 0);
                p.size = source.optLong("size", 0);
                p.type = nonEmpty(source.optString("type", null));
                p.uuid = nonEmpty(source.optString("uuid", null));
            }
            if ((p.url == null || p.url.length() == 0) && big != null) {
                p.url = nonEmpty(KgramObjectUrlPolicy.rewrite(big.optString("url", null)));
                if (p.width <= 0) p.width = big.optInt("width", 0);
                if (p.height <= 0) p.height = big.optInt("height", 0);
                if (p.size <= 0) p.size = big.optLong("size", 0);
                if (p.type == null) p.type = nonEmpty(big.optString("type", null));
            }
            if (snap != null) {
                p.snapshotUrl = nonEmpty(KgramObjectUrlPolicy.rewrite(snap.optString("url", null)));
                if (p.width <= 0) p.width = snap.optInt("width", 0);
                if (p.height <= 0) p.height = snap.optInt("height", 0);
            }
            if ((p.url == null || p.url.length() == 0) && p.snapshotUrl != null) {
                p.url = p.snapshotUrl;
            }
        } catch (Exception ignore) {
            // leave empty
        }
        return p;
    }

    public static String displayText(int contentType, String textOrContent) {
        if (isPicture(contentType) || looksLikePictureJson(textOrContent)) {
            return PICTURE_PLACEHOLDER;
        }
        return textOrContent != null ? textOrContent : "";
    }

    /**
     * Build OpenIM PictureElem JSON for WSS content field (contentType=102).
     * Same URL is used for source/big/snapshot when only one object URL is available.
     */
    public static String buildPictureContentJson(String url, int width, int height, long size, String mimeType) {
        if (url == null) url = "";
        // Never publish a loopback object URL (e.g. http://127.0.0.1:10002/object/...) to peers.
        url = KgramObjectUrlPolicy.rewrite(url);
        if (width <= 0) width = 800;
        if (height <= 0) height = 800;
        if (size < 0) size = 0;
        if (mimeType == null || mimeType.length() == 0) mimeType = "image/jpeg";
        String uuid = UUID.randomUUID().toString();
        try {
            JSONObject info = new JSONObject();
            info.put("uuid", uuid);
            info.put("type", mimeType);
            info.put("size", size);
            info.put("width", width);
            info.put("height", height);
            info.put("url", url);
            JSONObject root = new JSONObject();
            root.put("sourcePath", "");
            root.put("sourcePicture", info);
            root.put("bigPicture", info);
            root.put("snapshotPicture", info);
            return root.toString();
        } catch (Exception e) {
            return "{\"sourcePicture\":{\"url\":\"" + url.replace("\"", "") + "\",\"width\":"
                    + width + ",\"height\":" + height + ",\"type\":\"" + mimeType + "\",\"size\":" + size + "},"
                    + "\"bigPicture\":{\"url\":\"" + url.replace("\"", "") + "\",\"width\":"
                    + width + ",\"height\":" + height + ",\"type\":\"" + mimeType + "\",\"size\":" + size + "},"
                    + "\"snapshotPicture\":{\"url\":\"" + url.replace("\"", "") + "\",\"width\":"
                    + width + ",\"height\":" + height + ",\"type\":\"" + mimeType + "\",\"size\":" + size + "\"}}";
        }
    }

    public static boolean maySendPicture(boolean mutualFriends) {
        return mutualFriends;
    }

    private static JSONObject firstObj(JSONObject root, String a, String b) {
        if (root == null) return null;
        JSONObject o = root.optJSONObject(a);
        if (o == null) o = root.optJSONObject(b);
        return o;
    }

    private static String nonEmpty(String s) {
        if (s == null || s.length() == 0 || "null".equals(s)) return null;
        return s;
    }
}
