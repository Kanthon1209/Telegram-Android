package org.telegram.messenger.kgram;

/**
 * Which kgram product surfaces are wired to OpenIM.
 *
 * Stacked on the full-feature tip (groups #13, LiveKit 1:1 #15, picture #7,
 * faceURL #8). Wired and therefore NOT hidden:
 * <ul>
 *   <li>plain text 1:1 and group text ({@link Feature#TEXT})</li>
 *   <li>picture messages, so the attach / album button stays ({@link Feature#IMAGE})</li>
 *   <li>OpenIM group chats and creating a group ({@link Feature#GROUP})</li>
 *   <li>LiveKit 1:1 calls from the chat / profile call buttons ({@link Feature#CALL});
 *       VoIPHelper routes them to LiveKit and blocks MTProto itself</li>
 *   <li>voice notes ({@link Feature#VOICE}): record → /object upload → WSS 1003 SoundElem
 *       (contentType=103); incoming / history voice renders as a Telegram voice bubble</li>
 *   <li>file messages ({@link Feature#FILE}): document → /object upload → WSS 1003 FileElem
 *       (contentType=105); incoming / history files render as Telegram document bubbles</li>
 * </ul>
 * Still hidden / disabled, as in the original hide strategy:
 * video (including round video notes), stickers, location, polls, channels, secret chats,
 * Telegram invite-link join / invite links ({@link Feature#GROUP_INVITE}),
 * and the Telegram calls tab / recent calls / group-call creation
 * ({@link Feature#CALL_LOG}).
 *
 * No Android UI types, so the decisions can be checked on a plain JVM.
 */
public final class KgramFeaturePolicy {
    private KgramFeaturePolicy() {}

    public enum Feature {
        TEXT,
        IMAGE,
        FILE,
        VOICE,
        VIDEO,
        STICKER,
        LOCATION,
        POLL,
        GROUP,
        CHANNEL,
        SECRET_CHAT,
        CALL,
        CALL_LOG,
        GROUP_INVITE,
        OTHER
    }

    /** Text (1:1 and group), pictures, voice notes, files, OpenIM groups, and LiveKit 1:1 calls are wired. */
    public static boolean isImplemented(Feature feature) {
        return feature == Feature.TEXT
                || feature == Feature.IMAGE
                || feature == Feature.VOICE
                || feature == Feature.FILE
                || feature == Feature.GROUP
                || feature == Feature.CALL;
    }

    /**
     * Hide or disable this entry while OpenIM auth is the product path.
     * Official Telegram builds ({@code USE_OPENIM_AUTH == false}) keep every entry.
     */
    public static boolean shouldHide(Feature feature) {
        return KgramServerConfig.USE_OPENIM_AUTH && feature != null && !isImplemented(feature);
    }

    /** Short user-facing explanation. Chinese, because the kgram UI copy is Chinese. */
    public static String unavailableMessage(Feature feature) {
        if (feature == null) {
            return "该功能尚未接入，暂不可用";
        }
        switch (feature) {
            case VIDEO:
                return "发送视频尚未接入，暂不可用";
            case STICKER:
                return "贴纸尚未接入，暂不可用";
            case LOCATION:
                return "发送位置尚未接入，暂不可用";
            case POLL:
                return "投票尚未接入，暂不可用";
            case GROUP_INVITE:
                return "通过邀请链接加群尚未接入，暂不可用";
            case CHANNEL:
                return "频道尚未接入，暂不可用";
            case SECRET_CHAT:
                return "密聊尚未接入，暂不可用";
            case CALL_LOG:
                return "通话记录尚未接入，暂不可用";
            case TEXT:
            case IMAGE:
            case VOICE:
            case FILE:
            case GROUP:
            case CALL:
                return "";
            case OTHER:
            default:
                return "该功能尚未接入，暂不可用";
        }
    }

    /**
     * Decide whether an outgoing send must be stopped before MTProto.
     *
     * @param hasPhoto a photo, or a local image path the OpenIM picture
     *         sender accepts (caller folds both into this flag)
     * @return {@code null} when the send may continue: text or picture in a
     *         1:1 or OpenIM group chat, or any send when OpenIM auth is off.
     *         A non-null feature must be explained and must not be handed to
     *         Telegram.
     */
    public static Feature blockedSend(
            boolean openIm,
            long peer,
            boolean encrypted,
            boolean hasText,
            boolean hasPhoto,
            boolean hasDocument,
            boolean hasVideo,
            boolean voice,
            boolean roundVideo,
            boolean sticker,
            boolean hasLocation,
            boolean hasPoll,
            boolean hasGame,
            boolean hasPath,
            boolean hasStory,
            boolean hasInvoice,
            boolean hasRich) {
        if (!openIm) {
            return null;
        }
        if (encrypted) {
            return Feature.SECRET_CHAT;
        }
        // Zero is not a dialog. Negative ids are OpenIM groups (or channels);
        // group text and group pictures are wired, so classify by payload only.
        if (peer == 0) {
            return Feature.OTHER;
        }
        if (hasPhoto) {
            // Picture messages are wired (kgram #7).
            return null;
        }
        if (voice && !roundVideo) {
            // Voice notes are wired (OpenIM SoundElem 103) — KgramTgBridge.sendVoiceOpenIM.
            return null;
        }
        if (roundVideo || hasVideo) {
            return Feature.VIDEO;
        }
        if (sticker) {
            return Feature.STICKER;
        }
        if (hasLocation) {
            return Feature.LOCATION;
        }
        if (hasPoll) {
            return Feature.POLL;
        }
        if (hasDocument || hasPath) {
            // File messages are wired (OpenIM FileElem 105) — KgramTgBridge.sendFileOpenIM.
            // Voice documents are already allowed above; remaining documents are files.
            return null;
        }
        if (hasGame || hasStory || hasInvoice || hasRich) {
            return Feature.OTHER;
        }
        if (hasText) {
            return null;
        }
        return Feature.OTHER;
    }

    /**
     * Contact-picker screens are reused for privacy lists and "add members".
     * Those stay. Creating an OpenIM group is wired and stays. Creating a
     * channel, or a group call, does not.
     *
     * {@code chatType} matches {@code ChatObject}: 0 chat, 2 channel, 4 megagroup.
     */
    public static Feature blockedGroupCreate(boolean sharePicker, boolean addToExisting, boolean isCall, int chatType) {
        if (!KgramServerConfig.USE_OPENIM_AUTH) {
            return null;
        }
        if (sharePicker || addToExisting) {
            return null;
        }
        if (isCall) {
            return Feature.CALL_LOG;
        }
        if (chatType == 2) {
            return Feature.CHANNEL;
        }
        // OpenIM group creation is wired (MessagesController.createChat -> createGroupOpenIM).
        return null;
    }
}
