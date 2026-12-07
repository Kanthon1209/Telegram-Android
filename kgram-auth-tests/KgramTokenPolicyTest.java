import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.telegram.messenger.kgram.KgramTokenPolicy;

/**
 * Targeted checks for issue 5: expired/invalid IM tokens must force a
 * re-login, and must not be silently refreshed (no stored password / refresh
 * token, no client-side admin get_user_token).
 *
 * When a repo root is passed, also check the hooks stayed on the current
 * REST and WSS paths (serialized uplink send and history pull must remain).
 */
public final class KgramTokenPolicyTest {
    public static void main(String[] args) throws Exception {
        testExpiredAndInvalidCodesRequireReLogin();
        testNonAuthErrorsDoNotRequireReLogin();
        testSilentRefreshUnavailable();
        if (args.length > 0 && args[0] != null && args[0].length() > 0) {
            testWiringOnCurrentTip(Path.of(args[0]));
        }
        System.out.println("OK: all KgramTokenPolicy checks passed");
    }

    private static void testExpiredAndInvalidCodesRequireReLogin() {
        int[] codes = {401, 1501, 1502, 1503, 1504, 1505, 1506, 1507};
        for (int code : codes) {
            assertTrue("errCode " + code + " must require re-login",
                    KgramTokenPolicy.requiresReLogin(code));
        }
    }

    private static void testNonAuthErrorsDoNotRequireReLogin() {
        int[] codes = {0, -1, 1001, 1303, 403, 404, 500, 1499, 1508};
        for (int code : codes) {
            assertFalse("errCode " + code + " must not be treated as token expiry",
                    KgramTokenPolicy.requiresReLogin(code));
        }
    }

    private static void testSilentRefreshUnavailable() {
        assertFalse("do not silently refresh without a stored credential",
                KgramTokenPolicy.canSilentRefresh());
    }

    /**
     * The token-expiry commit was written before WSS uplink and history
     * gap-fill. These checks lock the re-login hooks onto that later code
     * instead of letting a cherry-pick restore the old reconnect-on-kick path.
     */
    private static void testWiringOnCurrentTip(Path root) throws Exception {
        String im = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMImClient.java");
        assertTrue("REST post() must notify on auth expiry",
                im.contains("notifyIfAuthExpired")
                        && im.contains("return notifyIfAuthExpired(raw)"));
        assertTrue("history range pull must stay on the tip",
                im.contains("pullHistoryRange"));
        assertFalse("client must not call admin get_user_token",
                im.contains("get_user_token"));

        String ws = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMWebSocket.java");
        assertTrue("WSS text uplink must stay",
                ws.contains("sendTextMessage") && ws.contains("WS_SEND_MSG = 1003"));
        assertTrue("WS payload must consult the token policy",
                ws.contains("KgramTokenPolicy.requiresReLogin"));
        int kick = ws.indexOf("if (reqId == WS_KICK)");
        assertTrue("kick handler must exist", kick >= 0);
        String kickBody = ws.substring(kick, Math.min(ws.length(), kick + 350));
        assertTrue("kicked socket must take the re-login path",
                kickBody.contains("KgramSessionExpiry.handleFromBackground")
                        && kickBody.contains("ERR_TOKEN_KICKED"));
        assertFalse("kicked socket must not reconnect",
                kickBody.contains("scheduleReconnect"));

        String session = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramSession.java");
        assertTrue("save() must reset the expiry latch",
                session.contains("KgramSessionExpiry.resetAfterLogin()"));

        String expiry = read(root, "TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramSessionExpiry.java");
        assertTrue("expiry toast must ask the user to log in again",
                expiry.contains("登录已过期，请重新登录"));
        assertTrue("expiry must clear session and stop WS/push",
                expiry.contains("KgramSession.clear")
                        && expiry.contains("KgramTgBridge.clearActivation()"));
        assertTrue("expiry must relaunch with kgram_force_login and a new task",
                expiry.contains("kgram_force_login")
                        && expiry.contains("FLAG_ACTIVITY_NEW_TASK")
                        && expiry.contains("FLAG_ACTIVITY_CLEAR_TASK"));
        assertFalse("expiry must not call admin get_user_token",
                expiry.contains("get_user_token"));
    }

    private static String read(Path root, String rel) throws Exception {
        Path p = root.resolve(rel);
        if (!Files.exists(p)) {
            throw new AssertionError("missing file " + p);
        }
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static void assertTrue(String msg, boolean v) {
        if (!v) {
            throw new AssertionError(msg);
        }
    }

    private static void assertFalse(String msg, boolean v) {
        if (v) {
            throw new AssertionError(msg);
        }
    }
}
