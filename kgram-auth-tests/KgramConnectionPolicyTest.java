import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.telegram.messenger.kgram.KgramConnectionPolicy;
import org.telegram.messenger.kgram.KgramConnectionPolicy.Phase;

/**
 * kgram #9: connection chrome follows the OpenIM socket, and a paused MTProto
 * stack cannot paint "waiting for network" while the device is online.
 */
public final class KgramConnectionPolicyTest {
    public static void main(String[] args) throws Exception {
        testConstantsMatchTelegram();
        testConnectedWhenSocketOpen();
        testConnectingAndReconnectingWhileOnline();
        testWaitingOnlyWhenRadioIsDown();
        testIdleAndStoppedDoNotPaintFailure();
        testNativeSpamDoesNotLeak();
        testUnknownNetworkIsNotWaiting();
        testOfficialBuildPassesNativeThrough();
        testNeverEmitsProxyState();
        if (args.length > 0 && args[0] != null && args[0].length() > 0) {
            testWiring(Path.of(args[0]));
        }
        System.out.println("OK: all KgramConnectionPolicy checks passed");
    }

    private static void testConstantsMatchTelegram() {
        assertEquals(1, KgramConnectionPolicy.CONNECTING);
        assertEquals(2, KgramConnectionPolicy.WAITING_FOR_NETWORK);
        assertEquals(3, KgramConnectionPolicy.CONNECTED);
        assertEquals(4, KgramConnectionPolicy.CONNECTING_TO_PROXY);
        assertEquals(5, KgramConnectionPolicy.UPDATING);
    }

    private static void testConnectedWhenSocketOpen() {
        assertEquals(KgramConnectionPolicy.CONNECTED,
                KgramConnectionPolicy.uiState(true, Phase.CONNECTED));
        assertEquals(KgramConnectionPolicy.CONNECTED,
                KgramConnectionPolicy.resolve(true, true, Phase.CONNECTED, KgramConnectionPolicy.WAITING_FOR_NETWORK));
    }

    private static void testConnectingAndReconnectingWhileOnline() {
        assertEquals("in-flight handshake is Connecting",
                KgramConnectionPolicy.CONNECTING,
                KgramConnectionPolicy.uiState(true, Phase.CONNECTING));
        assertEquals("backoff retry is Updating, not WaitingForNetwork",
                KgramConnectionPolicy.UPDATING,
                KgramConnectionPolicy.uiState(true, Phase.RECONNECTING));
    }

    private static void testWaitingOnlyWhenRadioIsDown() {
        assertEquals(KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.uiState(false, Phase.CONNECTING));
        assertEquals(KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.uiState(false, Phase.RECONNECTING));
        assertEquals(KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.uiState(false, Phase.CONNECTED));
    }

    private static void testIdleAndStoppedDoNotPaintFailure() {
        for (boolean online : new boolean[] {true, false}) {
            assertEquals(KgramConnectionPolicy.CONNECTED,
                    KgramConnectionPolicy.uiState(online, Phase.IDLE));
            assertEquals(KgramConnectionPolicy.CONNECTED,
                    KgramConnectionPolicy.uiState(online, Phase.STOPPED));
            assertEquals(KgramConnectionPolicy.CONNECTED,
                    KgramConnectionPolicy.uiState(online, null));
        }
    }

