package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Paint;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A counted report laid out one way for every report: the total first, every group of rows under a row of its own
 * that carries the subtotal, a column of labels for every cut of the rows, the head by the cuts of the columns, one
 * number of decimals for a value, the widths of the columns by what stands in them. What a part of the report is
 * painted with, how many decimals a value has and how wide a column is are told by the format; the rules know
 * nothing of a customer or of a report: they read only the shape of the table.
 */
final class SbpReportLook {

    static final String ROW_GRAND = "grand";
    static final String ROW_GROUP = "group";
    static final String ROW_NESTED = "nested";
    static final String ROW_PLAIN = "plain";

    /** A head of a column of labels, a head of a group of columns, the name of a value. */
    enum HeadType {
        LABEL,
        GROUP,
        VALUE
    }

    /** The decimals of a value shown as it is: two at most, no zeros added. */
    static final int AS_IS = -1;

    private static final String DOT = " · ";
    private static final double WHOLE = 1e-9;
    private static final int DIGITS = 15;
    private static final int DECIMALS_PERCENT = 1;
    private static final int DECIMALS_FRACTION = 2;

    /** The widths of the signs are told for a font of this size, in pixels of the screen. */
    private static final double FONT_PX = 13;

    private static final double BOLD = 1.07;
    private static final double UPPER = 1.07;
    private static final double LINE = 1.25;
    private static final double LABEL_PAD_ROW_PX = 6;
    private static final double HEAD_PAD_PX = 12;
    private static final double CELL_PAD_PX = 20;
    private static final double VALUE_PAD_PX = 24;
    private static final double LABEL_PAD_PX = 26;
    private static final double GROUP_PAD_PX = 22;
    private static final double GROUP_HEAD_MAX_PX = 170;
    private static final double INDENT_PX = 18;
    private static final int LABEL_MIN_ALONE_PX = 140;
    private static final int LABEL_MIN_PX = 90;
    private static final int LABEL_MAX_PX = 340;

    /** The columns of labels stay in place while they take no more than half of a window this wide. */
    private static final int WINDOW_PX = 1280;

    /**
     * A row as it is shown.
     *
     * @param kind one of the {@code ROW_*}
     * @param key what a format names the row with: the key of its line; of a group — the key of its first cut
     * @param labels by the columns of labels; the total and a group have one
     * @param shown the same with a label left out where the row above carries it
     * @param miss a row of what is not set, empty, not in the book or has no period
     */
    record Row(
            String kind,
            String key,
            List<String> labels,
            List<String> shown,
            boolean miss,
            List<List<@Nullable Double>> cells) {

        boolean top() {
            return kind.equals(ROW_GRAND) || kind.equals(ROW_GROUP);
        }
    }

    /**
     * A cell of the head.
     *
     * @param row the row of the head it starts in, from 0
     * @param col the column of the sheet it starts in, from 0
     * @param at the column of labels of a {@code LABEL}; the column of the table of a {@code GROUP} or a {@code VALUE}
     * @param value the value a {@code VALUE} names
     * @param upper a cut of the columns that has cuts under it
     */
    record HeadCell(
            int row, int col, int colSpan, int rowSpan, String text, HeadType type, int at, int value, boolean upper) {}

    private final List<Col> cols;
    private final List<Row> rows = new ArrayList<>();
    private final List<String> heads = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final List<String> kinds;
    private final List<List<String>> colParts = new ArrayList<>();
    private final List<HeadCell> head = new ArrayList<>();
    private final int colCuts;
    private final int valueCount;
    private final int[] decimals;
    private final boolean[] newGroup;
    private final String totalWord;
    private final Format format;
    private final List<String> keys;
    private final double size;
    private final double scale;

