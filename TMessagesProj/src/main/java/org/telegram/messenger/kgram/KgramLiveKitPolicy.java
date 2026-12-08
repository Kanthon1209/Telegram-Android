package org.telegram.messenger.kgram;

/**
 * Pure helpers for kgram LiveKit 1:1 rooms and call invites (no Android UI / JSON lib).
 */
public final class KgramLiveKitPolicy {
    private KgramLiveKitPolicy() {}

    public static final String INVITE_PREFIX = "__kgram_call__";

    /** Stable 1:1 room name from two OpenIM userIDs (order-independent). */
    public static String roomNameForPair(String userA, String userB) {
        String a = userA != null ? userA.trim() : "";
        String b = userB != null ? userB.trim() : "";
        if (a.length() == 0 || b.length() == 0) {
            return "";
        }
        if (a.compareTo(b) <= 0) {
            return "kgram_1v1_" + a + "_" + b;
        }
        return "kgram_1v1_" + b + "_" + a;
    }

    public static String buildInviteText(String room, boolean video, String fromUserID) {
        return INVITE_PREFIX
                + "{\"v\":1"
                + ",\"room\":\"" + escapeJson(room) + "\""
                + ",\"video\":" + (video ? "true" : "false")
                + ",\"from\":\"" + escapeJson(fromUserID) + "\""
                + "}";
    }

    public static boolean isInviteText(String text) {
        return text != null && text.startsWith(INVITE_PREFIX);
    }

    public static final class Invite {
        public String room = "";
        public boolean video;
        public String fromUserID = "";
        public boolean ok;
    }

    public static Invite parseInvite(String text) {
        Invite inv = new Invite();
        if (!isInviteText(text)) {
            return inv;
        }
        String json = text.substring(INVITE_PREFIX.length()).trim();
        inv.room = extractJsonString(json, "room");
        inv.fromUserID = extractJsonString(json, "from");
        String videoRaw = extractJsonRaw(json, "video");
        inv.video = "true".equalsIgnoreCase(videoRaw);
        inv.ok = inv.room != null && inv.room.length() > 0;
        return inv;
    }

    public static String displayInviteText(boolean video) {
        return video ? "【视频通话邀请】" : "【语音通话邀请】";
    }

    /**
     * Prefer Chat-returned LiveKit URL; rewrite loopback / empty to the client fallback.
     */
    public static String resolveServerUrl(String fromChat, String fallback) {
        String fb = fallback != null ? fallback.trim() : "";
        if (fromChat == null || fromChat.trim().length() == 0) {
            return fb;
        }
        String u = fromChat.trim();
        String lower = u.toLowerCase();
        if (lower.contains("127.0.0.1") || lower.contains("localhost")
                || lower.contains("0.0.0.0") || lower.contains("livekit:")
                || lower.contains(".internal")) {
            return fb.length() > 0 ? fb : u;
        }
        return u;
    }

    public static String missingChatTokenMessage() {
        return "缺少 Chat Token，请重新登录后再试通话";
    }

    public static String groupCallNotReadyMessage() {
        return "群通话尚未接入 LiveKit（见 kgram #15），当前仅支持 1:1";
    }

    public static String liveKitDisabledMessage() {
        return "音视频通话未启用";
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String extractJsonString(String json, String key) {
        String raw = extractJsonRaw(json, key);
        if (raw == null) {
            return "";
        }
        if (raw.length() >= 2 && raw.charAt(0) == '"' && raw.charAt(raw.length() - 1) == '"') {
            return raw.substring(1, raw.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
        }
        return raw;
    }

    private static String extractJsonRaw(String json, String key) {
        if (json == null || key == null) {
            return "";
        }
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) {
            return "";
        }
        int colon = json.indexOf(':', i + needle.length());
        if (colon < 0) {
            return "";
        }
        int p = colon + 1;
        while (p < json.length() && Character.isWhitespace(json.charAt(p))) {
            p++;
        }
        if (p >= json.length()) {
            return "";
        }
        if (json.charAt(p) == '"') {
            StringBuilder sb = new StringBuilder();
            sb.append('"');
            p++;
            while (p < json.length()) {
                char c = json.charAt(p);
                sb.append(c);
                if (c == '\\' && p + 1 < json.length()) {
                    sb.append(json.charAt(p + 1));
                    p += 2;
                    continue;
                }
                if (c == '"') {
                    break;
                }
                p++;
            }
            return sb.toString();
        }
        int end = p;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == ',' || c == '}' || Character.isWhitespace(c)) {
                break;
            }
            end++;
        }
        return json.substring(p, end);
    }

    /**
     * Whether the 1:1 call entry (chat header call icon, chat ⋮ menu call / video
     * call, profile call / video buttons) should be offered.
     *
     * <p>Telegram only shows it when {@code UserFull.phone_calls_available} is set,
     * and OpenIM-bridged users never get a Telegram {@code UserFull}. So in OpenIM
     * mode with LiveKit 1:1 enabled, a 1:1 chat with another real user always offers
     * the entry: the click goes through {@code VoIPHelper.startCall}, which routes to
     * {@link KgramLiveKitCalls} and never to MTProto.
     *
     * <p>Official Telegram builds ({@code openImAuth == false}) and builds with
     * LiveKit off keep the Telegram rule unchanged.
     *
     * @param openImAuth          {@code KgramServerConfig.USE_OPENIM_AUTH}
     * @param liveKitEnabled      {@code KgramServerConfig.ENABLE_LIVEKIT_1V1}
     * @param callEntryHidden     {@code KgramFeaturePolicy.shouldHide(Feature.CALL)}
     * @param oneToOneUser        the peer is a user (not a group / channel)
     * @param excludedPeer        self / saved messages, bots, deleted or service users,
     *                            secret chats: never forced on
     * @param tgCallsAvailable    Telegram's own {@code userFull != null && userFull.phone_calls_available}
     */
    public static boolean directCallEntryVisible(
            boolean openImAuth,
            boolean liveKitEnabled,
            boolean callEntryHidden,
            boolean oneToOneUser,
            boolean excludedPeer,
            boolean tgCallsAvailable) {
        if (callEntryHidden) {
            return false;
        }
        if (openImAuth && liveKitEnabled && oneToOneUser && !excludedPeer) {
            return true;
        }
        return tgCallsAvailable;
    }

    /**
     * Video-call entry of the same 1:1 surfaces. LiveKit 1:1 supports video, so the
     * OpenIM override also offers video; otherwise Telegram's
     * {@code userFull.video_calls_available} decides, and only alongside the audio entry.
     */
    public static boolean directVideoCallEntryVisible(
            boolean openImAuth,
            boolean liveKitEnabled,
            boolean callEntryHidden,
            boolean oneToOneUser,
            boolean excludedPeer,
            boolean tgCallsAvailable,
            boolean tgVideoCallsAvailable) {
        if (!directCallEntryVisible(openImAuth, liveKitEnabled, callEntryHidden,
                oneToOneUser, excludedPeer, tgCallsAvailable)) {
            return false;
        }
        if (openImAuth && liveKitEnabled && oneToOneUser && !excludedPeer) {
            return true;
        }
        return tgVideoCallsAvailable;
    }
}
