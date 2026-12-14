package org.telegram.messenger.kgram;

/**
 * Maps the OpenIM WebSocket lifecycle plus device network availability onto
 * Telegram's connection-state integers (same values as
 * {@code ConnectionsManager.ConnectionState*}).
 *
 * <p>OpenIM mode pauses MTProto. The native stack then reports
 * {@link #WAITING_FOR_NETWORK} even when the device is online, which the UI
 * used to paint as a meaningless "waiting for network" flicker — and the
 * previous workaround was to force {@link #CONNECTED} forever. This policy
 * is the replacement: the UI follows the real socket, and
 * {@link #WAITING_FOR_NETWORK} is reserved for a device that is actually
 * offline while a session is trying to stay up.
 *
 * <p>No Android types, so the decisions can be checked on a plain JVM.
 */
public final class KgramConnectionPolicy {
    private KgramConnectionPolicy() {}

    /** Same integers as {@code ConnectionsManager}. */
    public static final int CONNECTING = 1;
    public static final int WAITING_FOR_NETWORK = 2;
    public static final int CONNECTED = 3;
    public static final int CONNECTING_TO_PROXY = 4;
    public static final int UPDATING = 5;

    /**
     * Lifecycle of {@code OpenIMWebSocket}, independent of radio state.
     * Network is applied separately in {@link #uiState}.
     */
    public enum Phase {
        /** No session, or the socket has not been asked to connect. */
        IDLE,
        /** A connect attempt is in flight (first connect or a retry). */
        CONNECTING,
        /** The socket is open. */
        CONNECTED,
        /** The socket dropped or the attempt failed; a retry is scheduled. */
        RECONNECTING,
        /**
         * Explicit {@code stop()} (logout). Do not paint a failure: the
         * login screen is not "waiting for network".
         */
        STOPPED
    }

    /**
     * {@code ApplicationLoader.isNetworkOnline()} is the realtime probe and
     * returns false when no active network has been published yet.
     * {@code isNetworkOnlineFast()} returns true in that unknown case.
     * Unknown must count as online so startup does not flicker
     * "waiting for network". A real offline device is false on both.
     */
    public static boolean effectiveOnline(boolean realtimeOnline, boolean fastOnline) {
        return realtimeOnline || fastOnline;
    }

    /**
     * UI state while OpenIM owns the transport.
     *
     * <ul>
     *   <li>{@link Phase#IDLE} / {@link Phase#STOPPED}: no overlay
     *       ({@link #CONNECTED}), even if the radio is down</li>
     *   <li>radio down while a session is active: {@link #WAITING_FOR_NETWORK}</li>
     *   <li>{@link Phase#CONNECTING}: {@link #CONNECTING}</li>
     *   <li>{@link Phase#RECONNECTING}: {@link #UPDATING} (backoff; not the
     *       MTProto "waiting for network" string)</li>
     *   <li>{@link Phase#CONNECTED}: {@link #CONNECTED}</li>
     * </ul>
     *
     * Never returns {@link #CONNECTING_TO_PROXY}. That overlay opens the
     * Telegram proxy list and does not describe the gateway.
     */
    public static int uiState(boolean networkOnline, Phase phase) {
        if (phase == null || phase == Phase.IDLE || phase == Phase.STOPPED) {
            return CONNECTED;
        }
        if (!networkOnline) {
            return WAITING_FOR_NETWORK;
        }
        switch (phase) {
            case CONNECTED:
                return CONNECTED;
            case CONNECTING:
                return CONNECTING;
            case RECONNECTING:
                return UPDATING;
            default:
                return CONNECTED;
        }
    }

    /**
     * OpenIM ignores the native MTProto state entirely, including a stream of
     * {@link #WAITING_FOR_NETWORK} / {@link #CONNECTING_TO_PROXY} callbacks.
     * Official builds pass {@code nativeState} through.
     */
    public static int resolve(boolean openImMode, boolean networkOnline, Phase phase, int nativeState) {
        if (!openImMode) {
            return nativeState;
        }
        return uiState(networkOnline, phase);
    }

    /** Proxy title overlays are meaningless for the OpenIM gateway. */
    public static boolean suppressTitleOverlay(boolean openImMode, int state) {
        return openImMode && state == CONNECTING_TO_PROXY;
    }
}