    private SbpReportLook(
            Result result,
            int rowCuts,
            int colCuts,
            boolean subRows,
            String totalWord,
            Format format,
            List<String> keys) {
        this.cols = result.cols();
        this.kinds = result.kinds();
        this.colCuts = colCuts;
        this.valueCount = result.values().size();
        this.totalWord = totalWord;
        this.format = format;
        this.keys = keys;
        this.size = format.size() == null ? FONT_PX : format.size();
        this.scale = size / FONT_PX;
        boolean grouped = rowCuts >= 2 && subRows;
        arrange(result.lines(), grouped);
        List<String> rowHeads = result.rowHeads();
        if (grouped) {
            heads.add(rowHeads.get(0) + DOT + rowHeads.get(1));
            heads.addAll(rowHeads.subList(2, rowHeads.size()));
        } else if (rowCuts > 0) {
            heads.addAll(rowHeads);
        } else {
            heads.add("");
        }
        // Two values that read alike in short are told apart by their full names.
        List<String> shortNames = result.shortValues();
        for (int at = 0; at < shortNames.size(); at++) {
            String name = shortNames.get(at);
            boolean twice = shortNames.indexOf(name) != shortNames.lastIndexOf(name);
            names.add(twice ? result.values().get(at) : name);
        }
        this.newGroup = new boolean[cols.size()];
        for (int at = 0; at < cols.size(); at++) {
            Col col = cols.get(at);
            List<String> parts = col.key().equals(SbpReportBuilder.TOTAL)
                    ? List.of()
                    : col.sub()
                            ? List.of(firstPart(col.key()))
                            : List.of(col.key().split(SbpReportBuilder.SEP, -1));
            colParts.add(parts);
            boolean other = parts.isEmpty() || !parts.getFirst().equals(first(colParts.get(Math.max(0, at - 1))));
            newGroup[at] = colCuts >= 2 && at > 0 && other;
        }
        this.decimals = new int[valueCount];
        for (int vi = 0; vi < valueCount; vi++) {
            decimals[vi] = decimalsOf(kinds.get(vi), vi);
        }
        planHead();
    }

    /**
     * A report in the standard format.
     *
     * @param rowCuts how many fields lie on the rows of the report
     * @param colCuts how many lie on its columns
     * @param subRows the subtotals of the rows are on
     * @param totalWord how the total is named
     */
    static SbpReportLook of(Result result, int rowCuts, int colCuts, boolean subRows, String totalWord) {
        return of(result, rowCuts, colCuts, subRows, totalWord, SbpReportFormats.standard(), result.values());
    }

    /**
     * @param format the format in force, whole: the one of the organization with what the report changes over it
     * @param keys what the format names the values of the report with, see {@link SbpReportFormat#valueKeys}
     */
    static SbpReportLook of(
            Result result,
            int rowCuts,
            int colCuts,
            boolean subRows,
            String totalWord,
            Format format,
            List<String> keys) {
        return new SbpReportLook(result, rowCuts, colCuts, subRows, totalWord, format, keys);
    }

    private static String firstPart(String key) {
        int at = key.indexOf(SbpReportBuilder.SEP);
        return at < 0 ? key : key.substring(0, at);
    }

    private static @Nullable String first(List<String> parts) {
        return parts.isEmpty() ? null : parts.getFirst();
    }

    private void arrange(List<Line> lines, boolean grouped) {
        Map<String, Line> subs = new HashMap<>();
        for (Line line : lines) {
            if (line.kind().equals(SbpReportBuilder.KIND_SUB)) {
                subs.put(line.key(), line);
            }
        }
        String lastGroup = null;
        List<String> above = null;
        for (Line line : lines) {
            if (line.kind().equals(SbpReportBuilder.KIND_SUB)) {
                continue;
            }
            if (line.kind().equals(SbpReportBuilder.KIND_TOTAL)) {
                rows.add(new Row(
                        ROW_GRAND,
                        SbpReportBuilder.TOTAL,
                        List.of(totalWord),
                        List.of(totalWord),
                        false,
                        line.cells()));
                above = null;
                continue;
            }
            List<String> labels = line.labels();
            if (grouped) {
                String group = firstPart(line.key());
                if (!group.equals(lastGroup)) {
                    lastGroup = group;
                    Line sub = subs.get(group + SbpReportBuilder.SEP + SbpReportBuilder.SUB);
                    if (sub != null) {
                        List<String> name = List.of(labels.getFirst());
                        rows.add(new Row(ROW_GROUP, group, name, name, SbpReportBuilder.missKey(group), sub.cells()));
                        above = null;
                    }
                }
                labels = labels.subList(1, labels.size());
            }
            // A label the row above carries is written once, unless the format repeats it in every row.
            List<String> shown = Boolean.TRUE.equals(format.repeat()) ? labels : once(labels, above);
            rows.add(new Row(grouped ? ROW_NESTED : ROW_PLAIN, line.key(), labels, shown, line.miss(), line.cells()));
            above = labels;
        }
    }

