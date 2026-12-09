package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import java.util.Collection;
import java.util.HashMap;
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

    /** What a column of a book holds, as far as a load cares; CODE — another kind of code of the row. */
    public enum Kind {
        TEXT,
        REF,
        CODE,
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
     * A book as the loads read it, made of a stored one.
     *
     * @param shown the columns of the book a person sees
     * @param rows the rows to keep: all of them, or the ones a list needs
     */
    public static Book bookOf(Ref ref, List<Column> shown, Collection<Row> rows, List<BookRole> roles) {
        List<BookCol> cols = shown.stream()
                .map(col -> new BookCol(col.key(), col.name(), kind(col.type()), col.targetRefId()))
                .toList();
        List<BookRow> bookRows = rows.stream()
                .map(row -> new BookRow(row.code(), row.name(), texts(row.vals())))
                .toList();
        return new Book(ref.id(), ref.name(), ref.codeLen(), ref.mainRole(), ref.rolesOn(), cols, bookRows, roles);
    }

    static Kind kind(ColType type) {
        if (type == ColType.TEXT) {
            return Kind.TEXT;
        }
        if (type == ColType.CODE) {
            return Kind.CODE;
        }
        return type == ColType.REF ? Kind.REF : Kind.OTHER;
    }

    static Map<String, String> texts(Map<String, Object> vals) {
        Map<String, String> texts = new HashMap<>();
        vals.forEach((key, value) -> {
            if (value != null) {
                texts.put(key, String.valueOf(value));
            }
        });
        return texts;
    }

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
