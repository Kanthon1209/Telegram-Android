package org.telegram.messenger.kgram;

/**
 * OpenIM keeps one session in the global {@link KgramServerConfig#PREFS}
 * bag, and the bridge always reads {@code UserConfig.selectedAccount}.
 * A second Telegram account would overwrite or mix that session.
 *
 * <p>While OpenIM auth is on, "add account" stays on screen but must not
 * open another login. No Android types, so the decision can be checked
 * on a plain JVM.
 */
public final class KgramAccountPolicy {
    private KgramAccountPolicy() {}

    public static boolean allowAddAccount(boolean openImAuth) {
        return !openImAuth;
    }

    /** This build: add-account is off when {@link KgramServerConfig#USE_OPENIM_AUTH} is on. */
    public static boolean allowAddAccount() {
        return allowAddAccount(KgramServerConfig.USE_OPENIM_AUTH);
    }

    /** Short explanation shown when the user taps an add-account entry. */
    public static String blockedMessage() {
        return "当前只支持一个账号，再添加会覆盖已登录的会话。";
    }
}