    /** A label the row above carries is written once: left out here while everything before it repeats too. */
    private static List<String> once(List<String> labels, @Nullable List<String> above) {
        List<String> shown = new ArrayList<>(labels.size());
        boolean same = above != null;
        for (int at = 0; at < labels.size(); at++) {
            String label = labels.get(at);
            same = same && above != null && above.get(at).equals(label) && at < labels.size() - 1;
            shown.add(same ? "" : label);
        }
        return shown;
    }

    /**
     * How many decimals a value has. The format says it for the value itself, else for its kind, else — for a
     * number — for the whole report. Where nothing is said: a count is whole; a percent has one decimal, a ratio
     * two; a number has none when every number of the value in the report is whole, else two.
     */
    private int decimalsOf(String kind, int vi) {
        Integer own = format.measure(key(vi)).dec();
        if (own != null) {
            return own;
        }
        Integer byKind = format.kind(kind).dec();
        if (byKind != null) {
            return byKind;
        }
        String asked = kind.equals(SbpReportBuilder.KIND_NUMBER) ? format.dec() : null;
        if (SbpReportFormat.DECIMALS_AS_IS.equals(asked)) {
            return AS_IS;
        }
        if (asked != null && !asked.equals(SbpReportFormat.DECIMALS_AUTO)) {
            return Integer.parseInt(asked);
        }
        if (kind.equals(SbpReportBuilder.KIND_COUNT)) {
            return 0;
        }
        if (kind.equals(SbpReportBuilder.KIND_PERCENT)) {
            return DECIMALS_PERCENT;
        }
        if (kind.equals(SbpReportBuilder.KIND_RATIO)) {
            return DECIMALS_FRACTION;
        }
        for (Row row : rows) {
            for (List<@Nullable Double> cell : row.cells()) {
                Double value = cell.get(vi);
                if (value != null && Math.abs(value - Math.rint(value)) >= WHOLE) {
                    return DECIMALS_FRACTION;
                }
            }
        }
        return 0;
    }

    /**
     * The head: a head for every column of labels; a row for every cut of the columns, where a cut joins the columns
     * under it; the names of the values under them. With no cut on the columns the head is one row.
     */
    private void planHead() {
        int headRows = headRows();
        int from = heads.size();
        for (int at = 0; at < heads.size(); at++) {
            head.add(new HeadCell(0, at, 1, headRows, heads.get(at), HeadType.LABEL, at, -1, false));
        }
        for (int cut = 0; cut < colCuts; cut++) {
            int at = 0;
            while (at < cols.size()) {
                Col col = cols.get(at);
                int column = from + at * valueCount;
                if (col.key().equals(SbpReportBuilder.TOTAL)) {
                    if (cut == 0) {
                        head.add(
                                new HeadCell(0, column, valueCount, colCuts, totalWord, HeadType.GROUP, at, -1, false));
                    }
                    at++;
                    continue;
                }
                if (col.sub()) {
                    if (cut == 1) {
                        head.add(new HeadCell(
                                1, column, valueCount, colCuts - 1, totalWord, HeadType.GROUP, at, -1, false));
                    }
                    at++;
                    continue;
                }
                List<String> prefix = colParts.get(at).subList(0, cut + 1);
                int next = at + 1;
                while (next < cols.size() && under(next, cut, prefix)) {
                    next++;
                }
                String text = cut < col.labels().size() ? col.labels().get(cut) : "";
                head.add(new HeadCell(
                        cut, column, (next - at) * valueCount, 1, text, HeadType.GROUP, at, -1, cut < colCuts - 1));
                at = next;
            }
        }
        for (int at = 0; at < cols.size(); at++) {
            for (int vi = 0; vi < valueCount; vi++) {
                head.add(new HeadCell(
                        headRows - 1, from + at * valueCount + vi, 1, 1, names.get(vi), HeadType.VALUE, at, vi, false));
            }
        }
    }

    /** The column stands under the cut that starts with these parts: the total of the first cut — under that cut. */
    private boolean under(int at, int cut, List<String> prefix) {
        Col col = cols.get(at);
        if (col.key().equals(SbpReportBuilder.TOTAL)) {
            return false;
        }
        List<String> parts = colParts.get(at);
        if (col.sub()) {
            return cut == 0 && parts.getFirst().equals(prefix.getFirst());
        }
        return parts.size() > cut && parts.subList(0, cut + 1).equals(prefix);
    }

