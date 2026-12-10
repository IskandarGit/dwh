package com.smartup24.cms.instance.sbp.loads;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What a reference book is read as for the loads: its columns, rows and roles, a value found in it and the keys it is looked up by. */
public final class SbpBookParts {

    private SbpBookParts() {}

    /**
     * How a value is looked for: by the code of the kind the column of the file names (the own code of the book
     * when it names none), by a code of any kind, by name, or by anything.
     */
    public enum By {
        CODE,
        CODES,
        NAME,
        ANY
    }

    /**
     * What a column of a book holds, as far as a load cares; CODE — another kind of code of the row, COMPOSITE — the
     * text the program built of other columns of the row and keeps in it.
     */
    public enum Kind {
        TEXT,
        REF,
        CODE,
        COMPOSITE,
        OTHER
    }

    /**
     * @param key the key of the column's value in a row
     * @param target the book a REF column points at
     */
    public record BookCol(
            String key, String name, Kind kind, @Nullable Long target) {}

    /** A row of a book; {@code vals} holds the values of its columns as texts. */
    public record BookRow(String code, String name, Map<String, String> vals) {}

    /** A role a person added to a book. */
    public record BookRole(long id, String name) {}

    public record Book(
            long id,
            String name,
            int codeLen,
            String mainRole,
            boolean rolesOn,
            List<BookCol> cols,
            List<BookRow> rows,
            List<BookRole> roles) {}

    /**
     * A row found for a value.
     *
     * @param code the code of the row the value counts in
     * @param alt found by another code of the row, not by its own
     * @param byName found by name
     */
    public record Hit(String code, boolean alt, boolean byName) {}

    /** The words of the name of a book a header is matched with: the main ones and the ones in parentheses. */
    record Keys(Book book, List<String> main, List<String> extra) {}
}
