import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.telegram.messenger.kgram.KgramFeaturePolicy;
import org.telegram.messenger.kgram.KgramFeaturePolicy.Feature;
import org.telegram.messenger.kgram.KgramServerConfig;

/**
 * kgram issue 6: unimplemented capabilities stay off the MTProto path.
 * Stacked on the full-feature tip: text (1:1 and group), pictures, OpenIM
 * groups, and LiveKit 1:1 calls stay available. Explanations are the Chinese
 * strings the UI shows.
 */
public final class KgramFeaturePolicyTest {
    public static void main(String[] args) throws Exception {
        testWiredFeaturesAreImplemented();
        testHideFlagsFollowOpenIm();
        testPlainTextIsNotBlocked();
        testPicturesAreNotBlocked();
        testMediaAndExtrasAreBlocked();
        testGroupTextIsNotBlockedAndSecretEmptyAreBlocked();
        testOfficialBuildDoesNotBlock();
        testGroupCreatePickerStays();
        testMessagesAreChineseAndSpecific();
        if (args.length > 0 && args[0] != null && args[0].length() > 0) {
            testUiGuards(Path.of(args[0]));
        }
        System.out.println("OK: all KgramFeaturePolicy checks passed");
    }

    private static void testWiredFeaturesAreImplemented() {
        Feature[] wired = { Feature.TEXT, Feature.IMAGE, Feature.VOICE, Feature.FILE, Feature.GROUP, Feature.CALL };
        for (Feature f : wired) {
            assertTrue("wired feature hidden: " + f, KgramFeaturePolicy.isImplemented(f));
        }
        Feature[] hidden = {
                Feature.VIDEO, Feature.STICKER,
                Feature.LOCATION, Feature.POLL, Feature.CHANNEL,
                Feature.SECRET_CHAT, Feature.CALL_LOG, Feature.GROUP_INVITE, Feature.OTHER
        };
        for (Feature f : hidden) {
            assertFalse("implemented: " + f, KgramFeaturePolicy.isImplemented(f));
        }
    }