    List<Row> rows() {
        return rows;
    }

    List<Col> cols() {
        return cols;
    }

    List<HeadCell> head() {
        return head;
    }

    /** How many rows the head takes. */
    int headRows() {
        return colCuts + 1;
    }

    /** How many columns of labels the table has. */
    int labelCols() {
        return heads.size();
    }

    int colCuts() {
        return colCuts;
    }

    int valueCount() {
        return valueCount;
    }

    String kind(int value) {
        return kinds.get(value);
    }

    /** How many decimals the value has; {@link #AS_IS} — as it is. */
    int decimals(int value) {
        return decimals[value];
    }

    Format format() {
        return format;
    }

    /** What the format names the value with. */
    String key(int value) {
        return value < keys.size() ? keys.get(value) : "";
    }

    /** The size of the letters, in pixels of the screen. */
    double size() {
        return size;
    }

    // ---- what a part of the report is painted with

    /**
     * What a number of the table is painted with. The order of the rules is one for every report: the kind of the
     * row, the kind of the value, the value, the groups of its column, the column of a total or of a subtotal, the
     * row of a subtotal or of the total, the row of what is not in a book, the row itself.
     */
    Paint cellPaint(Row row, int col, int value) {
        Paint paint = Paint.NONE;
        if (!row.top()) {
            paint = paint.painted(format.part(rowPart(row)));
        }
        paint = paint.painted(format.kind(kinds.get(value))).painted(format.measure(key(value)));
        for (String part : colParts.get(col)) {
            paint = paint.painted(format.group(part));
        }
        Col column = cols.get(col);
        if (column.sub()) {
            paint = paint.painted(format.part(SbpReportFormat.PART_SUB_COLUMN));
        } else if (column.key().equals(SbpReportBuilder.TOTAL) && colCuts > 0) {
            paint = paint.painted(format.part(SbpReportFormat.PART_TOTAL_COLUMN));
        }
        if (row.top()) {
            paint = paint.painted(format.part(rowPart(row)));
        }
        if (row.miss()) {
            paint = paint.painted(format.part(SbpReportFormat.PART_MISS));
        }
        return paint.painted(format.row(row.key()));
    }

    /** What the labels of a row are painted with: the columns of labels, the kind of the row, the row itself. */
    Paint labelPaint(Row row) {
        Paint paint =
                Paint.NONE.painted(format.part(SbpReportFormat.PART_LABEL)).painted(format.part(rowPart(row)));
        if (row.miss()) {
            paint = paint.painted(format.part(SbpReportFormat.PART_MISS));
        }
        return paint.painted(format.row(row.key()));
    }

    /** What a cell of the head is painted with: the names of the values apart from the rest of the head. */
    Paint headPaint(HeadCell cell) {
        boolean value = cell.type() == HeadType.VALUE;
        return Paint.NONE.painted(format.part(value ? SbpReportFormat.PART_HEAD_VALUES : SbpReportFormat.PART_HEAD));
    }

    private static String rowPart(Row row) {
        return row.kind().equals(ROW_PLAIN) ? SbpReportFormat.PART_ROW : row.kind();
    }

    /** The column of the table starts a group of columns of another first cut: a heavier line parts them. */
    boolean newGroup(int col) {
        return newGroup[col];
    }

    /** How many columns the sheet has. */
    int width() {
        return heads.size() + cols.size() * valueCount;
    }

    // ---- the widths: by what stands in a column

    /** The widths of the columns of labels, in pixels of the screen. */
    int[] labelWidths() {
        int[] widths = new int[heads.size()];
        for (int at = 0; at < widths.length; at++) {
            Integer own = format.labelColumn(at).width();
            if (own != null) {
                widths[at] = own;
                continue;
            }
            double widest = headWidth(heads.get(at));
            for (Row row : rows) {
                if (row.top() && (heads.size() > 1 || at > 0)) {
                    continue;
                }
                String label =
                        row.top() ? row.labels().getFirst() : row.labels().get(at);
                double indent = at == 0 && row.kind().equals(ROW_NESTED) ? INDENT_PX : 0;
                widest = Math.max(widest, width(label, row.top()) + indent);
            }
            int least = heads.size() == 1 ? LABEL_MIN_ALONE_PX : LABEL_MIN_PX;
            widths[at] = Math.max(least, Math.min(LABEL_MAX_PX, (int) Math.ceil(widest + LABEL_PAD_PX)));
        }
        return widths;
    }

