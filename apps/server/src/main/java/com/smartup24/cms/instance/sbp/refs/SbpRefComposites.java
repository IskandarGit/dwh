package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.loads.SbpBookNames;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * <p>A row without a name of its own goes by its composite column ({@link #shownName}). The text is always worked
 * out of the values people gave, never of the composite columns already kept: the kept text of a row is the same
 * whatever order the rows were filled in, and rows that read each other in a circle do not grow.
 *
 * <p>Whoever changes books or rows takes {@link SbpRefRepository#lockWrites} first: the rows are filled anew with
 * nobody else writing them.
 */
@Component
public class SbpRefComposites {

    /** The parts that are no own column of a book: the code and the name of the row. */
    public static final String PART_CODE = "code";

    public static final String PART_NAME = "name";

    private static final String GLUE = " ";

    /**
     * How many times in a row the readers of changed names are filled anew. A row gets another text once at most,
     * so the rounds end by themselves; the limit only guards against a mistake of the program.
     */
    private static final int MAX_ROUNDS = 1000;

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
            String text = SbpRefCompositeTexts.text(vals.get(c.key()));
            if (!text.isEmpty()) {
                return text;
            }
        }
        return "";
    }

    public static String shownName(Row row, List<Column> columns) {
        return shownName(row.name(), row.vals(), columns);
    }

    /**
     * The name the rows that point at a row read through their link — the one reports call the row by: its own
     * name with the suffix, the purpose, the type and the note of its book ("head office" is named by its type
     * alone), and for a row without a name of its own — its composite column.
     *
     * @param vals the values of the row with its composite columns filled in
     */
    public static String readName(String name, Map<String, Object> vals, List<Column> columns) {
        String own = name.strip();
        String composed = own.isEmpty() ? shownName(own, vals, columns) : "";
        return SbpBookNames.fullName(own, composed, part -> namePart(columns, vals, part));
    }

    /** The value of the first shown column whose name fits: of several columns named alike the first one counts. */
    private static String namePart(List<Column> columns, Map<String, Object> vals, Pattern part) {
        for (Column c : columns) {
            if (!c.hidden() && part.matcher(c.name()).find()) {
                return SbpRefCompositeTexts.text(vals.get(c.key()));
            }
        }
        return "";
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
        return names.filled(ref.id(), columns, code, name, vals);
    }

    /**
     * Fills the composite columns of every row of a book anew — its columns have changed, or it is back from the
     * archive — and lets the rows of other books that read a changed name follow.
     *
     * @param before the columns the rows went by until now
     */
    public void refreshBook(Ref ref, List<Column> before, String actor) {
        List<Column> columns = refs.columns(ref.id());
        if (!hasComposite(before)
                && !hasComposite(columns)
                && readingColumns(ref.id()).isEmpty()) {
            return;
        }
        Set<String> renamed = recompute(ref, before, columns, rows.all(ref.id()), actor);
        refreshDependents(ref.id(), renamed, actor);
    }

    /**
     * The rows of a book are read by other names now: the rows that read them through a link — of this or of
     * another live book — are filled anew, and so are the rows that read those, down the chain.
     */
    public void refreshDependents(long refId, Collection<String> codes, String actor) {
        Map<Long, Set<String>> changed = new LinkedHashMap<>();
        if (!codes.isEmpty()) {
            changed.put(refId, new LinkedHashSet<>(codes));
        }
        for (int round = 0; round < MAX_ROUNDS && !changed.isEmpty(); round++) {
            Map<Long, Set<String>> next = new LinkedHashMap<>();
            for (Map.Entry<Long, Set<String>> book : changed.entrySet()) {
                followers(book.getKey(), book.getValue(), actor)
                        .forEach((id, names) -> next.computeIfAbsent(id, key -> new LinkedHashSet<>())
                                .addAll(names));
            }
            changed = next;
        }
        if (!changed.isEmpty()) {
            log.error("sbp_ref_composite_rounds_cut books={} rounds={}", changed.keySet(), MAX_ROUNDS);
        }
    }

    /** Fills anew the rows that read these rows of a book; returns the rows read by another name now, by book. */
    private Map<Long, Set<String>> followers(long refId, Set<String> codes, String actor) {
        Map<Long, Set<String>> renamed = new LinkedHashMap<>();
        for (Map.Entry<Long, List<String>> book : readingColumns(refId).entrySet()) {
            Ref ref = refs.find(book.getKey()).orElse(null);
            if (ref == null) {
                continue;
            }
            List<Column> columns = refs.columns(ref.id());
            Map<Long, Row> readers = new LinkedHashMap<>();
            for (String key : book.getValue()) {
                rows.findByValues(ref.id(), key, codes).forEach(row -> readers.put(row.id(), row));
            }
            Set<String> names = recompute(ref, columns, columns, readers.values(), actor);
            if (!names.isEmpty()) {
                renamed.put(ref.id(), names);
            }
        }
        return renamed;
    }

    /** The links to a book that composite columns are built of: the keys of the columns, by the book they stand in. */
    private Map<Long, List<String>> readingColumns(long refId) {
        Map<Long, List<String>> links = new LinkedHashMap<>();
        Map<Long, List<Column>> columns = new HashMap<>();
        for (Usage u : refs.usedBy(refId)) {
            String key = Long.toString(u.colId());
            if (isPart(columns.computeIfAbsent(u.refId(), refs::columns), key)) {
                links.computeIfAbsent(u.refId(), id -> new ArrayList<>()).add(key);
            }
        }
        return links;
    }

    /**
     * Stores the rows whose composite columns give another text now — these columns alone, so what a person put
     * into the row meanwhile stays; returns the codes of the rows that are read by another name.
     */
    private Set<String> recompute(
            Ref ref, List<Column> before, List<Column> columns, Collection<Row> items, String actor) {
        Names names = names();
        List<String> keys = columns.stream()
                .filter(c -> !c.hidden() && c.type() == ColType.COMPOSITE)
                .map(Column::key)
                .toList();
        Set<String> renamed = new LinkedHashSet<>();
        boolean stored = false;
        for (Row row : items) {
            Map<String, Object> vals = names.filled(ref.id(), columns, row.code(), row.name(), row.vals());
            if (!vals.equals(row.vals())) {
                Map<String, Object> texts = new LinkedHashMap<>();
                keys.stream().filter(vals::containsKey).forEach(key -> texts.put(key, vals.get(key)));
                rows.setComposites(row.id(), keys, texts, actor);
                stored = true;
            }
            if (!readName(row.name(), row.vals(), before).equals(readName(row.name(), vals, columns))) {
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

    /**
     * The reader of the names behind links for one piece of work. A name is worked out of the row it belongs to —
     * of its own name and the values people gave it — so a row met again on the way to itself gives the name it
     * has without its composite column and the circle ends there.
     */
    public final class Names {

        private final Map<Long, List<Column>> columns = new HashMap<>();
        private final Map<String, Row> found = new HashMap<>();
        // The names worked out with no circle met: such a name is the same whoever asks for it.
        private final Map<String, String> read = new HashMap<>();
        // The rows whose texts are being worked out now, with their own names.
        private final Map<String, String> path = new LinkedHashMap<>();
        private int circles;

        private Names() {}

        /** The names the rows with these codes go by, by code; a code the book has no row for has no entry. */
        public Map<String, String> of(long refId, Collection<String> codes) {
            Map<String, String> out = new HashMap<>();
            if (!codes.isEmpty()) {
                List<Column> own = columnsOf(refId);
                for (Row row : rows.findByCodes(refId, new LinkedHashSet<>(codes))) {
                    out.put(row.code(), shownName(row, own));
                }
            }
            return out;
        }

        /** The values of a row with its shown composite columns worked out anew. */
        Map<String, Object> filled(long refId, List<Column> own, String code, String name, Map<String, Object> vals) {
            if (!hasComposite(own)) {
                return vals;
            }
            Map<String, Object> out = new LinkedHashMap<>(vals);
            for (Column c : own) {
                if (c.hidden() || c.type() != ColType.COMPOSITE) {
                    continue;
                }
                String text = compose(refId, own, c, code, name, vals);
                if (text.isEmpty()) {
                    out.remove(c.key());
                } else {
                    out.put(c.key(), text);
                }
            }
            return out;
        }

        private String compose(
                long refId, List<Column> own, Column composite, String code, String name, Map<String, Object> vals) {
            String key = key(refId, code);
            boolean entered = !path.containsKey(key);
            if (entered) {
                // Met again on the way to itself, a row gives the name reports call it by; one without a name — none.
                path.put(key, name.isBlank() ? "" : readName(name, vals, own));
            }
            try {
                List<String> texts = new ArrayList<>();
                for (String part : composite.parts()) {
                    String text = partText(refId, own, part, code, name, vals);
                    if (!text.isEmpty()) {
                        texts.add(text);
                    }
                }
                return String.join(GLUE, texts);
            } finally {
                if (entered) {
                    path.remove(key);
                }
            }
        }

        /** The text a part gives; a part that is no shown column of the book any more gives nothing. */
        private String partText(
                long refId, List<Column> own, String part, String code, String name, Map<String, Object> vals) {
            if (part.equals(PART_CODE)) {
                return code;
            }
            if (part.equals(PART_NAME)) {
                return name.strip();
            }
            Column column = own.stream()
                    .filter(c -> !c.hidden() && c.key().equals(part))
                    .findFirst()
                    .orElse(null);
            String value = column == null ? "" : SbpRefCompositeTexts.text(vals.get(column.key()));
            if (column == null || value.isEmpty()) {
                return "";
            }
            if (column.type() != ColType.REF) {
                return SbpRefCompositeTexts.plain(column.type(), value);
            }
            Long target = column.targetRefId();
            if (target == null) {
                return "";
            }
            // A row that points at itself reads its own name: a head office is its own head office.
            return target == refId && value.equals(code) ? name.strip() : linkName(target, value);
        }

        /** The name of the row a link points at, as reports call it ({@link SbpRefComposites#readName}). */
        private String linkName(long refId, String code) {
            String key = key(refId, code);
            String onTheWay = path.get(key);
            if (onTheWay != null) {
                circles++;
                return onTheWay;
            }
            String known = read.get(key);
            if (known != null) {
                return known;
            }
            Row row = row(refId, code);
            if (row == null) {
                return "";
            }
            int met = circles;
            List<Column> own = columnsOf(refId);
            // A row without a name of its own is read by its composite column: worked out here, not taken as kept.
            Map<String, Object> vals =
                    row.name().isBlank() ? filled(refId, own, row.code(), row.name(), row.vals()) : row.vals();
            String name = readName(row.name(), vals, own);
            if (met == circles) {
                read.put(key, name);
            }
            return name;
        }

        private @Nullable Row row(long refId, String code) {
            String key = key(refId, code);
            Row row = found.get(key);
            if (row == null) {
                row = rows.findByCode(refId, code).orElse(null);
                if (row != null) {
                    found.put(key, row);
                }
            }
            return row;
        }

        private List<Column> columnsOf(long refId) {
            return columns.computeIfAbsent(refId, refs::columns);
        }

        private static String key(long refId, String code) {
            return refId + ":" + code;
        }
    }
}