    private static void testHideFlagsFollowOpenIm() {
        assertTrue("demo build uses OpenIM", KgramServerConfig.USE_OPENIM_AUTH);
        assertFalse("text stays visible", KgramFeaturePolicy.shouldHide(Feature.TEXT));
        assertFalse("picture / album entry stays", KgramFeaturePolicy.shouldHide(Feature.IMAGE));
        assertFalse("LiveKit 1:1 call buttons stay", KgramFeaturePolicy.shouldHide(Feature.CALL));
        assertFalse("OpenIM group entry stays", KgramFeaturePolicy.shouldHide(Feature.GROUP));
        assertFalse("voice note mic / record entry stays", KgramFeaturePolicy.shouldHide(Feature.VOICE));
        assertFalse("file / document entry stays", KgramFeaturePolicy.shouldHide(Feature.FILE));
        assertTrue("round video notes stay hidden", KgramFeaturePolicy.shouldHide(Feature.VIDEO));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.SECRET_CHAT));
        assertTrue(KgramFeaturePolicy.shouldHide(Feature.CHANNEL));
        assertTrue("TG calls tab / recent calls stay hidden", KgramFeaturePolicy.shouldHide(Feature.CALL_LOG));
        assertTrue("TG invite-link join stays hidden", KgramFeaturePolicy.shouldHide(Feature.GROUP_INVITE));
        assertFalse("null is not a feature", KgramFeaturePolicy.shouldHide(null));
    }

    private static void testPlainTextIsNotBlocked() {
        assertNull(send(true, 42L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
    }

    private static void testPicturesAreNotBlocked() {
        assertNull("1:1 picture", send(true, 42L, false, true, true, false, false, false, false, false, false, false, false, false, false, false, false));
        assertNull("1:1 picture without caption", send(true, 42L, false, false, true, false, false, false, false, false, false, false, false, false, false, false, false));
        assertNull("group picture", send(true, -100L, false, false, true, false, false, false, false, false, false, false, false, false, false, false, false));
    }

    private static void testMediaAndExtrasAreBlocked() {
        assertNull("1:1 file document is wired", send(true, 42L, false, false, false, true, false, false, false, false, false, false, false, false, false, false, false));
        assertNull("1:1 path-as-file is wired", send(true, 42L, false, false, false, false, false, false, false, false, false, false, false, true, false, false, false));
        assertNull("1:1 voice note is wired", send(true, 42L, false, false, false, true, false, true, false, false, false, false, false, false, false, false, false));
        assertNull("group voice note is wired", send(true, -100L, false, false, false, true, false, true, false, false, false, false, false, false, false, false, false));
        assertEquals("round video stays blocked even if flagged voice", Feature.VIDEO,
                send(true, 42L, false, false, false, true, false, true, true, false, false, false, false, false, false, false, false));
        assertEquals(Feature.VIDEO, send(true, 42L, false, false, false, false, true, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.VIDEO, send(true, 42L, false, false, false, true, false, false, true, false, false, false, false, false, false, false, false));
        assertEquals(Feature.STICKER, send(true, 42L, false, false, false, true, false, false, false, true, false, false, false, false, false, false, false));
        assertEquals(Feature.LOCATION, send(true, 42L, false, false, false, false, false, false, false, false, true, false, false, false, false, false, false));
        assertEquals(Feature.POLL, send(true, 42L, false, true, false, false, false, false, false, false, false, true, false, false, false, false, false));
        assertEquals(Feature.OTHER, send(true, 42L, false, false, false, false, false, false, false, false, false, false, true, false, false, false, false));
    }

    private static void testGroupTextIsNotBlockedAndSecretEmptyAreBlocked() {
        assertNull("group text", send(true, -100L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.OTHER, send(true, 0L, false, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertNull("group file is wired",
                send(true, -100L, false, false, false, true, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.SECRET_CHAT, send(true, 99L, true, true, false, false, false, false, false, false, false, false, false, false, false, false, false));
        assertEquals(Feature.OTHER, send(true, 42L, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false));
    }

    private static void testOfficialBuildDoesNotBlock() {
        assertNull(send(false, -5L, true, false, true, true, true, true, true, true, true, true, true, true, true, true, true));
    }

    private static void testGroupCreatePickerStays() {
        assertNull("create OpenIM group stays", KgramFeaturePolicy.blockedGroupCreate(false, false, false, 0));
        assertEquals(Feature.CHANNEL, KgramFeaturePolicy.blockedGroupCreate(false, false, false, 2));
        assertNull("create OpenIM megagroup stays", KgramFeaturePolicy.blockedGroupCreate(false, false, false, 4));
        assertEquals("group call creation stays hidden", Feature.CALL_LOG, KgramFeaturePolicy.blockedGroupCreate(false, false, true, 0));
        assertNull("privacy picker stays", KgramFeaturePolicy.blockedGroupCreate(true, false, false, 0));
        assertNull("add-to-existing stays", KgramFeaturePolicy.blockedGroupCreate(false, true, false, 0));
    }

    private static void testMessagesAreChineseAndSpecific() {
        assertEquals("file is wired: no toast", "", KgramFeaturePolicy.unavailableMessage(Feature.FILE));
        assertEquals("voice is wired: no toast", "", KgramFeaturePolicy.unavailableMessage(Feature.VOICE));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.VIDEO).contains("视频"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.STICKER).contains("贴纸"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.LOCATION).contains("位置"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.POLL).contains("投票"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.GROUP_INVITE).contains("邀请链接"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.CHANNEL).contains("频道"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.SECRET_CHAT).contains("密聊"));
        assertTrue(KgramFeaturePolicy.unavailableMessage(Feature.CALL_LOG).contains("通话记录"));
        assertEquals("", KgramFeaturePolicy.unavailableMessage(Feature.TEXT));
        for (Feature f : Feature.values()) {
            if (KgramFeaturePolicy.isImplemented(f)) {
                assertEquals("wired feature has no toast: " + f, "", KgramFeaturePolicy.unavailableMessage(f));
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
        int bridge = head.indexOf("sendTextOpenIM");
        int policy = head.indexOf("kgramBlockedFeature");
        assertTrue("OpenIM bridge (text / picture / group) runs before the hide policy", bridge < policy);
        assertTrue("plain text still goes through OpenIM first when it is not blocked",
                head.contains("sendTextOpenIM"));

        String enter = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/ChatActivityEnterView.java");
        assertTrue("attach button visibility follows the IMAGE policy (wired: shown)",
                enter.contains("Feature.IMAGE") && enter.contains("kgramHideAttach"));
        assertTrue("voice and video notes are stopped before recording",
                enter.contains("KgramFeaturePolicy.Feature.VOICE")
                        && enter.contains("KgramFeaturePolicy.Feature.VIDEO"));
        assertTrue("sticker send is stopped in the input view",
                enter.contains("KgramFeaturePolicy.Feature.STICKER"));

        String chat = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java");
        assertTrue("attach menu follows the IMAGE policy (wired: opens)",
                chat.contains("KgramFeaturePolicy.Feature.IMAGE"));

        String voip = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/voip/VoIPHelper.java");
        assertTrue("VoIPHelper routes calls to LiveKit, not the hide policy",
                voip.contains("KgramLiveKitCalls.shouldHandleOpenImCalls()")
                        && !voip.contains("KgramFeaturePolicy"));

        String secret = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/SecretChatHelper.java");
        assertTrue("secret chat start is refused",
                secret.contains("KgramFeaturePolicy.Feature.SECRET_CHAT"));

        String dialogs = read(root, "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java");
        assertTrue("new group menu item follows the GROUP policy (wired: shown)",
                dialogs.contains("KgramFeaturePolicy.Feature.GROUP"));

        String profile = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java");
        assertTrue("profile hides secret chat",
                profile.contains("KgramFeaturePolicy.Feature.SECRET_CHAT"));

        String tabs = read(root, "TMessagesProj/src/main/java/org/telegram/ui/MainTabsActivity.java");
        assertTrue("TG calls tab / recent calls stay hidden via CALL_LOG",
                tabs.contains("KgramFeaturePolicy.Feature.CALL_LOG")
                        && !tabs.contains("KgramFeaturePolicy.Feature.CALL)"));

        String join = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/JoinGroupAlert.java");
        String invite = read(root, "TMessagesProj/src/main/java/org/telegram/ui/GroupInviteActivity.java");
        assertTrue("TG invite-link join / invite links stay hidden via GROUP_INVITE",
                join.contains("KgramFeaturePolicy.Feature.GROUP_INVITE")
                        && invite.contains("KgramFeaturePolicy.Feature.GROUP_INVITE"));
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