    private static void testNativeSpamDoesNotLeak() {
        int[] nativeSpam = {
                KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.CONNECTING,
                KgramConnectionPolicy.CONNECTING_TO_PROXY,
                KgramConnectionPolicy.CONNECTED,
                KgramConnectionPolicy.UPDATING
        };
        for (int nativeState : nativeSpam) {
            assertEquals("online connecting must ignore native " + nativeState,
                    KgramConnectionPolicy.CONNECTING,
                    KgramConnectionPolicy.resolve(true, true, Phase.CONNECTING, nativeState));
            assertEquals("online reconnect must ignore native " + nativeState,
                    KgramConnectionPolicy.UPDATING,
                    KgramConnectionPolicy.resolve(true, true, Phase.RECONNECTING, nativeState));
            assertEquals("open socket must ignore native " + nativeState,
                    KgramConnectionPolicy.CONNECTED,
                    KgramConnectionPolicy.resolve(true, true, Phase.CONNECTED, nativeState));
            assertFalse(KgramConnectionPolicy.suppressTitleOverlay(true, KgramConnectionPolicy.CONNECTING));
            assertFalse(KgramConnectionPolicy.suppressTitleOverlay(true, KgramConnectionPolicy.WAITING_FOR_NETWORK));
            assertFalse(KgramConnectionPolicy.suppressTitleOverlay(true, KgramConnectionPolicy.UPDATING));
            assertTrue(KgramConnectionPolicy.suppressTitleOverlay(true, KgramConnectionPolicy.CONNECTING_TO_PROXY));
            assertFalse(KgramConnectionPolicy.suppressTitleOverlay(false, KgramConnectionPolicy.CONNECTING_TO_PROXY));
        }
    }

    private static void testUnknownNetworkIsNotWaiting() {
        assertTrue(KgramConnectionPolicy.effectiveOnline(false, true));
        assertTrue(KgramConnectionPolicy.effectiveOnline(true, false));
        assertFalse(KgramConnectionPolicy.effectiveOnline(false, false));
        boolean unknownAsOnline = KgramConnectionPolicy.effectiveOnline(false, true);
        assertEquals(KgramConnectionPolicy.CONNECTING,
                KgramConnectionPolicy.uiState(unknownAsOnline, Phase.CONNECTING));
        assertEquals(KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.uiState(KgramConnectionPolicy.effectiveOnline(false, false), Phase.RECONNECTING));
    }

    private static void testOfficialBuildPassesNativeThrough() {
        assertEquals(KgramConnectionPolicy.WAITING_FOR_NETWORK,
                KgramConnectionPolicy.resolve(false, true, Phase.CONNECTED, KgramConnectionPolicy.WAITING_FOR_NETWORK));
        assertEquals(KgramConnectionPolicy.CONNECTING_TO_PROXY,
                KgramConnectionPolicy.resolve(false, true, Phase.CONNECTED, KgramConnectionPolicy.CONNECTING_TO_PROXY));
    }

    private static void testNeverEmitsProxyState() {
        for (Phase phase : Phase.values()) {
            assertFalse(KgramConnectionPolicy.uiState(true, phase) == KgramConnectionPolicy.CONNECTING_TO_PROXY);
            assertFalse(KgramConnectionPolicy.uiState(false, phase) == KgramConnectionPolicy.CONNECTING_TO_PROXY);
        }
    }

