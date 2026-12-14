package org.telegram.messenger.kgram;

import org.json.JSONObject;

import java.util.UUID;

/**
 * OpenIM non-text media helpers. Picture contentType=102 / PictureElem JSON (kgram #7);
 * voice / sound contentType=103 / SoundElem JSON;
 * file contentType=105 / FileElem JSON.
 * Pure logic — unit-tested without Android runtime.
 */
public final class KgramMediaPolicy {
    private KgramMediaPolicy() {}

    public static final int CONTENT_PICTURE = 102;
    public static final String PICTURE_PLACEHOLDER = "[图片]";

    public static final int CONTENT_VOICE = 103;
    public static final String VOICE_PLACEHOLDER = "[语音]";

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
        if (isVoice(contentType) || looksLikeVoiceJson(textOrContent)) {
            return VOICE_PLACEHOLDER;
        }
        if (isPicture(contentType) || looksLikePictureJson(textOrContent)) {
            return PICTURE_PLACEHOLDER;
        }
        if (isFile(contentType) || looksLikeFileJson(textOrContent)) {
            return FILE_PLACEHOLDER;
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


    public static final class Voice {
        public String url;
        public long durationSec;
        public long dataSize;
        public String soundType;
        public String uuid;
        public String soundPath;

        public boolean ok() {
            return url != null && url.length() > 0;
        }
    }

    public static boolean isVoice(int contentType) {
        return contentType == CONTENT_VOICE || contentType == OpenIMProtoLite.CONTENT_VOICE;
    }

    /**
     * Heuristic for pushes that lost contentType: SoundElem has sourceUrl/soundPath
     * and never the picture keys.
     */
    public static boolean looksLikeVoiceJson(String contentJson) {
        if (contentJson == null || contentJson.length() == 0) {
            return false;
        }
        String s = contentJson;
        if (looksLikePictureJson(s) || looksLikeFileJson(s)) {
            return false;
        }
        // Prefer SoundElem keys; bare sourceUrl alone can also be FileElem.
        return s.contains("\"soundPath\"") || s.contains("\"soundType\"")
                || (s.contains("\"sourceUrl\"") && s.contains("\"duration\""));
    }

    public static Voice parseVoice(String contentJson) {
        Voice v = new Voice();
        if (contentJson == null || contentJson.length() == 0) {
            return v;
        }
        try {
            String json = contentJson.trim();
            if (!json.startsWith("{")) {
                if (json.startsWith("http://") || json.startsWith("https://")) {
                    v.url = json;
                }
                return v;
            }
            JSONObject root = new JSONObject(json);
            // Wrapped {"content":"{...SoundElem...}"} or {"soundElem":{...}} — unwrap once.
            if (!root.has("sourceUrl") && !root.has("soundPath")) {
                JSONObject inner = root.optJSONObject("soundElem");
                if (inner == null) {
                    String cs = root.optString("content", "");
                    if (cs != null && cs.trim().startsWith("{")) {
                        inner = new JSONObject(cs);
                    }
                }
                if (inner != null) {
                    root = inner;
                }
            }
            v.url = nonEmpty(root.optString("sourceUrl", null));
            if (v.url == null) v.url = nonEmpty(root.optString("SourceUrl", null));
            v.soundPath = nonEmpty(root.optString("soundPath", null));
            v.durationSec = root.optLong("duration", 0);
            v.dataSize = root.optLong("dataSize", 0);
            v.soundType = nonEmpty(root.optString("soundType", null));
            v.uuid = nonEmpty(root.optString("uuid", null));
        } catch (Exception ignore) {
            // leave empty
        }
        return v;
    }

    /**
     * Build OpenIM SoundElem JSON for WSS content field (contentType=103).
     * duration is in seconds (OpenIM client SDK convention).
     */
    public static String buildVoiceContentJson(String url, long durationSec, long dataSize, String soundType) {
        if (url == null) url = "";
        if (durationSec < 0) durationSec = 0;
        if (dataSize < 0) dataSize = 0;
        if (soundType == null || soundType.length() == 0) soundType = "ogg";
        try {
            JSONObject root = new JSONObject();
            root.put("uuid", UUID.randomUUID().toString());
            root.put("soundPath", "");
            root.put("sourceUrl", url);
            root.put("dataSize", dataSize);
            root.put("duration", durationSec);
            root.put("soundType", soundType);
            return root.toString();
        } catch (Exception e) {
            return "{\"uuid\":\"\",\"soundPath\":\"\",\"sourceUrl\":\"" + url.replace("\"", "")
                    + "\",\"dataSize\":" + dataSize + ",\"duration\":" + durationSec
                    + ",\"soundType\":\"" + soundType.replace("\"", "") + "\"}";
        }
    }

    /** Telegram records voice notes as Ogg/Opus; map file extension to a soundType / MIME. */
    public static String soundTypeForPath(String path) {
        String p = path != null ? path.toLowerCase(java.util.Locale.ROOT) : "";
        if (p.endsWith(".m4a") || p.endsWith(".mp4") || p.endsWith(".aac")) return "audio/mp4";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".wav")) return "audio/wav";
        if (p.endsWith(".amr")) return "audio/amr";
        return "audio/ogg";
    }

    /** File extension (with dot) Telegram's FileLoader should use for this voice file. */
    public static String voiceFileExtension(String soundType, String url) {
        String t = ((soundType != null ? soundType : "") + " " + (url != null ? url : "")).toLowerCase(java.util.Locale.ROOT);
        int q = t.indexOf('?');
        if (q > 0) t = t.substring(0, q);
        if (t.contains("mp4") || t.contains("m4a") || t.contains("aac")) return ".m4a";
        if (t.contains("mpeg") || t.contains("mp3")) return ".mp3";
        if (t.contains("wav")) return ".wav";
        if (t.contains("amr")) return ".amr";
        return ".ogg";
    }

    public static String voiceMimeType(String soundType, String url) {
        String ext = voiceFileExtension(soundType, url);
        switch (ext) {
            case ".m4a": return "audio/mp4";
            case ".mp3": return "audio/mpeg";
            case ".wav": return "audio/wav";
            case ".amr": return "audio/amr";
            default: return "audio/ogg";
        }
    }

    /** Milliseconds of recorded audio → whole seconds for SoundElem (round, min 1 for non-empty). */
    public static long durationMsToSec(long ms) {
        if (ms <= 0) return 0;
        long sec = Math.round(ms / 1000.0);
        return sec <= 0 ? 1 : sec;
    }


    public static final int CONTENT_FILE = 105;
    public static final String FILE_PLACEHOLDER = "[文件]";

    public static final class FileMsg {
        public String url;
        public String fileName;
        public long fileSize;
        public String fileType;
        public String uuid;
        public String filePath;

        public boolean ok() {
            return url != null && url.length() > 0;
        }
    }

    public static boolean isFile(int contentType) {
        return contentType == CONTENT_FILE || contentType == OpenIMProtoLite.CONTENT_FILE;
    }

    /**
     * Heuristic for FileElem. Must run before voice: both may carry sourceUrl.
     * Picture keys win first; fileName/filePath mark a file.
     */
    public static boolean looksLikeFileJson(String contentJson) {
        if (contentJson == null || contentJson.length() == 0) {
            return false;
        }
        String s = contentJson;
        if (looksLikePictureJson(s)) {
            return false;
        }
        if (s.contains("\"soundPath\"") || s.contains("\"soundType\"")) {
            return false;
        }
        return s.contains("\"fileName\"") || s.contains("\"filePath\"")
                || s.contains("\"FileName\"") || s.contains("\"fileSize\"");
    }

    public static FileMsg parseFile(String contentJson) {
        FileMsg f = new FileMsg();
        if (contentJson == null || contentJson.length() == 0) {
            return f;
        }
        try {
            String json = contentJson.trim();
            if (!json.startsWith("{")) {
                if (json.startsWith("http://") || json.startsWith("https://")) {
                    f.url = json;
                }
                return f;
            }
            JSONObject root = new JSONObject(json);
            if (!root.has("sourceUrl") && !root.has("fileName") && !root.has("filePath")) {
                JSONObject inner = root.optJSONObject("fileElem");
                if (inner == null) {
                    String cs = root.optString("content", "");
                    if (cs != null && cs.trim().startsWith("{")) {
                        inner = new JSONObject(cs);
                    }
                }
                if (inner != null) {
                    root = inner;
                }
            }
            f.url = nonEmpty(KgramObjectUrlPolicy.rewrite(root.optString("sourceUrl", null)));
            if (f.url == null) f.url = nonEmpty(KgramObjectUrlPolicy.rewrite(root.optString("SourceUrl", null)));
            f.fileName = nonEmpty(root.optString("fileName", null));
            if (f.fileName == null) f.fileName = nonEmpty(root.optString("FileName", null));
            f.filePath = nonEmpty(root.optString("filePath", null));
            f.fileSize = root.optLong("fileSize", 0);
            if (f.fileSize <= 0) f.fileSize = root.optLong("FileSize", 0);
            f.fileType = nonEmpty(root.optString("fileType", null));
            if (f.fileType == null) f.fileType = nonEmpty(root.optString("FileType", null));
            f.uuid = nonEmpty(root.optString("uuid", null));
        } catch (Exception ignore) {
            // leave empty
        }
        return f;
    }

    /**
     * Build OpenIM FileElem JSON for WSS content field (contentType=105).
     * sourceUrl / fileName / fileSize are required by OpenIM.
     */
    public static String buildFileContentJson(String url, String fileName, long fileSize, String fileType) {
        if (url == null) url = "";
        url = KgramObjectUrlPolicy.rewrite(url);
        if (fileName == null || fileName.length() == 0) fileName = "file";
        if (fileSize < 0) fileSize = 0;
        if (fileType == null) fileType = "";
        try {
            JSONObject root = new JSONObject();
            root.put("filePath", "");
            root.put("uuid", UUID.randomUUID().toString());
            root.put("sourceUrl", url);
            root.put("fileName", fileName);
            root.put("fileSize", fileSize);
            if (fileType.length() > 0) {
                root.put("fileType", fileType);
            }
            return root.toString();
        } catch (Exception e) {
            return "{\"filePath\":\"\",\"uuid\":\"\",\"sourceUrl\":\"" + url.replace("\"", "")
                    + "\",\"fileName\":\"" + fileName.replace("\"", "")
                    + "\",\"fileSize\":" + fileSize
                    + (fileType.length() > 0 ? (",\"fileType\":\"" + fileType.replace("\"", "") + "\"") : "")
                    + "}";
        }
    }

    /** MIME type from a file name / extension for object upload and Telegram document. */
    public static String mimeTypeForFileName(String fileName) {
        String n = fileName != null ? fileName.toLowerCase(java.util.Locale.ROOT) : "";
        int q = n.indexOf('?');
        if (q > 0) n = n.substring(0, q);
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".rar")) return "application/vnd.rar";
        if (n.endsWith(".7z")) return "application/x-7z-compressed";
        if (n.endsWith(".txt")) return "text/plain";
        if (n.endsWith(".csv")) return "text/csv";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".xml")) return "application/xml";
        if (n.endsWith(".doc")) return "application/msword";
        if (n.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        if (n.endsWith(".xls")) return "application/vnd.ms-excel";
        if (n.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if (n.endsWith(".ppt")) return "application/vnd.ms-powerpoint";
        if (n.endsWith(".pptx")) return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        return "application/octet-stream";
    }

    /** Short type label for FileElem.fileType (extension without dot when possible). */
    public static String fileTypeLabel(String fileName, String mimeType) {
        String n = fileName != null ? fileName : "";
        int dot = n.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < n.length()) {
            String ext = n.substring(dot + 1);
            int qq = ext.indexOf('?');
            if (qq > 0) ext = ext.substring(0, qq);
            if (ext.length() > 0 && ext.length() <= 12) return ext.toLowerCase(java.util.Locale.ROOT);
        }
        if (mimeType != null && mimeType.contains("/")) {
            String sub = mimeType.substring(mimeType.indexOf('/') + 1);
            if (sub.length() > 0 && sub.length() <= 24) return sub;
        }
        return "bin";
    }

    public static boolean maySendFile(boolean mutualFriends) {
        return mutualFriends;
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
