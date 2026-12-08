package org.telegram.messenger.kgram;

import java.net.URI;

/**
 * Rewrite OpenIM object / media URLs that point at loopback or private hosts so the
 * client loads them through the kgram gateway (HTTPS :8443).
 *
 * Observed on the live gateway (2026-12-08): {@code /object/complete_form_data} returns
 * {@code http://127.0.0.1:10002/object/<uid>/<name>}. The same object is reachable at
 * {@code https://<gateway>:8443/im/object/<uid>/<name>} (302 → presigned MinIO URL on
 * the public host :10005).
 *
 * Rules:
 * <ul>
 *   <li>Unreachable host + OpenIM API object path {@code /object/...} → {@code GATEWAY_API/im/object/...}</li>
 *   <li>Unreachable host + MinIO port 10005 (unsigned or POST-policy form upload) → {@code GATEWAY_API/objects/...}</li>
 *   <li>Presigned (X-Amz-Signature in query) MinIO URLs are never rewritten: the signature covers Host.</li>
 *   <li>Public hosts and already-gateway URLs are returned unchanged.</li>
 * </ul>
 * Pure logic — unit-tested without Android runtime.
 */
public final class KgramObjectUrlPolicy {
    private KgramObjectUrlPolicy() {}

    public static final int OPENIM_API_PORT = 10002;
    public static final int MINIO_PORT = 10005;

    /** Public gateway origin, e.g. https://8.136.150.149:8443 (no trailing slash). */
    public static String gatewayOrigin() {
        return stripTrailingSlash(KgramServerConfig.GATEWAY_API);
    }

    public static String rewrite(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        if (u.length() == 0) {
            return url;
        }
        String lower = u.toLowerCase();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return url; // local file path or unknown scheme
        }
        URI uri;
        try {
            uri = new URI(u);
        } catch (Exception e) {
            return url;
        }
        String host = uri.getHost();
        if (host == null) {
            // URI.getHost() is null for hosts with underscores etc. Fall back to manual parse.
            host = manualHost(u);
        }
        if (host == null || !isUnreachableHost(host)) {
            return url;
        }
        String path = uri.getRawPath() != null ? uri.getRawPath() : "";
        String query = uri.getRawQuery();
        int port = uri.getPort();
        String suffix = path + (query != null ? "?" + query : "");
        String gw = gatewayOrigin();

        if (path.equals("/object") || path.startsWith("/object/")) {
            return gw + "/im" + suffix;
        }
        if (path.startsWith("/im/object/")) {
            return gw + suffix;
        }
        if (port == MINIO_PORT && !isPresignedQuery(query)) {
            if (path.equals("/objects") || path.startsWith("/objects/")) {
                return gw + suffix;
            }
            return gw + "/objects" + suffix;
        }
        // Unreachable host but unknown route (e.g. presigned MinIO on loopback): leave as-is.
        return url;
    }

    /** True if the URL still points at a loopback / private host after rewriting. */
    public static boolean isUnreachableUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        String host;
        try {
            host = new URI(url.trim()).getHost();
        } catch (Exception e) {
            host = null;
        }
        if (host == null) host = manualHost(url.trim());
        return host != null && isUnreachableHost(host);
    }

    static boolean isPresignedQuery(String query) {
        if (query == null) return false;
        String q = query.toLowerCase();
        return q.contains("x-amz-signature=") || q.contains("signature=");
    }

    static boolean isUnreachableHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.equals("localhost") || h.endsWith(".localhost")) return true;
        if (h.equals("::1") || h.equals("0:0:0:0:0:0:0:1")) return true;
        if (h.equals("0.0.0.0")) return true;
        if (h.startsWith("127.")) return true;
        if (h.startsWith("10.")) return true;
        if (h.startsWith("192.168.")) return true;
        if (h.startsWith("169.254.")) return true;
        if (h.startsWith("172.")) {
            int dot = h.indexOf('.', 4);
            if (dot > 4) {
                try {
                    int second = Integer.parseInt(h.substring(4, dot));
                    if (second >= 16 && second <= 31) return true;
                } catch (NumberFormatException ignore) {
                }
            }
        }
        // Docker / compose service names and internal DNS suffixes.
        if (h.equals("minio") || h.equals("openim-server") || h.equals("openim") || h.equals("host.docker.internal")) {
            return true;
        }
        if (h.endsWith(".internal") || h.endsWith(".local")) return true;
        return false;
    }

    private static String manualHost(String u) {
        int scheme = u.indexOf("://");
        if (scheme < 0) return null;
        int start = scheme + 3;
        int end = u.length();
        for (int i = start; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String auth = u.substring(start, end);
        int at = auth.lastIndexOf('@');
        if (at >= 0) auth = auth.substring(at + 1);
        if (auth.startsWith("[")) {
            int close = auth.indexOf(']');
            return close > 0 ? auth.substring(0, close + 1) : null;
        }
        int colon = auth.indexOf(':');
        return colon >= 0 ? auth.substring(0, colon) : auth;
    }

    private static String stripTrailingSlash(String s) {
        if (s == null) return "";
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
