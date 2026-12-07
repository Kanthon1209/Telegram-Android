import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.telegram.messenger.kgram.KgramFeaturePolicy;
import org.telegram.messenger.kgram.KgramFeaturePolicy.Feature;
import org.telegram.messenger.kgram.KgramServerConfig;

/**
 * kgram issue 6: unimplemented capabilities stay off the MTProto path.
 * Text 1:1 stays available. Explanations are the Chinese strings the UI shows.
 */
public final class KgramFeaturePolicyTest {
    public static void main(String[] args) throws Exception {
        testOnlyTextIsImplemented();
        testHideFlagsFollowOpenIm();
        testPlainTextIsNotBlocked();
        testMediaAndExtrasAreBlocked();
        testGroupsChannelsSecretAndEmptyAreBlocked();
        testOfficialBuildDoesNotBlock();
        testGroupCreatePickerStays();
        testMessagesAreChineseAndSpecific();
        if (args.length > 0 && args[0] != null && args[0].length() > 0) {
            testUiGuards(Path.of(args[0]));
        }
        System.out.println("OK: all KgramFeaturePolicy checks passed");
    }

    private static void testOnlyTextIsImplemented() {
        assertTrue(KgramFeaturePolicy.isImplemented(Feature.TEXT));
        Feature[] hidden = {
                Feature.IMAGE, Feature.FILE, Feature.VOICE, Feature.VIDEO, Feature.STICKER,
                Feature.LOCATION, Feature.POLL, Feature.GROUP, Feature.CHANNEL,
                Feature.SECRET_CHAT, Feature.CALL, Feature.OTHER
        };
        for (Feature f : hidden) {
            assertFalse("implemented: " + f, KgramFeaturePolicy.isImplemented(f));
        }
    }

