package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumns.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The rows of a sheet that are loaded, and the ones that are not because they repeat the others: rows of totals
 * and whole cuts.
 *
 * <p>A row of totals is told by a word ("total") at the start of any of its cells, or by its numbers: every number
 * of it equals the sum of the whole block of rows above or below it, down to the next total (two rows and more,
 * within 1, some number other than zero). The passes repeat while new totals are found, so subtotals are found in
 * a chain. On a sheet with no word of total only the first or the last row may be one — the sum of all the others:
 * else a list with counts of 1 and 2 gives a false total every two rows.
 *
 * <p>A cut: a sheet where the same totals are laid out twice — by districts, then below by banks. The row that
 * starts the next cut equals the sum of every row of the cut above it. One cut is loaded.
 */
public final class SbpTotals {

    public static final String WHY_WORD = "word";
    public static final String WHY_ABOVE = "above";
    public static final String WHY_BELOW = "below";

    private static final Pattern TOTAL = SbpText.pattern("total", true);
    private static final double TOLERANCE = 1;
    private static final int TITLE_VALUES = 3;

    private SbpTotals() {}

    /**
     * Why a row is a row of totals.
     *
     * @param kind "word" — by the word; "above" / "below" — it equals the sum of the rows above / below it
     * @param word the word found
     * @param from the number of the first row of the block
     * @param to the number of the last row of the block
     * @param nested the totals found inside the block are left out of the sum
     */
    public record Why(String kind, String word, int from, int to, boolean nested) {}

    /** A row of totals: its number in Excel and the reason. */
    public record Total(int rowNo, Why why) {}

    /**
     * A cut of the sheet.
     *
     * @param firstRow the number of its first row that is loaded; 0 — it has no such row
     * @param lastRow the number of its last row that is loaded
     * @param title the first values of its key column
     */
    public record Cut(int firstRow, int lastRow, List<String> title) {}

    /**
     * @param letters the letters of the columns that are loaded
     * @param rows how many rows under the header hold anything in those columns
     * @param totals the rows of totals
     * @param cuts the cuts; empty — the sheet is one piece
     */
    public record Prepared(List<String> letters, int rows, List<Total> totals, List<Cut> cuts, List<Row> data) {}

    /** A row under the header: its number in Excel and its cells by the loaded columns. */
    public static final class Row {
        final int rowNo;
        final @Nullable Cell[] cells;
        boolean total;

        @Nullable
        Why why;

        int blockFrom = -1;
        boolean blockAbove;
        int cut;

        Row(int rowNo, @Nullable Cell[] cells) {
            this.rowNo = rowNo;
            this.cells = cells;
        }

        public int rowNo() {
            return rowNo;
        }

        public boolean total() {
            return total;
        }

        /** The number of the cut the row lies in, from 1; 0 — the sheet has no cuts. */
        public int cut() {
            return cut;
        }

        boolean byWord() {
            Why reason = why;
            return total && reason != null && reason.kind().equals(WHY_WORD);
        }
    }

    public static Prepared prepare(List<SbpColumns.Column> columns, Sheet sheet) {
        return prepareWorking(SbpColumns.working(columns), sheet);
    }

