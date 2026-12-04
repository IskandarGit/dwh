package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Format;
import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Paint;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import java.util.ArrayList;
import java.util.List;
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
    static final double WHOLE = 1e-9;
    static final int DIGITS = 15;
    static final int DECIMALS_PERCENT = 1;
    static final int DECIMALS_FRACTION = 2;

    /** The widths of the signs are told for a font of this size, in pixels of the screen. */
    static final double FONT_PX = 13;

    static final double BOLD = 1.07;
    static final double UPPER = 1.07;
    static final double LINE = 1.25;
    static final double LABEL_PAD_ROW_PX = 6;
    static final double HEAD_PAD_PX = 12;
    static final double CELL_PAD_PX = 20;
    static final double VALUE_PAD_PX = 24;
    static final double LABEL_PAD_PX = 26;
    static final double GROUP_PAD_PX = 22;
    static final double GROUP_HEAD_MAX_PX = 170;
    static final double INDENT_PX = 18;
    static final int LABEL_MIN_ALONE_PX = 140;
    static final int LABEL_MIN_PX = 90;
    static final int LABEL_MAX_PX = 340;

    /** The columns of labels stay in place while they take no more than half of a window this wide. */
    static final int WINDOW_PX = 1280;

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

    final List<Col> cols;
    final List<Row> rows = new ArrayList<>();
    final List<String> heads = new ArrayList<>();
    final List<String> names = new ArrayList<>();
    final List<String> kinds;
    final List<List<String>> colParts = new ArrayList<>();
    final List<HeadCell> head = new ArrayList<>();
    final int colCuts;
    final int valueCount;
    final int[] decimals;
    private final boolean[] newGroup;
    final String totalWord;
    final Format format;
    private final List<String> keys;
    final double size;
    private final double scale;

    private final SbpReportSizes sizes;

    private final SbpReportLookPlan plan;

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
        this.sizes = new SbpReportSizes(this);
        this.plan = new SbpReportLookPlan(this);
        boolean grouped = rowCuts >= 2 && subRows;
        plan.arrange(result.lines(), grouped);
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
            decimals[vi] = plan.decimalsOf(kinds.get(vi), vi);
        }
        plan.planHead();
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

    static String firstPart(String key) {
        int at = key.indexOf(SbpReportBuilder.SEP);
        return at < 0 ? key : key.substring(0, at);
    }

    private static @Nullable String first(List<String> parts) {
        return parts.isEmpty() ? null : parts.getFirst();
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

    /** How wide a text is in the size of the format. */
    double width(String text, boolean bold) {
        return SbpReportSizes.textWidth(text, bold) * scale;
    }

    /** The widths, the heights and the texts of numbers of the report. */
    SbpReportSizes sizes() {
        return sizes;
    }
}
