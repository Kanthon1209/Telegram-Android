import org.telegram.messenger.kgram.KgramObjectUrlPolicy;
import org.telegram.messenger.kgram.KgramMediaPolicy;
import org.telegram.messenger.kgram.KgramServerConfig;

public class KgramObjectUrlPolicyTest {
    static int fails = 0;

    static void eq(String name, String expected, String actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " expected=" + expected + " actual=" + actual));
        if (!ok) fails++;
    }

    static void isTrue(String name, boolean v) {
        System.out.println((v ? "PASS " : "FAIL ") + name);
        if (!v) fails++;
    }

    public static void main(String[] args) {
        String gw = KgramServerConfig.GATEWAY_API;
        // Live complete_form_data response (2026-12-08)
        eq("loopback complete url", gw + "/im/object/9226271954/objurl_1796744029.png",
                KgramObjectUrlPolicy.rewrite("http://127.0.0.1:10002/object/9226271954/objurl_1796744029.png"));
        eq("localhost", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://localhost:10002/object/1/a.jpg"));
        eq("ipv6 loopback", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://[::1]:10002/object/1/a.jpg"));
        eq("https loopback", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("https://127.0.0.1:10002/object/1/a.jpg"));
        eq("private 10.x", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://10.0.0.5:10002/object/1/a.jpg"));
        eq("private 172.16", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://172.17.0.2:10002/object/1/a.jpg"));
        eq("private 192.168", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://192.168.1.9:10002/object/1/a.jpg"));
        eq("docker name", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://openim-server:10002/object/1/a.jpg"));
        eq("query preserved", gw + "/im/object/1/a.jpg?x=1",
                KgramObjectUrlPolicy.rewrite("http://127.0.0.1:10002/object/1/a.jpg?x=1"));
        eq("loopback already /im/object", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://127.0.0.1:8443/im/object/1/a.jpg"));

        // Public gateway URL unchanged
        String pub = gw + "/im/object/9226271954/kgram_verify_1796743610.png";
        eq("public gateway unchanged", pub, KgramObjectUrlPolicy.rewrite(pub));
        // Public MinIO presigned redirect target unchanged
        String signed = "http://8.136.150.149:10005/openim/openim/direct/20261208/9226271954/x.png?X-Amz-Signature=abc";
        eq("public signed minio unchanged", signed, KgramObjectUrlPolicy.rewrite(signed));
        // Public MinIO form-upload URL unchanged
        eq("public minio upload unchanged", "http://8.136.150.149:10005/openim",
                KgramObjectUrlPolicy.rewrite("http://8.136.150.149:10005/openim"));

        // Loopback MinIO form-upload (POST policy, no query signature) → /objects
        eq("loopback minio form upload", gw + "/objects/openim",
                KgramObjectUrlPolicy.rewrite("http://127.0.0.1:10005/openim"));
        // Loopback presigned MinIO: signature covers Host → leave unchanged
        String lp = "http://127.0.0.1:10005/openim/x.png?X-Amz-Signature=abc";
        eq("loopback presigned minio unchanged", lp, KgramObjectUrlPolicy.rewrite(lp));

        // Non-URL / null
        eq("null", null, KgramObjectUrlPolicy.rewrite(null));
        eq("local path", "/data/user/0/x/cache/a.jpg", KgramObjectUrlPolicy.rewrite("/data/user/0/x/cache/a.jpg"));
        eq("empty", "", KgramObjectUrlPolicy.rewrite(""));
        // 172.32 is public
        eq("172.32 public unchanged", "http://172.32.0.1:10002/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://172.32.0.1:10002/object/1/a.jpg"));
        eq("172.31 private rewritten", gw + "/im/object/1/a.jpg",
                KgramObjectUrlPolicy.rewrite("http://172.31.0.1:10002/object/1/a.jpg"));

        // PictureElem parse rewrites nested urls
        String pic = "{\"sourcePath\":\"\",\"sourcePicture\":{\"uuid\":\"u\",\"type\":\"png\",\"size\":75,\"width\":8,\"height\":8,"
                + "\"url\":\"http://127.0.0.1:10002/object/9226271954/p.png\"},"
                + "\"bigPicture\":{\"url\":\"http://127.0.0.1:10002/object/9226271954/p.png\"},"
                + "\"snapshotPicture\":{\"url\":\"http://localhost:10002/object/9226271954/p.png\"}}";
        KgramMediaPolicy.Picture p = KgramMediaPolicy.parsePicture(pic);
        eq("parsePicture source", gw + "/im/object/9226271954/p.png", p.url);
        eq("parsePicture snapshot", gw + "/im/object/9226271954/p.png", p.snapshotUrl);

        // Outgoing picture content never carries loopback
        String built = KgramMediaPolicy.buildPictureContentJson("http://127.0.0.1:10002/object/9226271954/p.png", 8, 8, 75, "image/png");
        isTrue("build content no 127.0.0.1", !built.contains("127.0.0.1"));
        isTrue("build content has gateway", built.contains(gw + "/im/object/9226271954/p.png"));

        System.out.println(fails == 0 ? "KgramObjectUrlPolicyTest OK" : "KgramObjectUrlPolicyTest FAILED " + fails);
        if (fails != 0) System.exit(1);
    }
}