    /**
     * The widths of all the columns of the sheet: the labels, then for every column of the table its values. A value
     * is as wide as its longest number or the longest word of its name; a group of columns leaves room for the
     * longest word of its head.
     */
    int[] columnWidths() {
        int[] labels = labelWidths();
        int[] values = new int[valueCount];
        double sum = 0;
        for (int vi = 0; vi < valueCount; vi++) {
            Integer own = format.measure(key(vi)).width();
            double number = width(longestNumber(vi), true);
            values[vi] = own != null ? own : (int) Math.ceil(Math.max(number, headWidth(names.get(vi))) + VALUE_PAD_PX);
            sum += values[vi];
        }
        int[] widths = new int[width()];
        System.arraycopy(labels, 0, widths, 0, labels.length);
        for (int at = 0; at < cols.size(); at++) {
            double need = colCuts > 0 ? Math.min(headWidth(leaf(at)), GROUP_HEAD_MAX_PX) + GROUP_PAD_PX : 0;
            int more = need > sum && valueCount > 0 ? (int) Math.ceil((need - sum) / valueCount) : 0;
            for (int vi = 0; vi < valueCount; vi++) {
                widths[labels.length + at * valueCount + vi] = values[vi] + more;
            }
        }
        return widths;
    }

    /** How many columns of labels stay in place: all of them while they take no more than half of a window. */
    int frozenLabels() {
        int sum = 0;
        for (int width : labelWidths()) {
            sum += width;
        }
        return heads.size() == 1 || sum * 2 <= WINDOW_PX ? heads.size() : 1;
    }

    /** The heights of the rows of the head, in pixels: a name is wrapped by words within its columns. */
    double[] headHeights(int[] widths) {
        double[] heights = new double[headRows()];
        for (HeadCell cell : head) {
            if (cell.rowSpan() == 1) {
                heights[cell.row()] = Math.max(heights[cell.row()], cellHeight(cell, widths));
            }
        }
        for (HeadCell cell : head) {
            if (cell.rowSpan() > 1) {
                double has = 0;
                for (int row = cell.row(); row < cell.row() + cell.rowSpan(); row++) {
                    has += heights[row];
                }
                double need = cellHeight(cell, widths);
                if (need > has) {
                    heights[cell.row() + cell.rowSpan() - 1] += need - has;
                }
            }
        }
        return heights;
    }

    private double cellHeight(HeadCell cell, int[] widths) {
        double room = -CELL_PAD_PX;
        for (int col = cell.col(); col < cell.col() + cell.colSpan(); col++) {
            room += widths[col];
        }
        boolean wrapped = !Boolean.FALSE.equals(format.wrap());
        return lines(headText(cell.text()), room, true, wrapped) * size() * LINE + HEAD_PAD_PX;
    }

    /** How many lines a text takes in a room this wide when it is wrapped by words. */
    private int lines(String text, double room, boolean bold, boolean wrapped) {
        if (!wrapped) {
            return 1;
        }
        int lines = 1;
        double line = 0;
        double space = width(" ", bold);
        for (String word : glue(text).split(" ")) {
            double width = width(word, bold);
            if (line > 0 && line + space + width > room) {
                lines++;
                line = width;
            } else {
                line += (line > 0 ? space : 0) + width;
            }
        }
        return lines;
    }

    /**
     * The height of a row of the table, in pixels: the height the format sets, and more when long labels are
     * wrapped and one of the row needs more lines.
     */
    double rowHeight(Row row, int[] widths) {
        Integer set = format.rowH();
        double height = set == null ? 0 : set;
        if (!Boolean.TRUE.equals(format.wrapLabels()) || row.top()) {
            return height;
        }
        for (int at = 0; at < row.shown().size(); at++) {
            double indent = at == 0 && row.kind().equals(ROW_NESTED) ? INDENT_PX : 0;
            int lines = lines(row.shown().get(at), widths[at] - CELL_PAD_PX - indent, false, true);
            height = Math.max(height, lines * size() * LINE + LABEL_PAD_ROW_PX);
        }
        return height;
    }

