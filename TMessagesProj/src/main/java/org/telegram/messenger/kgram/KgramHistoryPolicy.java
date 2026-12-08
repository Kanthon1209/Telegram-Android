package org.telegram.messenger.kgram;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure helpers for OpenIM history pull / ordering (no Android runtime).
 * See kgram#21 — false isEnd, seq gap-fill, sendTime units, seq=0 id collision.
 */
public final class KgramHistoryPolicy {
    private KgramHistoryPolicy() {}

    /** Max empty (all non-text) windows to skip when paging older. */
    public static final int MAX_EMPTY_SKIP_PAGES = 8;

    /** Default page size clamp upper bound (OpenIM pull num). */
    public static final int MAX_PULL_NUM = 200;

    /**
     * Normalize OpenIM sendTime/createTime to epoch milliseconds.
     * Mirrors {@code OpenIMProtoLite.PushMsg#bestSendTimeMs} for REST history parity.
     */
    public static long normalizeSendTimeMs(long sendTime, long createTime) {
        if (sendTime > 1_000_000_000_000L) {
            return sendTime;
        }
        if (createTime > 1_000_000_000_000L) {
            return createTime;
        }
        if (sendTime > 1_000_000_000L) {
            return sendTime * 1000L;
        }
        if (createTime > 1_000_000_000L) {
            return createTime * 1000L;
        }
        if (sendTime > 0) {
            // Ambiguous small value: treat as ms if looks like ms-since-boot-ish, else now.
            return sendTime;
        }
        if (createTime > 0) {
            return createTime;
        }
        return 0L;
    }

    /**
     * Whether UI pagination should seal (no older pages).
     *
     * @param apiOk          REST call succeeded
     * @param windowBegin    requested pull begin seq (>=1)
     * @param minTextSeq     min seq among kept text rows; Long.MAX_VALUE if none
     * @param serverIsEnd    PullMsgs.isEnd when present; null if absent
     * @param textCount      number of text messages kept from this window
     */
    public static boolean computeIsEnd(boolean apiOk, long windowBegin, long minTextSeq,
                                       Boolean serverIsEnd, int textCount) {
        if (!apiOk) {
            return false; // allow retry
        }
        // Reached absolute oldest seq window.
        if (windowBegin <= 1) {
            return true;
        }
        // Kept a text row at seq 1.
        if (textCount > 0 && minTextSeq <= 1) {
            return true;
        }
        // serverIsEnd alone must NOT seal mid-history: OpenIM may set isEnd per pull,
        // while contentType!=101 holes still hide older text outside this window.
        // Empty / short filtered pages with begin>1 → keep paging.
        return false;
    }

    /**
     * Synthetic count passed into processLoadedMessages so ChatActivity's
     * {@code messArr.size() < count} seal matches {@code isEnd}.
     */
    public static int endCheckCount(boolean apiOk, boolean isEnd, int builtSize) {
        if (!apiOk) {
            return 0;
        }
        if (isEnd) {
            return builtSize + 1;
        }
        // Equal size → not sealed even when builtSize==0 (0 < 0 is false).
        return builtSize;
    }

    /**
     * Telegram message.id for an OpenIM seq. Missing/zero seq must NOT use 1,2,3…
     * (collides with real seqs). Caller supplies a fresh negative local id.
     */
    public static int messageIdForSeq(long seq, int negativeLocalId) {
        if (seq > 0) {
            if (seq > Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) seq;
        }
        return negativeLocalId < 0 ? negativeLocalId : -1;
    }

    /**
     * Contiguous gap ranges to pull after reconnect / when held max &lt; server tip.
     * Ranges are inclusive [begin,end], newest-first pages of at most pageSize.
     */
    public static List<long[]> gapRanges(long heldMaxSeq, long serverMaxSeq, int pageSize) {
        if (serverMaxSeq <= 0 || serverMaxSeq <= heldMaxSeq) {
            return Collections.emptyList();
        }
        int lim = pageSize <= 0 ? 50 : Math.min(pageSize, MAX_PULL_NUM);
        long start = Math.max(1L, heldMaxSeq + 1L);
        ArrayList<long[]> out = new ArrayList<>();
        long end = serverMaxSeq;
        while (end >= start) {
            long begin = Math.max(start, end - lim + 1L);
            out.add(new long[]{begin, end});
            end = begin - 1;
            if (out.size() >= 32) {
                break; // safety cap
            }
        }
        return out;
    }

    /** Advance held max only from seqs actually present locally. */
    public static long advanceHeldMax(long previousHeld, long observedSeq) {
        if (observedSeq <= 0) {
            return previousHeld;
        }
        return Math.max(previousHeld, observedSeq);
    }
}
