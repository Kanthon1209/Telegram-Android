import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.telegram.messenger.kgram.KgramLiveKitPolicy;
import org.telegram.messenger.kgram.KgramServerConfig;

public class KgramLiveKitPolicyTest {
    public static void main(String[] args) throws Exception {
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

        directCallEntryPolicy();
        if (args.length > 0) {
            uiWiring(Paths.get(args[0]));
        }
        System.out.println("OK: all KgramLiveKitPolicy checks passed");
    }

    private static void expect(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    /**
     * 1:1 call entry visibility: OpenIM + LiveKit offers the entry for another real
     * user even without a Telegram UserFull (tgCallsAvailable == false).
     */
    private static void directCallEntryPolicy() {
        // OpenIM mode, LiveKit on, other user, no UserFull -> visible.
        expect(KgramLiveKitPolicy.directCallEntryVisible(true, true, false, true, false, false),
                "OpenIM 1:1 without UserFull shows the LiveKit call entry");
        expect(KgramLiveKitPolicy.directVideoCallEntryVisible(true, true, false, true, false, false, false),
                "OpenIM 1:1 without UserFull shows the LiveKit video call entry");
        // The product config really is OpenIM + LiveKit.
        expect(KgramLiveKitPolicy.directCallEntryVisible(
                        KgramServerConfig.USE_OPENIM_AUTH, KgramServerConfig.ENABLE_LIVEKIT_1V1,
                        false, true, false, false),
                "current kgram config shows the 1:1 call entry");

        // Hidden by the feature policy -> never shown.
        expect(!KgramLiveKitPolicy.directCallEntryVisible(true, true, true, true, false, true),
                "CALL hidden by feature policy wins");
        expect(!KgramLiveKitPolicy.directVideoCallEntryVisible(true, true, true, true, false, true, true),
                "CALL hidden by feature policy wins for video");

        // Groups / channels are not a 1:1 user -> no forced entry.
        expect(!KgramLiveKitPolicy.directCallEntryVisible(true, true, false, false, false, false),
                "group is not forced (group calls keep the not-ready hint)");

        // Self / saved / bots / secret chats are excluded from the override.
        expect(!KgramLiveKitPolicy.directCallEntryVisible(true, true, false, true, true, false),
                "excluded peer (self/bot/secret) is not forced");

        // Official Telegram keeps the UserFull rule.
        expect(!KgramLiveKitPolicy.directCallEntryVisible(false, true, false, true, false, false),
                "official TG without UserFull: hidden");
        expect(KgramLiveKitPolicy.directCallEntryVisible(false, true, false, true, false, true),
                "official TG with phone_calls_available: shown");
        // LiveKit off in OpenIM mode: fall back to the Telegram rule.
        expect(!KgramLiveKitPolicy.directCallEntryVisible(true, false, false, true, false, false),
                "LiveKit disabled: no override");

        // Video follows Telegram's video flag outside the override.
        expect(!KgramLiveKitPolicy.directVideoCallEntryVisible(false, true, false, true, false, true, false),
                "official TG: video needs video_calls_available");
        expect(KgramLiveKitPolicy.directVideoCallEntryVisible(false, true, false, true, false, true, true),
                "official TG: video shown when both flags set");
        expect(!KgramLiveKitPolicy.directVideoCallEntryVisible(false, true, false, true, false, false, true),
                "official TG: no video without the audio entry");
    }

    /** The chat and profile call entries must use the policy, and VoIP must stay on LiveKit. */
    private static void uiWiring(Path root) throws Exception {
        String chat = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java");
        expect(!chat.contains("userFull != null && userFull.phone_calls_available"),
                "ChatActivity call icon / menu no longer gated on UserFull.phone_calls_available");
        expect(!chat.contains("userInfo.phone_calls_available"),
                "ChatActivity userInfoDidLoad call update no longer gated on phone_calls_available");
        expect(count(chat, "kgramDirectCallEntryVisible(") >= 6,
                "ChatActivity routes its call-entry gates through the kgram policy");
        expect(chat.contains("kgramDirectVideoCallEntryVisible("),
                "ChatActivity video-call entry uses the kgram policy");

        String profile = read(root, "TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java");
        expect(!profile.contains("if (userInfo != null && userInfo.phone_calls_available"),
                "ProfileActivity call buttons / phone long-press no longer gated on UserFull.phone_calls_available");
        expect(profile.contains("if (kgramDirectCallEntryVisible(user, userInfo)) {"),
                "ProfileActivity call buttons use the kgram policy");

        String voip = read(root, "TMessagesProj/src/main/java/org/telegram/ui/Components/voip/VoIPHelper.java");
        expect(voip.contains("KgramLiveKitCalls.shouldHandleOpenImCalls()")
                        && voip.contains("KgramLiveKitCalls.startOutgoing1v1("),
                "1:1 calls still routed to LiveKit");
        expect(voip.contains("KgramLiveKitCalls.notifyGroupCallNotReady("),
                "group calls still show the not-ready hint");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static String read(Path root, String rel) throws Exception {
        Path p = root.resolve(rel);
        if (!Files.exists(p)) {
            throw new AssertionError("missing file " + p);
        }
        return Files.readString(p, StandardCharsets.UTF_8);
    }
}
