import org.telegram.messenger.kgram.KgramLiveKitPolicy;
import org.telegram.messenger.kgram.KgramServerConfig;

public class KgramLiveKitPolicyTest {
    public static void main(String[] args) {
        String r1 = KgramLiveKitPolicy.roomNameForPair("100", "200");
        String r2 = KgramLiveKitPolicy.roomNameForPair("200", "100");
        expect(r1.equals(r2), "room name must be order-independent");
        expect(r1.equals("kgram_1v1_100_200"), "room name format");
        expect(KgramLiveKitPolicy.roomNameForPair("", "1").isEmpty(), "empty peer rejected");

        String invite = KgramLiveKitPolicy.buildInviteText("kgram_1v1_100_200", true, "100");
        expect(KgramLiveKitPolicy.isInviteText(invite), "invite prefix");
        KgramLiveKitPolicy.Invite inv = KgramLiveKitPolicy.parseInvite(invite);
        expect(inv.ok, "invite parse ok");
        expect("kgram_1v1_100_200".equals(inv.room), "invite room");
        expect(inv.video, "invite video");
        expect("100".equals(inv.fromUserID), "invite from");

        String url = KgramLiveKitPolicy.resolveServerUrl("ws://127.0.0.1:7880", KgramServerConfig.LIVEKIT_URL_FALLBACK);
        expect(KgramServerConfig.LIVEKIT_URL_FALLBACK.equals(url), "loopback rewritten");
        String keep = KgramLiveKitPolicy.resolveServerUrl("ws://8.136.150.149:7880", "ws://fallback");
        expect("ws://8.136.150.149:7880".equals(keep), "public url kept");
        expect(KgramLiveKitPolicy.resolveServerUrl("", "ws://fb").equals("ws://fb"), "empty uses fallback");

        expect(KgramServerConfig.ENABLE_LIVEKIT_1V1, "livekit enabled flag");
        System.out.println("OK: all KgramLiveKitPolicy checks passed");
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
