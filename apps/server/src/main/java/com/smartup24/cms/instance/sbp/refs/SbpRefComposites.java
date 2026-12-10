package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The composite columns of reference books. A person builds such a column of other columns of the same book — picks
 * them and their order — and the program keeps the ready text in the row, under the key of the column, like any
 * other value: the lists, the reports and the loads only read it. A part gives its text: the code or the name of
 * the row, the value of a column, and for a link — the name of the row the link points at. The parts that hold
 * something are joined with a space.
 *
 * <p>The database cannot work the text out itself — the name behind a link lives in a row of another book — so the
 * program fills it: when a row is saved or a sheet is loaded ({@link #fill}), when the columns of the book change
 * ({@link #refreshBook}) and when a name other rows read is changed ({@link #refreshDependents}).
 *
 * <p>A row without a name of its own goes by its composite column ({@link #shownName}).
 */
@Component
public class SbpRefComposites {

    /** The parts that are no own column of a book: the code and the name of the row. */
    public static final String PART_CODE = "code";

    public static final String PART_NAME = "name";

    private static final String GLUE = " ";

    /**
     * How far a changed name is followed down the chain of books that read it. No real chain is this long: the
     * limit ends rows that read each other in a circle.
     */
    private static final int MAX_DEPTH = 8;

    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    private static final Logger log = LoggerFactory.getLogger(SbpRefComposites.class);

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;

    public SbpRefComposites(SbpRefRepository refs, SbpRefRowRepository rows) {
        this.refs = refs;
        this.rows = rows;
    }

    /**
     * The name a row goes by: its own, and without one — the value of the first shown composite column of its book
     * that holds something.
     */
    public static String shownName(String name, Map<String, Object> vals, List<Column> columns) {
        String own = name.strip();
        if (!own.isEmpty()) {
            return own;
        }
        for (Column c : columns) {
            if (c.hidden() || c.type() != ColType.COMPOSITE) {
                continue;
            }
            String text = text(vals.get(c.key()));
            if (!text.isEmpty()) {
                return text;
            }
        }
        return "";
    }

    public static String shownName(Row row, List<Column> columns) {
        return shownName(row.name(), row.vals(), columns);
    }

    /** A reader of the names of rows for one piece of work: what it has read it keeps. */
    public Names names() {
        return new Names();
    }

    /**
     * The values of a row with its shown composite columns filled in: one that gives no text holds nothing.
     *
     * @param columns every column of the book
     * @param vals the checked values of the other columns
     */
    public Map<String, Object> fill(
            Ref ref, List<Column> columns, String code, String name, Map<String, Object> vals, Names names) {
        Map<String, Column> shown = new HashMap<>();
        boolean any = false;
        for (Column c : columns) {
            if (!c.hidden()) {
                shown.put(c.key(), c);
                any |= c.type() == ColType.COMPOSITE;
            }
        }
        if (!any) {
            return vals;
        }
        Map<String, Object> out = new LinkedHashMap<>(vals);
        for (Column c : columns) {
            if (c.hidden() || c.type() != ColType.COMPOSITE) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            for (String part : c.parts()) {
                String text = partText(ref, shown.get(part), part, code, name, vals, names);
                if (!text.isEmpty()) {
                    texts.add(text);
                }
            }
            if (texts.isEmpty()) {
                out.remove(c.key());
            } else {
                out.put(c.key(), String.join(GLUE, texts));
            }
        }
        return out;
    }

    /**
     * Fills the composite columns of every row of a book anew — its columns have changed, or it is back from the
     * archive — and lets the rows of other books that read a changed name follow.
     *
     * @param before the columns the rows went by until now
     */
    public void refreshBook(Ref ref, List<Column> before, String actor) {
        List<Column> columns = refs.columns(ref.id());
        if (!hasComposite(before) && !hasComposite(columns)) {
            return;
        }
        Set<String> renamed = recompute(ref, before, columns, rows.all(ref.id()), actor);
        refreshDependents(ref.id(), renamed, actor);
    }

    /**
     * The rows of a book got other names: the rows that read them through a link — of this or of another live book
     * — are filled anew, and so are the rows that read those, down the chain.
     */
    public void refreshDependents(long refId, Collection<String> codes, String actor) {
        Map<Long, Set<String>> changed = new LinkedHashMap<>();
        if (!codes.isEmpty()) {
            changed.put(refId, new LinkedHashSet<>(codes));
        }
        for (int depth = 0; depth < MAX_DEPTH && !changed.isEmpty(); depth++) {
            Map<Long, Set<String>> next = new LinkedHashMap<>();
            for (Map.Entry<Long, Set<String>> book : changed.entrySet()) {
                followers(book.getKey(), book.getValue(), actor)
                        .forEach((id, names) -> next.computeIfAbsent(id, key -> new LinkedHashSet<>())
                                .addAll(names));
            }
            changed = next;
        }
        if (!changed.isEmpty()) {
            log.warn("sbp_ref_composite_chain_cut books={} depth={}", changed.keySet(), MAX_DEPTH);
        }
    }

    /** Fills anew the rows that read these rows of a book; returns the rows that got another name, by book. */
    private Map<Long, Set<String>> followers(long refId, Set<String> codes, String actor) {
        Map<Long, Set<String>> renamed = new LinkedHashMap<>();
        Map<Long, List<String>> links = new LinkedHashMap<>();
        for (Usage u : refs.usedBy(refId)) {
            links.computeIfAbsent(u.refId(), id -> new ArrayList<>()).add(Long.toString(u.colId()));
        }
        for (Map.Entry<Long, List<String>> book : links.entrySet()) {
            List<Column> columns = refs.columns(book.getKey());
            List<String> read =
                    book.getValue().stream().filter(key -> isPart(columns, key)).toList();
            Ref ref = read.isEmpty() ? null : refs.find(book.getKey()).orElse(null);
            if (ref == null) {
                continue;
            }
            Map<Long, Row> readers = new LinkedHashMap<>();
            for (String key : read) {
                rows.findByValues(ref.id(), key, codes).forEach(row -> readers.put(row.id(), row));
            }
            Set<String> names = recompute(ref, columns, columns, readers.values(), actor);
            if (!names.isEmpty()) {
                renamed.put(ref.id(), names);
            }
        }
        return renamed;
    }

    /** Stores the rows whose composite columns give another text now; returns the codes of the renamed ones. */
    private Set<String> recompute(
            Ref ref, List<Column> before, List<Column> columns, Collection<Row> items, String actor) {
        Names names = names();
        Set<String> renamed = new LinkedHashSet<>();
        boolean stored = false;
        for (Row row : items) {
            Map<String, Object> vals = fill(ref, columns, row.code(), row.name(), row.vals(), names);
            if (!vals.equals(row.vals())) {
                rows.setVals(row.id(), vals, actor);
                stored = true;
            }
            if (!shownName(row, before).equals(shownName(row.name(), vals, columns))) {
                renamed.add(row.code());
            }
        }
        if (stored) {
            refs.touch(ref.id(), actor);
        }
        return renamed;
    }

    private static boolean hasComposite(List<Column> columns) {
        return columns.stream().anyMatch(c -> !c.hidden() && c.type() == ColType.COMPOSITE);
    }

    private static boolean isPart(List<Column> columns, String key) {
        return columns.stream()
                .anyMatch(c -> !c.hidden()
                        && c.type() == ColType.COMPOSITE
                        && c.parts().contains(key));
    }

    /** The text a part gives; a part that is no shown column of the book any more gives nothing. */
    private static String partText(
            Ref ref,
            @Nullable Column column,
            String part,
            String code,
            String name,
            Map<String, Object> vals,
            Names names) {
        if (part.equals(PART_CODE)) {
            return code;
        }
        if (part.equals(PART_NAME)) {
            return name.strip();
        }
        String value = column == null ? "" : text(vals.get(column.key()));
        if (column == null || value.isEmpty()) {
            return "";
        }
        return switch (column.type()) {
            case REF -> linkText(ref, column, value, code, name, names);
            case DATE -> dayText(value);
            case NUMBER -> numberText(value);
            case BOOL, COMPOSITE -> "";
            case TEXT, CHOICE, CODE -> value;
        };
    }

    /** The name of the row a link points at; a row that points at itself gives its own name. */
    private static String linkText(Ref ref, Column column, String value, String code, String name, Names names) {
        Long target = column.targetRefId();
        if (target == null) {
            return "";
        }
        return target == ref.id() && value.equals(code) ? name.strip() : names.of(target, value);
    }

    private static String dayText(String value) {
        Matcher day = ISO_DATE.matcher(value);
        return day.matches() ? day.group(3) + "." + day.group(2) + "." + day.group(1) : value;
    }

    /** A number as a person reads it: no exponent and no zeros after the last digit — however it was stored. */
    private static String numberText(String value) {
        try {
            return new BigDecimal(value).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException notANumber) {
            // A value that is not a number is shown as it is stored.
            return value;
        }
    }

    private static String text(@Nullable Object value) {
        return value == null ? "" : String.valueOf(value).strip();
    }

    /** The names of rows by book and code, read once each. */
    public final class Names {

        private final Map<Long, List<Column>> columns = new HashMap<>();
        private final Map<Long, Map<String, String>> known = new HashMap<>();

        private Names() {}

        /** The name the row with this code goes by; an empty text — the book has no such row, or it has no name. */
        public String of(long refId, String code) {
            return of(refId, List.of(code)).getOrDefault(code, "");
        }

        /** The names of the rows with these codes, by code; a code the book has no row for has no entry. */
        public Map<String, String> of(long refId, Collection<String> codes) {
            Map<String, String> names = known.computeIfAbsent(refId, id -> new HashMap<>());
            List<String> unread = codes.stream()
                    .filter(code -> !names.containsKey(code))
                    .distinct()
                    .toList();
            if (!unread.isEmpty()) {
                List<Column> own = columns.computeIfAbsent(refId, refs::columns);
                for (Row row : rows.findByCodes(refId, unread)) {
                    names.put(row.code(), shownName(row, own));
                }
            }
            Map<String, String> out = new HashMap<>();
            for (String code : codes) {
                String name = names.get(code);
                if (name != null) {
                    out.put(code, name);
                }
            }
            return out;
        }
    }
}
