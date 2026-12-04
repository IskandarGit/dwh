package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Dim;
import org.jspecify.annotations.Nullable;

/** The key of a field of a report as a text and back. */
final class SbpDimKeys {

    private SbpDimKeys() {}

    static String key(long bookId, long roleId) {
        if (roleId == SbpDims.ANY_ROLE) {
            return bookId + ":" + SbpDims.ANY;
        }
        return roleId == 0 ? String.valueOf(bookId) : bookId + ":" + roleId;
    }

    /**
     * The key of the field a text column is: by its name in reports, whatever the case; null — not a text column a
     * person marked as a field.
     */
    static @Nullable String textKey(Column column) {
        if (!column.reported()) {
            return null;
        }
        String name = SbpReportBridge.normName(column.name());
        if (name.isEmpty()) {
            return null;
        }
        return SbpDims.TEXT + (name.length() > SbpDims.TEXT_KEY_MAX ? name.substring(0, SbpDims.TEXT_KEY_MAX) : name);
    }

    /** The field is a text column of the files. */
    static boolean text(String dk) {
        return dk.startsWith(SbpDims.TEXT);
    }

    /** The book and the name of a field of a book; a text field has neither. */
    static Dim parse(String dk) {
        if (text(dk)) {
            return new Dim(0, 0);
        }
        int split = dk.indexOf(':');
        if (split < 0) {
            return new Dim(Long.parseLong(dk), 0);
        }
        String role = dk.substring(split + 1);
        return new Dim(
                Long.parseLong(dk.substring(0, split)),
                role.equals(SbpDims.ANY) ? SbpDims.ANY_ROLE : Long.parseLong(role));
    }
}
