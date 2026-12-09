package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.SpareWay;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Dim;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Hop;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Resolved;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Key;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The ways from the columns of a file to a field of a report through the links of reference books, and a way resolved for one row. */
final class SbpDimPaths {

    private final SbpDims owner;

    SbpDimPaths(SbpDims owner) {
        this.owner = owner;
    }

    List<Path> findPaths(Source source, String dk) {
        List<Path> out = new ArrayList<>();
        if (SbpDimKeys.text(dk)) {
            for (Column column : source.columns()) {
                if (dk.equals(SbpDimKeys.textKey(column))) {
                    out.add(new Path(column.letters(), column.letters(), List.of(), null, head(column), true, null));
                }
            }
            return List.copyOf(out);
        }
        Dim dim = SbpDimKeys.parse(dk);
        if (owner.book(dk) == null) {
            return List.of();
        }
        for (Column column : source.columns()) {
            Target target = Target.of(column.role());
            Book first = target == null ? null : owner.books.book(target.bookId());
            if (target == null || first == null) {
                continue;
            }
            if (first.id() == dim.bookId() && target.roleId() == dim.roleId()) {
                out.add(new Path(column.letters(), column.letters(), List.of(), null, head(column), false, null));
            }
            for (Link link : column.linksOrNone()) {
                if (link.bookId() != dim.bookId() || link.roleId() != dim.roleId()) {
                    continue;
                }
                List<Hop> hops = owner.hops(first, link.hops());
                if (hops != null && !hops.isEmpty() && end(hops) == dim.bookId()) {
                    out.add(new Path(
                            column.letters() + ">" + String.join(">", link.hops()),
                            column.letters(),
                            hops,
                            null,
                            head(column) + linkWords(hops),
                            false,
                            null));
                }
            }
        }
        String whole = dim.roleId() == 0 ? source.constKeys().get(dk) : null;
        if (whole != null) {
            out.add(new Path(SbpDims.PATH_CONST, null, List.of(), whole, "", false, null));
        }
        return List.copyOf(out);
    }

    static String head(Column column) {
        return column.letters() + " " + SbpDims.QUOTE_OPEN + column.name() + SbpDims.QUOTE_CLOSE;
    }

    /** The links of a way in words: every book on the way, then the link column the way ends with. */
    String linkWords(List<Hop> hops) {
        StringBuilder words = new StringBuilder();
        String last = "";
        for (Hop hop : hops) {
            Book book = owner.books.book(hop.bookId());
            words.append(' ')
                    .append(SbpDims.ARROW)
                    .append(' ')
                    .append(SbpDims.QUOTE_OPEN)
                    .append(book == null ? "?" : book.name())
                    .append(SbpDims.QUOTE_CLOSE);
            BookCol col = book == null ? null : col(book, hop.colKey());
            last = col == null ? "?" : col.name();
        }
        return words.append(' ').append(SbpDims.ARROW).append(' ').append(last).toString();
    }

    /** The book a way of at least one step ends at. */
    long end(List<Hop> hops) {
        Hop last = hops.getLast();
        Book book = owner.books.book(last.bookId());
        BookCol col = book == null ? null : col(book, last.colKey());
        Long target = col == null ? null : col.target();
        return target == null ? 0 : target;
    }

    static @Nullable BookCol col(Book book, String colKey) {
        for (BookCol col : book.cols()) {
            if (col.key().equals(colKey)) {
                return col;
            }
        }
        return null;
    }

    Resolved resolveOne(FileRow row, Info info, Path path, Book target) {
        String code;
        String whole = path.constCode();
        if (whole != null) {
            code = whole;
        } else if (path.text()) {
            Integer at = info.columnAt.get(path.letter());
            String value = at == null ? null : row.raw[at];
            String shown = value == null ? "" : SbpReportBridge.trim(value);
            return shown.isEmpty() ? Resolved.EMPTY : Resolved.found(shown);
        } else {
            Integer at = info.keyAt.get(path.letter());
            Key key = at == null ? null : row.keys[at];
            if (key == null || key.empty) {
                String spare = info.fallbacks.get(path.letter());
                Integer spareAt = spare == null ? null : info.columnAt.get(spare);
                String value = spareAt == null ? null : row.raw[spareAt];
                if (value == null) {
                    return Resolved.EMPTY;
                }
                Book from = key != null && key.refId != null ? owner.books.book(key.refId) : null;
                Book searched = from == null ? target : from;
                // The value of the spare column is looked for the way the check of the rows looks for it.
                Integer columnAt = info.columnAt.get(path.letter());
                Column column = columnAt == null ? null : info.columns.get(columnAt);
                SpareWay way = column == null ? new SpareWay(By.ANY, null) : column.spareWay();
                // A column kept before the choice "when a cell is empty" was there has always been looked for here
                // "by anything" with no kind of code set first: its reports stay as they were. A column under the
                // choice is looked for exactly as the check of the rows does.
                boolean keptBefore = column == null || column.empty() == null;
                String kind = way.by() == By.ANY && keptBefore ? null : way.kind();
                Hit hit = SbpReportBridge.lookup(owner.books, searched, value, way.by(), kind);
                if (hit == null) {
                    return Resolved.lost(value);
                }
                code = hit.code();
            } else {
                String kept = key.code == null ? "" : key.code;
                if (!key.found) {
                    return Resolved.lost(kept);
                }
                code = kept;
            }
        }
        for (Hop hop : path.hops()) {
            Book book = owner.books.book(hop.bookId());
            BookRow bookRow = book == null ? null : SbpReportBridge.row(owner.books, book, code);
            if (bookRow == null) {
                return Resolved.lost(code);
            }
            String next = bookRow.vals().get(hop.colKey());
            if (next == null || SbpReportBridge.trim(next).isEmpty()) {
                if (toItself(book, hop.colKey())) {
                    continue;
                }
                return Resolved.EMPTY;
            }
            code = next;
        }
        return SbpReportBridge.row(owner.books, target, code) == null ? Resolved.lost(code) : Resolved.found(code);
    }

    /**
     * A link column that leads into its own book: a row that leaves it empty has no row above it, so it stands for
     * itself — the way goes on from the row, and its numbers are counted in its own row, not in "(empty)".
     */
    static boolean toItself(@Nullable Book book, String colKey) {
        if (book == null) {
            return false;
        }
        BookCol col = col(book, colKey);
        Long linked = col == null ? null : col.target();
        return col != null && col.kind() == Kind.REF && linked != null && linked == book.id();
    }
}
