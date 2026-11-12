package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.SbpPref;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** The page size and the page mark of the lists of module sbp: both are checked, a wrong one is a 422. */
final class SbpPaging {

    private SbpPaging() {}

    /** The page size asked for, or the default one; refused outside 1..max. */
    static int limit(@Nullable Integer limit) {
        int size = limit == null ? SbpPref.ROWS_DEFAULT_LIMIT : limit;
        if (size < 1 || size > SbpPref.ROWS_MAX_LIMIT) {
            throw SbpRefErrors.refInvalid(
                    List.of(SbpRefErrors.field("limit", "limit_range", Map.of("max", SbpPref.ROWS_MAX_LIMIT))));
        }
        return size;
    }

    /** The id the previous page ended at, or null for the first page. */
    static @Nullable Long cursor(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor.trim());
        } catch (NumberFormatException e) {
            throw SbpRefErrors.refInvalid(List.of(SbpRefErrors.field("cursor", "cursor_invalid")));
        }
    }
}
