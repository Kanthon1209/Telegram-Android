import java.util.Objects;

import org.telegram.messenger.kgram.KgramTokenPolicy;

/**
 * Targeted checks for issue 5, updated for the follow-up request
 * "登录token过期失效关掉": automatic forced re-login on expired/invalid IM
 * tokens is DISABLED by default. Token auth error codes are still recognised
 * (for logging), and tokens are still not silently refreshed.
 */
public final class KgramTokenPolicyTest {
    public static void main(String[] args) {
        testAutoReLoginDisabledByDefault();
        testExpiredAndInvalidCodesRecognisedButDoNotRequireReLogin();
        testNonAuthErrorsDoNotRequireReLogin();
        testSilentRefreshUnavailable();
        System.out.println("OK: all KgramTokenPolicy checks passed");
    }

    private static void testAutoReLoginDisabledByDefault() {
        assertFalse("auto re-login on token expiry must be turned off",
                KgramTokenPolicy.AUTO_RELOGIN_ON_TOKEN_EXPIRY_ENABLED);
    }

    private static void testExpiredAndInvalidCodesRecognisedButDoNotRequireReLogin() {
        int[] codes = {401, 1501, 1502, 1503, 1504, 1505, 1506, 1507};
        for (int code : codes) {
            assertTrue("errCode " + code + " is still a token auth error",
                    KgramTokenPolicy.isTokenAuthError(code));
            assertFalse("errCode " + code + " must not force re-login (disabled)",
                    KgramTokenPolicy.requiresReLogin(code));
        }
    }

    private static void testNonAuthErrorsDoNotRequireReLogin() {
        int[] codes = {0, -1, 1001, 1303, 403, 404, 500, 1499, 1508};
        for (int code : codes) {
            assertFalse("errCode " + code + " must not be treated as token expiry",
                    KgramTokenPolicy.isTokenAuthError(code));
            assertFalse("errCode " + code + " must not force re-login",
                    KgramTokenPolicy.requiresReLogin(code));
        }
    }

    private static void testSilentRefreshUnavailable() {
        assertFalse("do not silently refresh without a stored credential",
                KgramTokenPolicy.canSilentRefresh());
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
