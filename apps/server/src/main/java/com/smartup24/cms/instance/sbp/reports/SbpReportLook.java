package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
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
 * A counted report laid out the standard way, one way for every report: the total first, every group of rows under
 * a row of its own that carries the subtotal, a column of labels for every cut of the rows, the head by the cuts of
 * the columns, one number of decimals for a value, the widths of the columns by what stands in them. The rules know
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

    private static final String DOT = " · ";
    private static final double WHOLE = 1e-9;
    private static final int DIGITS = 15;
    private static final int DECIMALS_PERCENT = 1;
    private static final int DECIMALS_FRACTION = 2;

    /** The widths are counted for the font of the screen, in its pixels. */
    private static final double FONT_PX = 13;

    private static final double BOLD = 1.07;
    private static final double LINE_PX = FONT_PX * 1.25;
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
     * @param labels by the columns of labels; the total and a group have one
     * @param shown the same with a label left out where the row above carries it
     * @param miss a row of what is not set, empty, not in the book or has no period
     */
    record Row(String kind, List<String> labels, List<String> shown, boolean miss, List<List<@Nullable Double>> cells) {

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

    private SbpReportLook(Result result, int rowCuts, int colCuts, boolean subRows, String totalWord) {
        this.cols = result.cols();
        this.kinds = result.kinds();
        this.colCuts = colCuts;
        this.valueCount = result.values().size();
        this.totalWord = totalWord;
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
     * @param rowCuts how many fields lie on the rows of the report
     * @param colCuts how many lie on its columns
     * @param subRows the subtotals of the rows are on
     * @param totalWord how the total is named
     */
    static SbpReportLook of(Result result, int rowCuts, int colCuts, boolean subRows, String totalWord) {
        return new SbpReportLook(result, rowCuts, colCuts, subRows, totalWord);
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
                rows.add(new Row(ROW_GRAND, List.of(totalWord), List.of(totalWord), false, line.cells()));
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
                        rows.add(new Row(ROW_GROUP, name, name, SbpReportBuilder.missKey(group), sub.cells()));
                        above = null;
                    }
                }
                labels = labels.subList(1, labels.size());
            }
            rows.add(new Row(grouped ? ROW_NESTED : ROW_PLAIN, labels, once(labels, above), line.miss(), line.cells()));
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
     * A count is whole; a percent has one decimal, a ratio two; a number has none when every number of the value in
     * the report is whole, else two.
     */
    private int decimalsOf(String kind, int vi) {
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
                        head.add(new HeadCell(0, column, valueCount, colCuts, totalWord, HeadType.GROUP, at, -1, false));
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

    int decimals(int value) {
        return decimals[value];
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
            double widest = headWidth(heads.get(at));
            for (Row row : rows) {
                if (row.top() && (heads.size() > 1 || at > 0)) {
                    continue;
                }
                String label = row.top() ? row.labels().getFirst() : row.labels().get(at);
                double indent = at == 0 && row.kind().equals(ROW_NESTED) ? INDENT_PX : 0;
                widest = Math.max(widest, textWidth(label, row.top()) + indent);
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
            double number = textWidth(longestNumber(vi), true);
            values[vi] = (int) Math.ceil(Math.max(number, headWidth(names.get(vi))) + VALUE_PAD_PX);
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

    private static double cellHeight(HeadCell cell, int[] widths) {
        double room = -CELL_PAD_PX;
        for (int col = cell.col(); col < cell.col() + cell.colSpan(); col++) {
            room += widths[col];
        }
        int lines = 1;
        double line = 0;
        double space = textWidth(" ", true);
        for (String word : glue(cell.text()).split(" ")) {
            double width = textWidth(word, true);
            if (line > 0 && line + space + width > room) {
                lines++;
                line = width;
            } else {
                line += (line > 0 ? space : 0) + width;
            }
        }
        return lines * LINE_PX + HEAD_PAD_PX;
    }

    private String leaf(int col) {
        Col column = cols.get(col);
        boolean total = column.sub() || column.key().equals(SbpReportBuilder.TOTAL) || column.labels().isEmpty();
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
        String text = String.format(Locale.ROOT, "%,." + decimals + "f", rounded(value, decimals));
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

    /** The widest word of a head: a head is wrapped by words, so its column needs room for the longest one. */
    private static double headWidth(String text) {
        double widest = 0;
        for (String word : glue(text).split(" ")) {
            widest = Math.max(widest, textWidth(word, true));
        }
        return widest;
    }

    /** "Fact / Plan": the slash is not torn off the first word when the name is wrapped. */
    private static String glue(String text) {
        return text.replace(" / ", "\u00a0/ ");
    }

    /**
     * How wide a text is, in pixels of the screen. The server has no screen to measure on, so the width is told by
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
