public class KgramGroupPolicyTest {
    public static void main(String[] args) {
        expect(org.telegram.messenger.kgram.KgramGroupPolicy.isGroupConversationID("sg_abc"), "sg is group");
        expect(org.telegram.messenger.kgram.KgramGroupPolicy.isGroupConversationID("g_abc"), "g is group");
        expect(!org.telegram.messenger.kgram.KgramGroupPolicy.isGroupConversationID("si_1_2"), "si not group");
        expectEq("abc", org.telegram.messenger.kgram.KgramGroupPolicy.groupIDFromConversationID("sg_abc"));
        expectEq("sg_42", org.telegram.messenger.kgram.KgramGroupPolicy.groupConversationID("42"));
        expectEq(3, org.telegram.messenger.kgram.KgramGroupPolicy.sessionTypeForConversationID("sg_x"));
        expectEq(1, org.telegram.messenger.kgram.KgramGroupPolicy.sessionTypeForConversationID("si_1_2"));
        expect(!org.telegram.messenger.kgram.KgramGroupPolicy.requiresMutualFriendshipForSession(3), "group no friend gate");
        expect(org.telegram.messenger.kgram.KgramGroupPolicy.requiresMutualFriendshipForSession(1), "single friend gate");
        long did = org.telegram.messenger.kgram.KgramGroupPolicy.dialogIdFromGroupID("1001");
        expect(did < 0, "dialog negative");
        expectEq(1001L, org.telegram.messenger.kgram.KgramGroupPolicy.chatIdFromDialogId(did));
        long didUuid = org.telegram.messenger.kgram.KgramGroupPolicy.dialogIdFromGroupID("grp-uuid-9");
        expect(didUuid < 0, "uuid dialog negative");
        // encode round-trip constants for MsgData
        expectEq(101, org.telegram.messenger.kgram.OpenIMProtoLite.CONTENT_TEXT);
        expectEq(3, org.telegram.messenger.kgram.OpenIMProtoLite.SESSION_GROUP);
        byte[] encoded = org.telegram.messenger.kgram.OpenIMProtoLite.encodeTextMsgData(
                "1", "", "g1", "cid", "nick", 2, 3, "hi");
        expect(encoded != null && encoded.length > 10, "encode group msg");
        System.out.println("KgramGroupPolicyTest OK");
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void expectEq(Object a, Object b) {
        if (a == null ? b != null : !a.equals(b)) {
            throw new AssertionError("expected " + a + " got " + b);
        }
    }
}
