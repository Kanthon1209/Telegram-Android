package org.telegram.messenger.kgram;

/**
 * Map OpenIM faceURL → Telegram User/Chat photo identity (kgram #8).
 * Pure logic — unit-tested without Android runtime.
 */
public final class KgramFaceUrlPolicy {
    private KgramFaceUrlPolicy() {}

    /** Telegram-style small location local_id ('a'). */
    public static final int LOCAL_ID_SMALL = 'a';
    /** Telegram-style big location local_id ('c'). */
    public static final int LOCAL_ID_BIG = 'c';

    public static boolean hasFaceUrl(String faceURL) {
        if (faceURL == null) {
            return false;
        }
        String u = faceURL.trim();
        if (u.length() == 0) {
            return false;
        }
        return u.startsWith("http://") || u.startsWith("https://");
    }

    /** Stable non-zero photo_id derived from URL (same URL → same id across relaunches). */
    public static long photoIdForUrl(String faceURL) {
        if (!hasFaceUrl(faceURL)) {
            return 0;
        }
        long id = Math.abs((long) faceURL.trim().hashCode());
        return id == 0 ? 1L : id;
    }

    /** Match TL_userProfilePhoto / TL_chatPhoto reconstruction: volume_id = -photo_id. */
    public static long volumeIdForPhotoId(long photoId) {
        if (photoId == 0) {
            return 0;
        }
        return -photoId;
    }

    public static String cacheKeySmall(String faceURL) {
        long id = photoIdForUrl(faceURL);
        if (id == 0) {
            return null;
        }
        return volumeIdForPhotoId(id) + "_" + LOCAL_ID_SMALL;
    }

    public static String cacheKeyBig(String faceURL) {
        long id = photoIdForUrl(faceURL);
        if (id == 0) {
            return null;
        }
        return volumeIdForPhotoId(id) + "_" + LOCAL_ID_BIG;
    }
}
