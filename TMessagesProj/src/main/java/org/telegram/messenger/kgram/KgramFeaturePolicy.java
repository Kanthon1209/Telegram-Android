package org.telegram.messenger.kgram;

/**
 * Which kgram product surfaces are wired to OpenIM.
 *
 * Text 1:1 chat is implemented. Images, files, voice, video, stickers,
 * location, polls, groups, channels, secret chats, and calls are not.
 * Hiding them is intentional: those taps must not fall through to the
 * blocked official Telegram / MTProto path. Real implementations belong
 * to later issues (non-text #7, groups #13, calls #15).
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
        OTHER
    }

    /** Only plain 1:1 text is on the OpenIM path today. */
    public static boolean isImplemented(Feature feature) {
        return feature == Feature.TEXT;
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
            case IMAGE:
                return "发送图片尚未接入，暂不可用";
            case FILE:
                return "发送文件尚未接入，暂不可用";
            case VOICE:
                return "发送语音尚未接入，暂不可用";
            case VIDEO:
                return "发送视频尚未接入，暂不可用";
            case STICKER:
                return "贴纸尚未接入，暂不可用";
            case LOCATION:
                return "发送位置尚未接入，暂不可用";
            case POLL:
                return "投票尚未接入，暂不可用";
            case GROUP:
                return "群聊尚未接入，暂不可用";
            case CHANNEL:
                return "频道尚未接入，暂不可用";
            case SECRET_CHAT:
                return "密聊尚未接入，暂不可用";
            case CALL:
                return "通话尚未接入，暂不可用";
            case TEXT:
                return "";
            case OTHER:
            default:
                return "该功能尚未接入，暂不可用";
        }
    }

    /**
     * Decide whether an outgoing send must be stopped before MTProto.
     *
     * @return {@code null} when the send may continue (plain 1:1 text on
     *         OpenIM, or any send when OpenIM auth is off). A non-null
     *         feature must be explained and must not be handed to Telegram.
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
        // Negative dialog ids are groups and channels. Zero is not a user.
        if (peer <= 0) {
            return Feature.GROUP;
        }
        if (hasPhoto) {
            return Feature.IMAGE;
        }
        if (voice) {
            return Feature.VOICE;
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
            return Feature.FILE;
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
     * Those stay. Creating a group, a channel, or a call does not.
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
            return Feature.CALL;
        }
        if (chatType == 2) {
            return Feature.CHANNEL;
        }
        return Feature.GROUP;
    }
}
