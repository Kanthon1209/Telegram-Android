package org.telegram.messenger.kgram;

/**
 * Pure helpers for OpenIM group conversation mapping (JVM-testable).
 */
public final class KgramGroupPolicy {
    private KgramGroupPolicy() {}

    public static final int SESSION_SINGLE = 1;
    public static final int SESSION_WRITE_GROUP = 2;
    public static final int SESSION_GROUP = 3;

    public static String groupConversationID(String groupID) {
        if (groupID == null || groupID.length() == 0) {
            return null;
        }
        return "sg_" + groupID;
    }

    public static String groupIDFromConversationID(String conversationID) {
        if (conversationID == null) {
            return null;
        }
        if (conversationID.startsWith("sg_")) {
            String g = conversationID.substring(3);
            return g.length() > 0 ? g : null;
        }
        if (conversationID.startsWith("g_")) {
            String g = conversationID.substring(2);
            return g.length() > 0 ? g : null;
        }
        return null;
    }

    public static boolean isGroupConversationID(String conversationID) {
        return groupIDFromConversationID(conversationID) != null;
    }

    public static int sessionTypeForConversationID(String conversationID) {
        if (conversationID == null) {
            return SESSION_SINGLE;
        }
        if (conversationID.startsWith("sg_")) {
            return SESSION_GROUP;
        }
        if (conversationID.startsWith("g_")) {
            return SESSION_WRITE_GROUP;
        }
        return SESSION_SINGLE;
    }

    /** Friend gate applies to 1:1 only; group members may send without mutual friendship. */
    public static boolean requiresMutualFriendshipForSession(int sessionType) {
        return sessionType == SESSION_SINGLE;
    }

    public static boolean isGroupDialogId(long dialogId) {
        return dialogId < 0;
    }

    public static long chatIdFromDialogId(long dialogId) {
        return dialogId < 0 ? -dialogId : 0;
    }

    /** Positive chat id used for TLRPC.Chat.id from an OpenIM groupID string. */
    public static long positiveChatId(String groupID) {
        if (groupID == null || groupID.length() == 0) {
            return 0;
        }
        try {
            long v = Long.parseLong(groupID.trim());
            if (v > 0) return v;
            if (v < 0) return -v;
        } catch (Exception ignore) {
        }
        long h = groupID.hashCode() & 0x7fffffffL;
        return h == 0 ? 1 : h;
    }

    public static long dialogIdFromGroupID(String groupID) {
        long chatId = positiveChatId(groupID);
        return chatId > 0 ? -chatId : 0;
    }
}
