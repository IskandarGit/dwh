package com.smartup24.cms.instance.sbp;

import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * A value worked out once and kept, for data several requests read at the same time.
 *
 * <p>The books and the cuts of a report are read by every request that counts over the same state of the data, and
 * what they work out on the way is kept for the next request. Two requests may need the same value at once: each
 * works it out, the first one to finish is kept and both get that one. The value is worked out outside the map, so
 * working it out may ask the same map for another value.
 */
public final class SbpMemo {

    private SbpMemo() {}

    /** The value kept under the key; it is worked out and kept when the map has none. */
    public static <K, V> V of(ConcurrentMap<K, V> kept, K key, Supplier<V> work) {
        V known = kept.get(key);
        if (known != null) {
            return known;
        }
        V made = work.get();
        V earlier = kept.putIfAbsent(key, made);
        return earlier == null ? made : earlier;
    }
}