    static Prepared prepareWorking(List<Col> all, Sheet sheet) {
        List<Col> loaded = all.stream()
                .filter(col -> !col.hidden && !col.role.equals(SbpColumns.ROLE_CALC))
                .toList();
        List<Row> data = new ArrayList<>();
        if (!loaded.isEmpty()) {
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                Cell[] cells = new Cell[loaded.size()];
                boolean holds = false;
                for (int at = 0; at < cells.length; at++) {
                    cells[at] = sheet.at(row, loaded.get(at).j);
                    holds |= cells[at] != null;
                }
                if (!holds) {
                    continue;
                }
                Row one = new Row(row + 1, cells);
                String word = totalWord(cells);
                if (word != null) {
                    one.total = true;
                    one.why = new Why(WHY_WORD, word, 0, 0, false);
                }
                data.add(one);
            }
        }
        markByNumbers(loaded, data);
        List<int[]> cuts = cuts(data);
        for (int cut = 0; cut < cuts.size(); cut++) {
            for (int row = cuts.get(cut)[0]; row <= cuts.get(cut)[1]; row++) {
                data.get(row).cut = cut + 1;
            }
        }
        List<Total> totals = new ArrayList<>();
        for (Row row : data) {
            Why why = row.why;
            if (row.total && why != null) {
                totals.add(new Total(row.rowNo, why));
            }
        }
        List<Cut> shown = new ArrayList<>();
        for (int[] cut : cuts) {
            shown.add(cut(loaded, data, cut[0], cut[1]));
        }
        return new Prepared(loaded.stream().map(col -> col.letters).toList(), data.size(), totals, shown, data);
    }

    /** The word of total a text cell of the row starts with. */
    private static @Nullable String totalWord(@Nullable Cell[] cells) {
        for (Cell cell : cells) {
            if (cell == null || cell.number()) {
                continue;
            }
            Matcher word = TOTAL.matcher(cell.text());
            if (word.find()) {
                return word.group();
            }
        }
        return null;
    }

    /** The sums of the number columns of the rows, row after row. */
    private static final class Sums {
        final List<Row> data;
        final int[] numberAt;
        final int width;
        final double[] before;

        Sums(List<Col> loaded, List<Row> data) {
            this.data = data;
            List<Integer> at = new ArrayList<>();
            for (int index = 0; index < loaded.size(); index++) {
                if (loaded.get(index).role.equals(SbpColumns.ROLE_NUM)) {
                    at.add(index);
                }
            }
            numberAt = at.stream().mapToInt(Integer::intValue).toArray();
            width = numberAt.length;
            before = new double[(data.size() + 1) * Math.max(1, width)];
            for (int row = 0; row < data.size(); row++) {
                for (int q = 0; q < width; q++) {
                    before[(row + 1) * width + q] = before[row * width + q] + value(row, q);
                }
            }
        }

        double value(int row, int q) {
            Cell cell = data.get(row).cells[numberAt[q]];
            return SbpText.isNum(cell) && cell != null ? SbpText.toNum(cell) : 0;
        }

        boolean holdsNumber(int row) {
            for (int at : numberAt) {
                if (SbpText.isNum(data.get(row).cells[at])) {
                    return true;
                }
            }
            return false;
        }

        /** The row equals the sum of the rows {@code from..to}: two rows and more, some number other than zero. */
        boolean fits(int row, int from, int to) {
            if (to - from + 1 < 2) {
                return false;
            }
            boolean nonZero = false;
            for (int q = 0; q < width; q++) {
                double value = value(row, q);
                if (value != 0) {
                    nonZero = true;
                }
                if (Math.abs(value - (before[(to + 1) * width + q] - before[from * width + q])) > TOLERANCE) {
                    return false;
                }
            }
            return nonZero;
        }

        /**
         * The same, leaving out the totals already found inside the block; at least one must be left out, else it
         * is a plain block.
         */
        boolean fitsNested(int row, int from, int to) {
            int rows = 0;
            int skipped = 0;
            double[] sum = new double[width];
            for (int at = from; at <= to; at++) {
                if (data.get(at).total) {
                    skipped++;
                    continue;
                }
                rows++;
                for (int q = 0; q < width; q++) {
                    sum[q] += value(at, q);
                }
            }
            if (rows < 2 || skipped == 0) {
                return false;
            }
            boolean nonZero = false;
            for (int q = 0; q < width; q++) {
                double value = value(row, q);
                if (value != 0) {
                    nonZero = true;
                }
                if (Math.abs(value - sum[q]) > TOLERANCE) {
                    return false;
                }
            }
            return nonZero;
        }
    }

    private static void markByNumbers(List<Col> loaded, List<Row> data) {
        Sums sums = new Sums(loaded, data);
        int n = data.size();
        if (sums.width == 0) {
            return;
        }
        if (data.stream().noneMatch(row -> row.total)) {
            markOnlyEnds(sums, data);
            return;
        }
        boolean added = true;
        for (int pass = 0; pass < n && added; pass++) {
            added = false;
            int[] nextTotal = new int[n + 1];
            int[] nextWord = new int[n + 1];
            nextTotal[n] = n;
            nextWord[n] = n;
            for (int row = n - 1; row >= 0; row--) {
                nextTotal[row] = data.get(row).total ? row : nextTotal[row + 1];
                nextWord[row] = data.get(row).byWord() ? row : nextWord[row + 1];
            }
            int previous = -1;
            int previousWord = -1;
            for (int k = 0; k < n; k++) {
                Row row = data.get(k);
                if (row.total) {
                    previous = k;
                    if (row.byWord()) {
                        previousWord = k;
                    }
                    continue;
                }
                if (!sums.holdsNumber(k)) {
                    continue;
                }
                int from = previous + 1;
                int to = nextTotal[k + 1] - 1;
                int fromWord = previousWord + 1;
                int toWord = nextWord[k + 1] - 1;
                if (sums.fits(k, from, k - 1)) {
                    mark(row, data, from, k - 1, true, false);
                } else if (sums.fits(k, k + 1, to)) {
                    mark(row, data, k + 1, to, false, false);
                } else if (sums.fitsNested(k, fromWord, k - 1)) {
                    mark(row, data, fromWord, k - 1, true, true);
                } else if (sums.fitsNested(k, k + 1, toWord)) {
                    mark(row, data, k + 1, toWord, false, true);
                } else {
                    continue;
                }
                added = true;
            }
        }
    }

    /** On a sheet with no word of total: only the first or the last row, the sum of all the others. */
    private static void markOnlyEnds(Sums sums, List<Row> data) {
        int n = data.size();
        List<Integer> withNumbers = new ArrayList<>();
        for (int row = 0; row < n; row++) {
            if (sums.holdsNumber(row)) {
                withNumbers.add(row);
            }
        }
        if (withNumbers.size() < 3) {
            return;
        }
        int first = withNumbers.getFirst();
        int last = withNumbers.getLast();
        if (sums.fits(first, first + 1, n - 1)) {
            Row row = data.get(first);
            row.total = true;
            row.why = new Why(WHY_BELOW, "", data.get(first + 1).rowNo, data.get(n - 1).rowNo, false);
        } else if (sums.fits(last, 0, last - 1)) {
            Row row = data.get(last);
            row.total = true;
            row.why = new Why(WHY_ABOVE, "", data.getFirst().rowNo, data.get(last - 1).rowNo, false);
        }
    }

    private static void mark(Row row, List<Row> data, int from, int to, boolean above, boolean nested) {
        row.total = true;
        row.blockFrom = from;
        row.blockAbove = above;
        row.why = new Why(above ? WHY_ABOVE : WHY_BELOW, "", data.get(from).rowNo, data.get(to).rowNo, nested);
    }

    /** The cuts as ranges of rows; empty — the sheet is one piece. */
    private static List<int[]> cuts(List<Row> data) {
        List<int[]> cuts = new ArrayList<>();
        int start = 0;
        for (int k = 0; k < data.size(); k++) {
            Row row = data.get(k);
            if (!row.total || row.blockFrom < 0 || !row.blockAbove) {
                continue;
            }
            int first = start;
            while (first < k && data.get(first).total) {
                first++;
            }
            if (first >= k || row.blockFrom != first) {
                continue;
            }
            boolean rowsBelow = false;
            for (int below = k + 1; below < data.size(); below++) {
                rowsBelow |= !data.get(below).total;
            }
            if (!rowsBelow) {
                continue;
            }
            cuts.add(new int[] {start, k - 1});
            start = k;
        }
        cuts.add(new int[] {start, data.size() - 1});
        return cuts.size() > 1 ? cuts : List.of();
    }

    private static Cut cut(List<Col> loaded, List<Row> data, int from, int to) {
        List<Row> rows = new ArrayList<>();
        for (int at = from; at <= to; at++) {
            if (!data.get(at).total) {
                rows.add(data.get(at));
            }
        }
        if (rows.isEmpty()) {
            return new Cut(0, 0, List.of());
        }
        int key = -1;
        for (int at = 0; at < loaded.size() && key < 0; at++) {
            if (loaded.get(at).link()) {
                key = at;
            }
        }
        for (int at = 0; at < loaded.size() && key < 0; at++) {
            if (loaded.get(at).role.equals(SbpColumns.ROLE_TEXT) && holdsWord(rows, at)) {
                key = at;
            }
        }
        List<String> title = new ArrayList<>();
        if (key >= 0) {
            for (Row row : rows) {
                Cell cell = row.cells[key];
                if (cell != null && title.size() < TITLE_VALUES) {
                    title.add(cell.text());
                }
            }
        }
        return new Cut(rows.getFirst().rowNo, rows.getLast().rowNo, title);
    }

    private static boolean holdsWord(List<Row> rows, int column) {
        for (Row row : rows) {
            Cell cell = row.cells[column];
            if (cell != null && cell.word()) {
                return true;
            }
        }
        return false;
    }
}