    private static void testHideFlagsFollowOpenIm() {
        assertTrue("demo build uses OpenIM", KgramServerConfig.USE_OPENIM_AUTH);
        assertFalse("text stays visible", KgramFeaturePolicy.shouldHide(Feature.TEXT));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.IMAGE));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.CALL));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.GROUP));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.SECRET_CHAT));
        assertFalse("null is not a feature", KgramFeaturePolicy.shouldHide(null));
    }

    private static void testPlainTextIsNotBlocked() {
        assertNull(send(true, 42L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
    }

    private static void testMediaAndExtrasAreBlocked() {
        assertEquals(Feature.IMAGE, send(true, 42L, false, true, true, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.FILE, send(true, 42L, false, false, false, true, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.FILE, send(true, 42L, false, false, false, false, false, false, false, false, false, false, false, true, false, false, false));
        assertEquals(Feature.VOICE, send(true, 42L, false, false, false, true, false, true, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.VIDEO, send(true, 42L, false, false, false, false, true, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.VIDEO, send(true, 42L, false, false, false, true, false, false, true, false, false, false, false, false, false, false, false));
        assertEquals(Feature.STICKER, send(true, 42L, false, false, false, true, false, false, false, true, false, false, false, false, false, false, false));
        assertEquals(Feature.LOCATION, send(true, 42L, false, false, false, false, false, false, false, false, true, false, false, false, false, false, false));
        assertEquals(Feature.POLL, send(true, 42L, false, true, false, false, false, false, false, false, false, true, false, false, false, false, false));
        assertEquals(Feature.OTHER, send(true, 42L, false, false, false, false, false, false, false, false, false, false, true, false, false, false, false));
    }

    private static void testGroupsChannelsSecretAndEmptyAreBlocked() {
        assertEquals(Feature.GROUP, send(true, -100L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.GROUP, send(true, 0L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.SECRET_CHAT, send(true, 99L, true, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.OTHER, send(true, 42L, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false));
    }

    private static void testOfficialBuildDoesNotBlock() {
        assertNull(send(false, -5L, true, false, true, true, true, true, true, true, true, true, true, true, true, true, true));
    }

    private static void testGroupCreatePickerStays() {
        assertEquals(Feature.GROUP, KgramFeaturePolicy.blockedGroupCreate(false, false, false, 0));
        assertEquals(Feature.CHANNEL, KgramFeaturePolicy.blockedGroupCreate(false, false, false, 2));
        assertEquals(Feature.GROUP, KgramFeaturePolicy.blockedGroupCreate(false, false, false, 4));
        assertEquals(Feature.CALL, KgramFeaturePolicy.blockedGroupCreate(false, false, true, 0));
        assertNull("privacy picker stays", KgramFeaturePolicy.blockedGroupCreate(true, false, false, 0));
        assertNull("add-to-existing stays", KgramFeaturePolicy.blockedGroupCreate(false, true, false, 0));
    }

    private static void testMessagesAreChineseAndSpecific() {
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.IMAGE).contains("图片"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.FILE).contains("文件"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.VOICE).contains("语音"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.VIDEO).contains("视频"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.STICKER).contains("贴纸"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.LOCATION).contains("位置"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.POLL).contains("投票"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.GROUP).contains("群聊"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.CHANNEL).contains("频道"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.SECRET_CHAT).contains("密聊"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.CALL).contains("通话"));
        assertEquals("", KgramFeaturePolicy.unavailableMessage(Feature.TEXT));
        for (Feature f : Feature.values()) {
            if (f == Feature.TEXT) {
                continue;
            }
            String msg = KgramFeaturePolicy.unavailableMessage(f);
            assertTrue("message for " + f, msg != null && msg.length() > 0 && msg.contains("尚未接入"));
        }
    }

    private static void testUiGuards(Path root) throws Exception {
        String send = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java");
        int idx = send.indexOf("public void sendMessage(SendMessageParams sendMessageParams)");
        assertTrue("sendMessage exists", idx >= 0);
        String head = send.substring(idx, Math.min(send.length(), idx + 900));
        assertTrue("sendMessage consults the feature policy before MTProto",
                head.contains("kgramBlockedFeature") && head.contains("return;"));
        assertTrue("plain text still goes through OpenIM first when it is not blocked",
                head.contains("sendTextOpenIM"));

        String enter = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/ChatActivityEnterView.java");
        assertTrue("attach button stays hidden",
                enter.contains("Feature.IMAGE") && enter.contains("kgramHideAttach"));
        assertTrue("voice and video notes are stopped before recording",
                enter.contains("KgramFeaturePolicy.Feature.VOICE")
                        && enter.contains("KgramFeaturePolicy.Feature.VIDEO"));
        assertTrue("sticker send is stopped in the input view",
                enter.contains("KgramFeaturePolicy.Feature.STICKER"));

        String chat = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java");
        assertTrue("attach menu does not open",
                chat.contains("KgramFeaturePolicy.Feature.IMAGE"));
        assertTrue("call button does not start a call",
                chat.contains("KgramFeaturePolicy.Feature.CALL"));

        String voip = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/voip/VoIPHelper.java");
        assertTrue("VoIPHelper.startCall refuses calls",
                voip.contains("KgramFeaturePolicy.Feature.CALL"));

        String secret = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/SecretChatHelper.java");
        assertTrue("secret chat start is refused",
                secret.contains("KgramFeaturePolicy.Feature.SECRET_CHAT"));

        String dialogs = read(root, "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java");
        assertTrue("new group menu item is conditional",
                dialogs.contains("KgramFeaturePolicy.Feature.GROUP"));

        String profile = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java");
        assertTrue("profile hides secret chat and calls",
                profile.contains("KgramFeaturePolicy.Feature.SECRET_CHAT")
                        && profile.contains("KgramFeaturePolicy.Feature.CALL"));
    }

    private static Feature send(
            boolean openIm, long peer, boolean encrypted, boolean hasText,
            boolean photo, boolean document, boolean video, boolean voice, boolean round,
            boolean sticker, boolean location, boolean poll, boolean game, boolean path,
            boolean story, boolean invoice, boolean rich) {
        return KgramFeaturePolicy.blockedSend(
                openIm, peer, encrypted, hasText, photo, document, video, voice, round,
                sticker, location, poll, game, path, story, invoice, rich);
    }

    private static String read(Path root, String rel) throws Exception {
        Path p = root.resolve(rel);
        if (!Files.exists(p)) {
            throw new AssertionError("missing file " + p);
        }
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static void assertTrue(boolean cond) {
        assertTrue("expected true", cond);
    }

    private static void assertTrue(String msg, boolean cond) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    private static void assertFalse(String msg, boolean cond) {
        if (cond) {
            throw new AssertionError(msg);
        }
    }

    private static void assertNull(Object actual) {
        assertNull("expected null", actual);
    }

    private static void assertNull(String msg, Object actual) {
        if (actual != null) {
            throw new AssertionError(msg + " actual=" + actual);
        }
    }

    private static void assertEquals(Object expected, Object actual) {
        assertEquals("values differ", expected, actual);
    }

    private static void assertEquals(String msg, Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }
}