    private static void testWiring(Path root) throws Exception {
        String connections = read(root, "TMessagesProj/src/main/java/org/telegram/tgnet/ConnectionsManager.java");
        String getState = methodBody(connections, "public int getConnectionState()");
        assertTrue("OpenIM getConnectionState returns the policy-driven field",
                getState.contains("kgramBlocksTelegramDc()") && getState.contains("return connectionState"));
        assertFalse("OpenIM getConnectionState must not force Connected",
                getState.contains("return ConnectionStateConnected"));

        String nativeCb = methodBody(connections, "public static void onConnectionStateChanged");
        int guard = nativeCb.indexOf("kgramBlocksTelegramDc()");
        int assign = nativeCb.indexOf("connectionState = state");
        assertTrue("native callback ignores OpenIM", guard >= 0 && nativeCb.contains("return;"));
        assertTrue("native assign happens only after the OpenIM guard", guard >= 0 && assign > guard);

        assertTrue("UI state is computed by KgramConnectionPolicy",
                connections.contains("KgramConnectionPolicy.uiState")
                        && connections.contains("KgramConnectionPolicy.effectiveOnline"));

        String launch = read(root, "TMessagesProj/src/main/java/org/telegram/ui/LaunchActivity.java");
        String launchUpdate = methodBody(launch, "private void updateCurrentConnectionState");
        assertFalse("dialogs title must not be forced Connected in OpenIM mode",
                launchUpdate.contains("ConnectionStateConnected"));
        assertTrue("OpenIM connecting must not open the Telegram proxy list",
                launchUpdate.contains("USE_OPENIM_AUTH"));

        String avatar = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/ChatAvatarContainer.java");
        assertFalse("chat subtitle must not hardcode Connected",
                avatar.contains("? ConnectionsManager.ConnectionStateConnected"));
        String avatarUpdate = methodBody(avatar, "private void updateCurrentConnectionState()");
        assertTrue("chat subtitle still paints Waiting / Connecting / Updating",
                avatarUpdate.contains("WaitingForNetwork")
                        && avatarUpdate.contains("ConnectionStateConnecting")
                        && avatarUpdate.contains("ConnectionStateUpdating"));
        assertFalse("chat subtitle must not short-circuit to Connected",
                avatarUpdate.contains("currentConnectionState = ConnectionsManager.ConnectionStateConnected"));

        String dialogs = read(root, "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java");
        String overlay = methodBody(dialogs, "public void setTitleOverlayText");
        assertFalse("dialogs overlay must show Connecting",
                overlay.contains("R.string.Connecting\n") || overlay.contains("R.string.Connecting)")
                        || overlay.contains("R.string.WaitingForNetwork")
                        || overlay.contains("R.string.Updating"));
        assertTrue("proxy overlay stays suppressed",
                overlay.contains("ConnectingToProxy"));

        String ws = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMWebSocket.java");
        assertTrue("socket publishes connect / reconnect phases",
                ws.contains("setPhase(KgramConnectionPolicy.Phase.CONNECTING)")
                        && ws.contains("setPhase(KgramConnectionPolicy.Phase.CONNECTED)")
                        && ws.contains("setPhase(KgramConnectionPolicy.Phase.RECONNECTING)")
                        && ws.contains("setPhase(KgramConnectionPolicy.Phase.STOPPED)")
                        && ws.contains("onConnectionPhase"));

        String bridge = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramTgBridge.java");
        assertTrue("bridge pushes socket phase into ConnectionsManager",
                bridge.contains("onConnectionPhase") && bridge.contains("refreshOpenImConnectionState"));
        assertFalse("bridge connect path must not force the UI connected",
                bridge.contains("forceOpenImUiConnected"));
    }

    private static String methodBody(String source, String signature) {
        int idx = source.indexOf(signature);
        if (idx < 0) {
            fail("missing " + signature);
            return "";
        }
        int end = source.indexOf("\n    public ", idx + signature.length());
        int end2 = source.indexOf("\n    private ", idx + signature.length());
        int end3 = source.indexOf("\n    protected ", idx + signature.length());
        int cut = source.length();
        if (end > idx) cut = Math.min(cut, end);
        if (end2 > idx) cut = Math.min(cut, end2);
        if (end3 > idx) cut = Math.min(cut, end3);
        if (cut - idx > 4000) {
            cut = idx + 4000;
        }
        return source.substring(idx, cut);
    }

    private static String read(Path root, String rel) throws Exception {
        Path p = root.resolve(rel);
        if (!Files.exists(p)) {
            fail("missing file " + p);
            return "";
        }
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static void assertEquals(int expected, int actual) {
        assertEquals("values differ", expected, actual);
    }

    private static void assertEquals(String msg, int expected, int actual) {
        if (expected != actual) {
            fail(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(String msg, boolean cond) {
        if (!cond) fail(msg);
    }

    private static void assertFalse(String msg, boolean cond) {
        if (cond) fail(msg);
    }

    private static void assertTrue(boolean cond) {
        assertTrue("expected true", cond);
    }

    private static void assertFalse(boolean cond) {
        assertFalse("expected false", cond);
    }

    private static void fail(String msg) {
        throw new AssertionError(msg);
    }
}
