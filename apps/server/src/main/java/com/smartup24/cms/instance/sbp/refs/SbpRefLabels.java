package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The names the lists of the books show for rows: the own name of a row, or — when it has none — the name its links
 * and its suffix give it, by the very rule of the reports ({@link SbpBooks#label}). Only the rows asked for and the
 * rows their links lead to are read, a query per book of a step of the chain.
 */
@Component
public class SbpRefLabels {

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;

    public SbpRefLabels(SbpRefRepository refs, SbpRefRowRepository rows) {
        this.refs = refs;
        this.rows = rows;
    }

    /** The names of these rows of a book, by code. */
    public Map<String, String> ofRows(long refId, Collection<Row> items) {
        Reading reading = new Reading();
        reading.follow(refId, reading.take(refId, items));
        return reading.names(refId, items);
    }

    /** The names of the rows of a book with these codes, by code; a code the book has no row for has no entry. */
    public Map<String, String> ofCodes(long refId, Collection<String> codes) {
        return ofRows(refId, rows.findByCodes(refId, codes));
    }

    /** The rows read so far, by book and code, and the shown columns of their books. */
    private final class Reading {

        private final Map<Long, List<Column>> columns = new HashMap<>();
        private final Map<Long, Map<String, Row>> read = new LinkedHashMap<>();

        /** Keeps the rows; returns the ones that were not kept before. */
        List<Row> take(long refId, Collection<Row> items) {
            Map<String, Row> known = read.computeIfAbsent(refId, id -> new LinkedHashMap<>());
            List<Row> fresh = new ArrayList<>();
            for (Row row : items) {
                if (known.putIfAbsent(row.code(), row) == null) {
                    fresh.add(row);
                }
            }
            return fresh;
        }

        /** Reads the rows the links of the nameless rows point at, and the rows those lead to. */
        void follow(long refId, List<Row> fresh) {
            Map<Long, Set<String>> wanted = new LinkedHashMap<>();
            for (Row row : fresh) {
                if (!row.name().isBlank()) {
                    continue;
                }
                for (Column c : shown(refId)) {
                    Object value = row.vals().get(c.key());
                    Long target = c.targetRefId();
                    if (c.type() != ColType.REF || target == null || value == null) {
                        continue;
                    }
                    String code = String.valueOf(value).trim();
                    if (!code.isEmpty() && !read.getOrDefault(target, Map.of()).containsKey(code)) {
                        wanted.computeIfAbsent(target, id -> new LinkedHashSet<>())
                                .add(code);
                    }
                }
            }
            wanted.forEach((target, codes) -> follow(target, take(target, rows.findByCodes(target, codes))));
        }

        Map<String, String> names(long refId, Collection<Row> items) {
            List<Book> books = new ArrayList<>();
            read.forEach((id, known) -> refs.find(id)
                    .ifPresent(ref -> books.add(SbpBookParts.bookOf(ref, shown(id), known.values(), List.of()))));
            SbpBooks all = new SbpBooks(books);
            Book book = all.book(refId);
            Map<String, String> names = new HashMap<>();
            for (Row row : items) {
                String own = row.name().trim();
                names.put(row.code(), own.isEmpty() && book != null ? all.label(book, row.code()) : own);
            }
            return names;
        }

        private List<Column> shown(long refId) {
            return columns.computeIfAbsent(
                    refId,
                    id -> refs.columns(id).stream().filter(c -> !c.hidden()).toList());
        }
    }
}
