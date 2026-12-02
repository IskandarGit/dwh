package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What a field of a report is told with: the field, a step and a way to it, a way resolved for one row, the role of a book. */
final class SbpDimParts {

    private SbpDimParts() {}

    /** The book and the name of a field; {@code roleId} 0 — the field is named as the book. */
    record Dim(long bookId, long roleId) {}

    /** A step from a row of a book to the row its link column points at. */
    record Hop(long bookId, String colKey) {}

    /**
     * A way from a load to a field.
     *
     * @param key tells the ways of one load to one field apart: the letters of the column and the links after it
     * @param letter the letters of the column the way starts at; null — the whole file belongs to one row
     * @param constCode the code of that row; null — the way starts at a column
     * @param label the column and the links in words; empty for "the whole file"
     * @param text the way is a text column: its cell is the value itself
     * @param next the way a row takes when this one gives nothing; null — none
     */
    record Path(
            String key,
            @Nullable String letter,
            List<Hop> hops,
            @Nullable String constCode,
            String label,
            boolean text,
            @Nullable Path next) {

        boolean whole() {
            return constCode != null;
        }

        Path before(@Nullable Path after) {
            return new Path(key, letter, hops, constCode, label, text, after);
        }
    }

    /** What a row of a file comes to by a path: a row of the book, a code the book has not, or nothing. */
    record Resolved(@Nullable String code, @Nullable String missing, boolean empty) {

        static final Resolved EMPTY = new Resolved(null, null, true);

        static Resolved found(String code) {
            return new Resolved(code, null, false);
        }

        static Resolved lost(String code) {
            return new Resolved(null, code, false);
        }
    }

    /** A name a person gave to a field of a book, with the book. */
    record RoleOf(Book book, BookRole role) {}
}
