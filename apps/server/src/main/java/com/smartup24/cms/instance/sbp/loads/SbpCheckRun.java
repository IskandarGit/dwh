package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.LinkStat;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Missing;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Reject;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCol;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** One run of the check of a sheet: the rows read one by one against the reference books, with the counts and the reasons kept on the way. */
public final class SbpCheckRun {

    private SbpCheckRun() {}

    /** A link column with its book and its spare column. */
    record Link(Column column, int at, @Nullable Book book, int spare) {}

    /** The count of one link column while the rows go by. */
    static final class Count {
        int found;
        int byName;
        int empty;
        final Map<String, int[]> missing = new LinkedHashMap<>();
        final Map<String, Boolean> lostZero = new LinkedHashMap<>();
    }

    /** The columns of a load laid out for the check of a row. */
    static final class Context {

        private final List<Column> loaded;
        private final SbpBooks books;
        private final List<Link> links = new ArrayList<>();
        private final List<Count> counts = new ArrayList<>();
        private final List<Integer> numbers = new ArrayList<>();
        private final List<Integer> dates = new ArrayList<>();
        private final int periodAt;

        Context(List<Column> loaded, String periodSource, SbpBooks books) {
            this.loaded = loaded;
            this.books = books;
            int period = -1;
            for (int at = 0; at < loaded.size(); at++) {
                Column column = loaded.get(at);
                Target target = Target.of(column.role());
                if (column.link()) {
                    Book book = target == null ? null : books.book(target.bookId());
                    links.add(new Link(column, at, book, column.fb().isEmpty() ? -1 : indexOf(column.fb())));
                    counts.add(new Count());
                } else if (column.role().equals(SbpColumns.ROLE_NUM)) {
                    numbers.add(at);
                } else if (column.role().equals(SbpColumns.ROLE_DATE)) {
                    dates.add(at);
                    if (column.letters().equals(periodSource)) {
                        period = at;
                    }
                }
            }
            this.periodAt = period;
        }

        private int indexOf(String letters) {
            for (int at = 0; at < loaded.size(); at++) {
                if (loaded.get(at).letters().equals(letters)) {
                    return at;
                }
            }
            return -1;
        }

        private static By by(Link link, boolean viaSpare) {
            if (viaSpare) {
                // A value of the spare column may be of another kind ("if empty — the name from D").
                return By.ANY;
            }
            return SbpColumns.BY_NAME.equals(link.column().by()) ? By.NAME : By.CODE;
        }

        @Nullable
        Reject reject(Row row) {
            for (Link link : links) {
                Column column = link.column();
                Cell cell = row.cells[link.at()];
                String via = null;
                if (cell == null && link.spare() >= 0) {
                    cell = row.cells[link.spare()];
                    via = loaded.get(link.spare()).letters();
                }
                if (cell == null) {
                    if (Boolean.FALSE.equals(column.req())) {
                        continue;
                    }
                    return new Reject(SbpCheck.WHY_EMPTY_KEY, column.letters(), via, null, null, false, false);
                }
                Book book = link.book();
                Hit hit = book == null ? null : books.lookup(book, cell.text(), by(link, via != null), column.kind());
                if (hit == null) {
                    String code = cell.text();
                    boolean tooLong = book != null
                            && book.codeLen() > 0
                            && !SbpColumns.BY_NAME.equals(column.by())
                            && code.length() > book.codeLen();
                    return new Reject(
                            SbpCheck.WHY_NOT_FOUND,
                            column.letters(),
                            via,
                            code,
                            book == null ? null : book.id(),
                            book != null && books.lostZero(book, code),
                            tooLong);
                }
            }
            for (int at : numbers) {
                Cell cell = row.cells[at];
                if (cell != null && !SbpText.isNum(cell)) {
                    return new Reject(
                            SbpCheck.WHY_NOT_NUMBER, loaded.get(at).letters(), null, cell.text(), null, false, false);
                }
            }
            for (int at : dates) {
                Cell cell = row.cells[at];
                if (cell != null && !SbpCheck.isDateLike(cell)) {
                    return new Reject(
                            SbpCheck.WHY_NOT_DATE, loaded.get(at).letters(), null, cell.text(), null, false, false);
                }
            }
            if (periodAt >= 0 && row.cells[periodAt] == null) {
                return new Reject(
                        SbpCheck.WHY_NO_PERIOD, loaded.get(periodAt).letters(), null, null, null, false, false);
            }
            return null;
        }

        /** Counts the link columns of a row of data, whatever else is wrong with the row. */
        void count(Row row) {
            for (int index = 0; index < links.size(); index++) {
                Link link = links.get(index);
                Count count = counts.get(index);
                Cell cell = row.cells[link.at()];
                boolean viaSpare = false;
                if (cell == null && link.spare() >= 0) {
                    cell = row.cells[link.spare()];
                    viaSpare = true;
                }
                if (cell == null) {
                    count.empty++;
                    continue;
                }
                Book book = link.book();
                Hit hit = book == null
                        ? null
                        : books.lookup(
                                book,
                                cell.text(),
                                by(link, viaSpare),
                                link.column().kind());
                if (hit != null) {
                    count.found++;
                    if (hit.byName()) {
                        count.byName++;
                    }
                    continue;
                }
                String code = cell.text();
                int[] rows = count.missing.get(code);
                if (rows == null) {
                    rows = new int[1];
                    count.missing.put(code, rows);
                    count.lostZero.put(code, book != null && books.lostZero(book, code));
                }
                rows[0]++;
            }
        }

        void add(double[] sums, Row row) {
            for (int at : numbers) {
                Cell cell = row.cells[at];
                if (cell != null && SbpText.isNum(cell)) {
                    sums[at] += SbpText.toNum(cell);
                }
            }
        }

        List<LinkStat> stats() {
            List<LinkStat> stats = new ArrayList<>();
            for (int index = 0; index < links.size(); index++) {
                Link link = links.get(index);
                Count count = counts.get(index);
                List<Missing> missing = new ArrayList<>();
                count.missing.forEach((code, rows) ->
                        missing.add(new Missing(code, rows[0], Boolean.TRUE.equals(count.lostZero.get(code)))));
                missing.sort((one, other) -> other.rows() != one.rows()
                        ? Integer.compare(other.rows(), one.rows())
                        : one.code().compareTo(other.code()));
                Book book = link.book();
                stats.add(new LinkStat(
                        link.column().letters(),
                        book == null ? null : book.id(),
                        count.found,
                        count.byName,
                        count.empty,
                        missing));
            }
            return stats;
        }

        TotalCheck totalCheck(Row total, double[] sumsAll, double[] sumsLoaded, double[] sumsRefused) {
            List<TotalCol> cols = new ArrayList<>();
            int bad = 0;
            for (int at : numbers) {
                Cell cell = total.cells[at];
                if (cell == null || !SbpText.isNum(cell)) {
                    continue;
                }
                double file = SbpText.toNum(cell);
                boolean ok = Math.abs(file - sumsAll[at]) < SbpCheck.TOLERANCE;
                bad += ok ? 0 : 1;
                cols.add(
                        new TotalCol(loaded.get(at).letters(), file, sumsAll[at], sumsLoaded[at], sumsRefused[at], ok));
            }
            return new TotalCheck(total.rowNo, cols, bad);
        }
    }
}
