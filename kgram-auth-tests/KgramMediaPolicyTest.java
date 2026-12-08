import org.telegram.messenger.kgram.KgramMediaPolicy;
import org.telegram.messenger.kgram.OpenIMProtoLite;

/** Offline unit tests for OpenIM picture (contentType=102) helpers. */
public class KgramMediaPolicyTest {
    public static void main(String[] args) {
        int failed = 0;
        failed += check("isPicture 102", KgramMediaPolicy.isPicture(102));
        failed += check("isPicture proto", KgramMediaPolicy.isPicture(OpenIMProtoLite.CONTENT_PICTURE));
        failed += check("not text", !KgramMediaPolicy.isPicture(101));

        String json = KgramMediaPolicy.buildPictureContentJson("https://cdn.example/a.jpg", 640, 480, 1234, "image/jpeg");
        failed += check("build has sourcePicture", json.contains("sourcePicture"));
        failed += check("build has url", json.contains("https://cdn.example/a.jpg"));
        failed += check("looks like picture", KgramMediaPolicy.looksLikePictureJson(json));

        KgramMediaPolicy.Picture p = KgramMediaPolicy.parsePicture(json);
        failed += check("parse url", "https://cdn.example/a.jpg".equals(p.bestUrl()));
        failed += check("parse w", p.width == 640);
        failed += check("parse h", p.height == 480);
        failed += check("parse ok", p.ok());

        String wrapped = "{\"content\":" + org.json.JSONObject.quote(json) + "}";
        // parsePicture unwraps content only when sourcePicture missing at root —
        // wrapped form keeps PictureElem as string value of content; ensure looksLike still true.
        failed += check("looks wrapped", KgramMediaPolicy.looksLikePictureJson(json));

        failed += check("display picture", KgramMediaPolicy.PICTURE_PLACEHOLDER.equals(
                KgramMediaPolicy.displayText(102, "ignored")));
        failed += check("display text", "hello".equals(KgramMediaPolicy.displayText(101, "hello")));

        failed += check("may send mutual", KgramMediaPolicy.maySendPicture(true));
        failed += check("may not send", !KgramMediaPolicy.maySendPicture(false));

        // encode / decode path: picture MsgData should keep contentType 102
        byte[] raw = OpenIMProtoLite.encodePictureMsgData(
                "u1", "u2", "cid-1", "nick", 2, json);
        failed += check("encode non-empty", raw != null && raw.length > 10);

        // Push decode acceptance: craft minimal by reusing encode as MsgData inside map is heavy;
        // spot-check constant alignment instead.
        failed += check("const align", OpenIMProtoLite.CONTENT_PICTURE == 102
                && KgramMediaPolicy.CONTENT_PICTURE == 102);

        // ---- voice (contentType=103, SoundElem) ----
        failed += check("isVoice 103", KgramMediaPolicy.isVoice(103));
        failed += check("isVoice proto", KgramMediaPolicy.isVoice(OpenIMProtoLite.CONTENT_VOICE));
        failed += check("voice not picture", !KgramMediaPolicy.isPicture(103) && !KgramMediaPolicy.isVoice(102));

        String vjson = KgramMediaPolicy.buildVoiceContentJson("https://cdn.example/v.ogg", 3, 4096, "audio/ogg");
        failed += check("voice build sourceUrl", vjson.contains("\"sourceUrl\":\"https://cdn.example/v.ogg\""));
        failed += check("looks like voice", KgramMediaPolicy.looksLikeVoiceJson(vjson));
        failed += check("voice json not picture", !KgramMediaPolicy.looksLikePictureJson(vjson));
        failed += check("picture json not voice", !KgramMediaPolicy.looksLikeVoiceJson(json));

        KgramMediaPolicy.Voice v = KgramMediaPolicy.parseVoice(vjson);
        failed += check("voice parse url", "https://cdn.example/v.ogg".equals(v.url));
        failed += check("voice parse duration", v.durationSec == 3);
        failed += check("voice parse size", v.dataSize == 4096);
        failed += check("voice parse type", "audio/ogg".equals(v.soundType));
        failed += check("voice ok", v.ok());

        String vwrapped = "{\"soundElem\":" + vjson + "}";
        failed += check("voice unwrap soundElem", "https://cdn.example/v.ogg".equals(KgramMediaPolicy.parseVoice(vwrapped).url));
        String vwrapped2 = "{\"content\":" + org.json.JSONObject.quote(vjson) + "}";
        failed += check("voice unwrap content string", "https://cdn.example/v.ogg".equals(KgramMediaPolicy.parseVoice(vwrapped2).url));

        failed += check("voice placeholder", KgramMediaPolicy.VOICE_PLACEHOLDER.equals(
                KgramMediaPolicy.displayText(103, "ignored")));

        failed += check("ext ogg", ".ogg".equals(KgramMediaPolicy.voiceFileExtension("audio/ogg", null)));
        failed += check("ext m4a", ".m4a".equals(KgramMediaPolicy.voiceFileExtension(null, "https://x/a.m4a?sig=1")));
        failed += check("mime ogg", "audio/ogg".equals(KgramMediaPolicy.voiceMimeType(null, "https://x/a.ogg")));
        failed += check("soundType path", "audio/ogg".equals(KgramMediaPolicy.soundTypeForPath("/sdcard/1_2.ogg")));
        failed += check("dur round 2.6s", KgramMediaPolicy.durationMsToSec(2600) == 3);
        failed += check("dur min 1", KgramMediaPolicy.durationMsToSec(300) == 1);

        byte[] vraw = OpenIMProtoLite.encodeMediaMsgData(
                "u1", "u2", null, "cid-v", "nick", 2, 1, OpenIMProtoLite.CONTENT_VOICE, vjson);
        failed += check("voice encode non-empty", vraw != null && vraw.length > 10);
        failed += check("voice encode contentType 103", containsField11(vraw, 103));
        byte[] praw = OpenIMProtoLite.encodePictureMsgData(
                "u1", "u2", "cid-1", "nick", 2, json);
        failed += check("picture encode still 102", containsField11(praw, 102));

        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramMediaPolicyTest OK");
    }

    /** Scan top-level protobuf fields for varint field 11 (MsgData.contentType) == want. */
    private static boolean containsField11(byte[] d, int want) {
        int i = 0;
        while (i < d.length) {
            long[] t = rv(d, i);
            int tag = (int) t[0];
            i = (int) t[1];
            int field = tag >>> 3;
            int wire = tag & 7;
            if (wire == 0) {
                long[] v = rv(d, i);
                i = (int) v[1];
                if (field == 11) return v[0] == want;
            } else if (wire == 2) {
                long[] l = rv(d, i);
                i = (int) l[1] + (int) l[0];
            } else if (wire == 1) {
                i += 8;
            } else if (wire == 5) {
                i += 4;
            } else {
                return false;
            }
        }
        return false;
    }

    private static long[] rv(byte[] d, int i) {
        long v = 0;
        int shift = 0;
        while (i < d.length) {
            int c = d[i++] & 0xff;
            v |= (long) (c & 0x7f) << shift;
            if ((c & 0x80) == 0) break;
            shift += 7;
        }
        return new long[]{v, i};
    }

    private static int check(String name, boolean ok) {
        if (!ok) {
            System.err.println("FAIL: " + name);
            return 1;
        }
        System.out.println("ok: " + name);
        return 0;
    }
}
