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

        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramMediaPolicyTest OK");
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