    /** A text of the head as it is written: in capital letters when the format asks for them. */
    String headText(String text) {
        return Boolean.TRUE.equals(format.upper()) ? text.toUpperCase(Locale.ROOT) : text;
    }

    private String leaf(int col) {
        Col column = cols.get(col);
        boolean total = column.sub()
                || column.key().equals(SbpReportBuilder.TOTAL)
                || column.labels().isEmpty();
        return total ? totalWord : column.labels().getLast();
    }

    private String longestNumber(int vi) {
        String longest = "";
        for (Row row : rows) {
            for (List<@Nullable Double> cell : row.cells()) {
                String text = numberText(cell.get(vi), kinds.get(vi), decimals[vi]);
                if (text.length() > longest.length()) {
                    longest = text;
                }
            }
        }
        return longest;
    }

    /** A number as the screen writes it, for its width alone: groups of three digits, the sign of percent. */
    static String numberText(@Nullable Double value, String kind, int decimals) {
        if (value == null) {
            return "";
        }
        BigDecimal number =
                decimals == AS_IS ? rounded(value, DECIMALS_FRACTION).stripTrailingZeros() : rounded(value, decimals);
        String text = String.format(Locale.ROOT, "%,." + Math.max(0, number.scale()) + "f", number);
        return text.replace(',', ' ') + (kind.equals(SbpReportBuilder.KIND_PERCENT) ? " %" : "");
    }

    /**
     * A number as Excel shows it with so many decimals: taken to fifteen digits, as Excel keeps it, and a half goes
     * away from zero (49.525 is 49.53).
     */
    static BigDecimal rounded(double value, int decimals) {
        if (Math.abs(value) < WHOLE) {
            return BigDecimal.ZERO.setScale(decimals);
        }
        return exact(value).setScale(decimals, RoundingMode.HALF_UP);
    }

    /** A number to fifteen digits: what Excel keeps of it. */
    static BigDecimal exact(double value) {
        return new BigDecimal(value).round(new MathContext(DIGITS, RoundingMode.HALF_UP));
    }

    /**
     * How wide a head is: a head wrapped by words needs room for its longest word, one that is not wrapped — for
     * the whole of it; capital letters take a little more.
     */
    private double headWidth(String text) {
        String written = headText(text);
        double widest = 0;
        if (Boolean.FALSE.equals(format.wrap())) {
            widest = width(written, true);
        } else {
            for (String word : glue(written).split(" ")) {
                widest = Math.max(widest, width(word, true));
            }
        }
        return widest * (Boolean.TRUE.equals(format.upper()) ? UPPER : 1);
    }

    /** How wide a text is in the size of the format. */
    private double width(String text, boolean bold) {
        return textWidth(text, bold) * scale;
    }

    /** "Fact / Plan": the slash is not torn off the first word when the name is wrapped. */
    private static String glue(String text) {
        return text.replace(" / ", "\u00a0/ ");
    }

    /**
     * How wide a text is in the standard size, in pixels of the screen. The server has no screen to measure on, so the width is told by
     * the signs: a digit, a narrow sign, a capital letter, a small one. It errs on the wide side — a number must
     * never be cut.
     */
    static double textWidth(String text, boolean bold) {
        double ems = 0;
        for (int at = 0; at < text.length(); at++) {
            ems += emsOf(text.charAt(at));
        }
        return ems * FONT_PX * (bold ? BOLD : 1);
    }

    private static double emsOf(char sign) {
        if (sign >= '0' && sign <= '9') {
            return 0.56;
        }
        if (sign == ' ' || sign == '\u00a0') {
            return 0.28;
        }
        if (".,:;!'|il".indexOf(sign) >= 0) {
            return 0.26;
        }
        if ("()[]/-\"".indexOf(sign) >= 0) {
            return 0.4;
        }
        if ("–«»".indexOf(sign) >= 0) {
            return 0.52;
        }
        if ("%—".indexOf(sign) >= 0) {
            return 0.9;
        }
        // A letter is taken a little wider than the average one: the wide letters of any alphabet fit in.
        return Character.isUpperCase(sign) ? 0.76 : 0.62;
    }
}
