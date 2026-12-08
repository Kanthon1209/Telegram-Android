import org.telegram.messenger.kgram.KgramFaceUrlPolicy;

/** Offline unit tests for OpenIM faceURL → TG photo identity (kgram #8). */
public class KgramFaceUrlPolicyTest {
    public static void main(String[] args) {
        int failed = 0;
        failed += check("reject null", !KgramFaceUrlPolicy.hasFaceUrl(null));
        failed += check("reject empty", !KgramFaceUrlPolicy.hasFaceUrl(""));
        failed += check("reject blank", !KgramFaceUrlPolicy.hasFaceUrl("   "));
        failed += check("reject relative", !KgramFaceUrlPolicy.hasFaceUrl("/avatar.png"));
        failed += check("accept http", KgramFaceUrlPolicy.hasFaceUrl("http://cdn.example/a.jpg"));
        failed += check("accept https", KgramFaceUrlPolicy.hasFaceUrl("https://cdn.example/a.jpg"));

        String url = "https://cdn.example/user/42.png";
        long id = KgramFaceUrlPolicy.photoIdForUrl(url);
        failed += check("photoId non-zero", id > 0);
        failed += check("photoId stable", id == KgramFaceUrlPolicy.photoIdForUrl(url));
        failed += check("photoId differs", id != KgramFaceUrlPolicy.photoIdForUrl("https://cdn.example/other.png"));
        failed += check("volume neg", KgramFaceUrlPolicy.volumeIdForPhotoId(id) == -id);
        failed += check("small key", (KgramFaceUrlPolicy.volumeIdForPhotoId(id) + "_" + KgramFaceUrlPolicy.LOCAL_ID_SMALL)
                .equals(KgramFaceUrlPolicy.cacheKeySmall(url)));
        failed += check("big key", (KgramFaceUrlPolicy.volumeIdForPhotoId(id) + "_" + KgramFaceUrlPolicy.LOCAL_ID_BIG)
                .equals(KgramFaceUrlPolicy.cacheKeyBig(url)));
        failed += check("no key empty", KgramFaceUrlPolicy.cacheKeySmall("") == null);

        if (failed > 0) {
            System.err.println("FAILED " + failed);
            System.exit(1);
        }
        System.out.println("KgramFaceUrlPolicyTest OK");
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
