import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.telegram.messenger.kgram.KgramAccountPolicy;
import org.telegram.messenger.kgram.KgramServerConfig;

/**
 * kgram #10: OpenIM keeps a single global session. Add-account entries stay
 * tappable but must not open another login.
 */
public final class KgramAccountPolicyTest {
    public static void main(String[] args) throws Exception {
        testDecision();
        testMessage();
        if (args.length > 0 && args[0] != null && args[0].length() > 0) {
            testWiring(Path.of(args[0]));
        }
        System.out.println("OK: all KgramAccountPolicy checks passed");
    }

    private static void testDecision() {
        assertFalse(KgramAccountPolicy.allowAddAccount(true));
        assertTrue(KgramAccountPolicy.allowAddAccount(false));
        assertTrue("this build uses OpenIM auth", KgramServerConfig.USE_OPENIM_AUTH);
        assertFalse("demo build must not add a second account", KgramAccountPolicy.allowAddAccount());
    }

    private static void testMessage() {
        String msg = KgramAccountPolicy.blockedMessage();
        assertTrue("explanation is non-empty", msg != null && msg.length() > 0);
        assertTrue("explanation mentions the single account", msg.contains("账号"));
        assertTrue("explanation says the session would be overwritten", msg.contains("覆盖"));
    }

    private static void testWiring(Path root) throws Exception {
        String[] files = {
                "TMessagesProj/src/main/java/org/telegram/ui/MainTabsActivity.java",
                "TMessagesProj/src/main/java/org/telegram/ui/UserInfoActivity.java",
                "TMessagesProj/src/main/java/org/telegram/ui/LogoutActivity.java",
                "TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java"
        };
        for (String rel : files) {
            String src = read(root, rel);
            assertTrue(rel + " consults allowAddAccount", src.contains("KgramAccountPolicy.allowAddAccount()"));
            assertTrue(rel + " shows blockedMessage", src.contains("KgramAccountPolicy.blockedMessage()"));
            int guard = src.indexOf("KgramAccountPolicy.allowAddAccount()");
            int login = src.indexOf("new LoginActivity(", guard);
            assertTrue(rel + " guards LoginActivity behind the policy", guard >= 0 && login > guard);
        }
    }

    private static String read(Path root, String rel) throws Exception {
        Path p = root.resolve(rel);
        if (!Files.exists(p)) {
            fail("missing file " + p);
            return "";
        }
        return Files.readString(p, StandardCharsets.UTF_8);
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
