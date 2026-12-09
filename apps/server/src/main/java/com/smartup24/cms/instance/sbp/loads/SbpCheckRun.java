package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.EmptyField;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.LinkStat;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Missing;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Reject;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.SumCol;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCol;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.SpareWay;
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

    private static final String VIA_SPARE = "1";
    private static final String IN_COLUMN = "0";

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
        private final Map<String, Integer> emptyByRole = new LinkedHashMap<>();
        private final int periodAt;
        private int spareRows;

        Context(List<Column> loaded, String periodSource, SbpBooks books) {
            this.loaded = loaded;
            this.books = books;
            int period = -1;
            for (int at = 0; at < loaded.size(); at++) {
                Column column = loaded.get(at);
                Target target = Target.of(column.role());
                if (column.link()) {
                    Book book = target == null ? null : books.book(target.bookId());
                    String spare = column.spare();
                    links.add(new Link(column, at, book, spare.isEmpty() ? -1 : indexOf(spare)));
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

        /** How a value of the link is looked for: its own as the column says, a spare one as its spare column says. */
        private static SpareWay way(Link link, boolean viaSpare) {
            Column column = link.column();
            if (viaSpare) {
                return column.spareWay();
            }
            return new SpareWay(SbpColumns.BY_NAME.equals(column.by()) ? By.NAME : By.CODE, column.kind());
        }

        /** The cell of a link is empty and a spare column holds a value for it. */
        private boolean fromSpare(Link link, Row row) {
            return row.cells[link.at()] == null && link.spare() >= 0 && row.cells[link.spare()] != null;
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
                    if (column.loadsEmpty()) {
                        continue;
                    }
                    return new Reject(SbpCheck.WHY_EMPTY_KEY, column.letters(), via, null, null, false, false);
                }
                Book book = link.book();
                SpareWay way = way(link, via != null);
                Hit hit = book == null ? null : books.lookup(book, cell.text(), way.by(), way.kind());
                if (hit == null) {
                    String code = cell.text();
                    // A value of a spare column a person chose may be a name: its length says nothing of a code.
                    boolean ownOrKept = via == null || column.empty() == null;
                    boolean tooLong = book != null
                            && ownOrKept
                            && book.codeLen() > 0
                            && way.by() != By.NAME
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

        /**
         * Counts a row that is loaded: whether a value of it came from a spare column, and the fields of reports it
         * has no value for — a field is the book and the name several columns may share, and a row has no value
         * for it when all of them, and their spare columns, are empty.
         */
        void countLoaded(Row row) {
            boolean spare = false;
            Map<String, Boolean> filled = new LinkedHashMap<>();
            for (Link link : links) {
                boolean from = fromSpare(link, row);
                spare |= from;
                filled.merge(field(link.column()), row.cells[link.at()] != null || from, Boolean::logicalOr);
            }
            if (spare) {
                spareRows++;
            }
            filled.forEach((role, has) -> emptyByRole.merge(role, has ? 0 : 1, Integer::sum));
        }

        /** The field of reports a link is: its book and the name it points at it under, as a role writes them. */
        private static String field(Column column) {
            Target target = Target.of(column.role());
            return target == null ? column.role() : SbpColumns.ROLE_REF + target.bookId() + ":" + target.roleId();
        }

        /** In how many loaded rows a value came from a spare column. */
        int spareRows() {
            return spareRows;
        }

        /** The fields of reports some loaded rows have no value for, by the role of their columns, in their order. */
        List<EmptyField> emptyFields() {
            List<EmptyField> fields = new ArrayList<>();
            emptyByRole.forEach((role, rows) -> {
                if (rows > 0) {
                    fields.add(new EmptyField(role, rows));
                }
            });
            return fields;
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
                SpareWay way = way(link, viaSpare);
                Hit hit = book == null ? null : books.lookup(book, cell.text(), way.by(), way.kind());
                if (hit != null) {
                    count.found++;
                    if (hit.byName()) {
                        count.byName++;
                    }
                    continue;
                }
                // A value of the spare column is told apart from the same value of the column itself.
                String code = (viaSpare ? VIA_SPARE : IN_COLUMN) + cell.text();
                int[] rows = count.missing.get(code);
                if (rows == null) {
                    rows = new int[1];
                    count.missing.put(code, rows);
                    count.lostZero.put(code, book != null && books.lostZero(book, cell.text()));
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

        /** The number columns in the order of the file: the sum of all the rows of data and of the loaded ones. */
        List<SumCol> sums(double[] all, double[] loadedRows) {
            List<SumCol> sums = new ArrayList<>();
            for (int at : numbers) {
                sums.add(new SumCol(loaded.get(at).letters(), all[at], loadedRows[at]));
            }
            return sums;
        }

        List<LinkStat> stats() {
            List<LinkStat> stats = new ArrayList<>();
            for (int index = 0; index < links.size(); index++) {
                Link link = links.get(index);
                Count count = counts.get(index);
                List<Missing> missing = new ArrayList<>();
                String via = link.spare() < 0 ? null : loaded.get(link.spare()).letters();
                count.missing.forEach((code, rows) -> missing.add(new Missing(
                        code.substring(1),
                        rows[0],
                        Boolean.TRUE.equals(count.lostZero.get(code)),
                        code.startsWith(VIA_SPARE) ? via : null)));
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
