package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** The sizes of a laid out report: the widths of its columns, the heights of its rows and of its header, and how a number is written. */
final class SbpReportSizes {

    private final SbpReportLook owner;

    SbpReportSizes(SbpReportLook owner) {
        this.owner = owner;
    }

    /** The widths of the columns of labels, in pixels of the screen. */
    int[] labelWidths() {
        int[] widths = new int[owner.heads.size()];
        for (int at = 0; at < widths.length; at++) {
            Integer own = owner.format.labelColumn(at).width();
            if (own != null) {
                widths[at] = own;
                continue;
            }
            double widest = headWidth(owner.heads.get(at));
            for (Row row : owner.rows) {
                if (row.top() && (owner.heads.size() > 1 || at > 0)) {
                    continue;
                }
                String label =
                        row.top() ? row.labels().getFirst() : row.labels().get(at);
                double indent = at == 0 && row.kind().equals(SbpReportLook.ROW_NESTED) ? SbpReportLook.INDENT_PX : 0;
                widest = Math.max(widest, owner.width(label, row.top()) + indent);
            }
            int least = owner.heads.size() == 1 ? SbpReportLook.LABEL_MIN_ALONE_PX : SbpReportLook.LABEL_MIN_PX;
            widths[at] = Math.max(
                    least, Math.min(SbpReportLook.LABEL_MAX_PX, (int) Math.ceil(widest + SbpReportLook.LABEL_PAD_PX)));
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
        int[] values = new int[owner.valueCount];
        double sum = 0;
        for (int vi = 0; vi < owner.valueCount; vi++) {
            Integer own = owner.format.measure(owner.key(vi)).width();
            double number = owner.width(longestNumber(vi), true);
            values[vi] = own != null
                    ? own
                    : (int) Math.ceil(Math.max(number, headWidth(owner.names.get(vi))) + SbpReportLook.VALUE_PAD_PX);
            sum += values[vi];
        }
        int[] widths = new int[owner.width()];
        System.arraycopy(labels, 0, widths, 0, labels.length);
        for (int at = 0; at < owner.cols.size(); at++) {
            double need = owner.colCuts > 0
                    ? Math.min(headWidth(leaf(at)), SbpReportLook.GROUP_HEAD_MAX_PX) + SbpReportLook.GROUP_PAD_PX
                    : 0;
            int more = need > sum && owner.valueCount > 0 ? (int) Math.ceil((need - sum) / owner.valueCount) : 0;
            for (int vi = 0; vi < owner.valueCount; vi++) {
                widths[labels.length + at * owner.valueCount + vi] = values[vi] + more;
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
        return owner.heads.size() == 1 || sum * 2 <= SbpReportLook.WINDOW_PX ? owner.heads.size() : 1;
    }

    /** The heights of the rows of the head, in pixels: a name is wrapped by words within its columns. */
    double[] headHeights(int[] widths) {
        double[] heights = new double[owner.headRows()];
        for (HeadCell cell : owner.head) {
            if (cell.rowSpan() == 1) {
                heights[cell.row()] = Math.max(heights[cell.row()], cellHeight(cell, widths));
            }
        }
        for (HeadCell cell : owner.head) {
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

    double cellHeight(HeadCell cell, int[] widths) {
        double room = -SbpReportLook.CELL_PAD_PX;
        for (int col = cell.col(); col < cell.col() + cell.colSpan(); col++) {
            room += widths[col];
        }
        boolean wrapped = !Boolean.FALSE.equals(owner.format.wrap());
        return lines(headText(cell.text()), room, true, wrapped) * owner.size() * SbpReportLook.LINE
                + SbpReportLook.HEAD_PAD_PX;
    }

    /** How many lines a text takes in a room this wide when it is wrapped by words. */
    int lines(String text, double room, boolean bold, boolean wrapped) {
        if (!wrapped) {
            return 1;
        }
        int lines = 1;
        double line = 0;
        double space = owner.width(" ", bold);
        for (String word : glue(text).split(" ")) {
            double width = owner.width(word, bold);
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
        Integer set = owner.format.rowH();
        double height = set == null ? 0 : set;
        if (!Boolean.TRUE.equals(owner.format.wrapLabels()) || row.top()) {
            return height;
        }
        for (int at = 0; at < row.shown().size(); at++) {
            double indent = at == 0 && row.kind().equals(SbpReportLook.ROW_NESTED) ? SbpReportLook.INDENT_PX : 0;
            int lines = lines(row.shown().get(at), widths[at] - SbpReportLook.CELL_PAD_PX - indent, false, true);
            height = Math.max(height, lines * owner.size() * SbpReportLook.LINE + SbpReportLook.LABEL_PAD_ROW_PX);
        }
        return height;
    }

    /** A text of the head as it is written: in capital letters when the format asks for them. */
    String headText(String text) {
        return Boolean.TRUE.equals(owner.format.upper()) ? text.toUpperCase(Locale.ROOT) : text;
    }

    String leaf(int col) {
        Col column = owner.cols.get(col);
        boolean total = column.sub()
                || column.key().equals(SbpReportBuilder.TOTAL)
                || column.labels().isEmpty();
        return total ? owner.totalWord : column.labels().getLast();
    }

    String longestNumber(int vi) {
        String longest = "";
        for (Row row : owner.rows) {
            for (List<@Nullable Double> cell : row.cells()) {
                String text = numberText(cell.get(vi), owner.kinds.get(vi), owner.decimals[vi]);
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
        BigDecimal number = decimals == SbpReportLook.AS_IS
                ? rounded(value, SbpReportLook.DECIMALS_FRACTION).stripTrailingZeros()
                : rounded(value, decimals);
        String text = String.format(Locale.ROOT, "%,." + Math.max(0, number.scale()) + "f", number);
        return text.replace(',', ' ') + (kind.equals(SbpReportBuilder.KIND_PERCENT) ? " %" : "");
    }

    /**
     * A number as Excel shows it with so many decimals: taken to fifteen digits, as Excel keeps it, and a half goes
     * away from zero (49.525 is 49.53).
     */
    static BigDecimal rounded(double value, int decimals) {
        if (Math.abs(value) < SbpReportLook.WHOLE) {
            return BigDecimal.ZERO.setScale(decimals);
        }
        return exact(value).setScale(decimals, RoundingMode.HALF_UP);
    }

    /** A number to fifteen digits: what Excel keeps of it. */
    static BigDecimal exact(double value) {
        return new BigDecimal(value).round(new MathContext(SbpReportLook.DIGITS, RoundingMode.HALF_UP));
    }

    /**
     * How wide a head is: a head wrapped by words needs room for its longest word, one that is not wrapped — for
     * the whole of it; capital letters take a little more.
     */
    double headWidth(String text) {
        String written = headText(text);
        double widest = 0;
        if (Boolean.FALSE.equals(owner.format.wrap())) {
            widest = owner.width(written, true);
        } else {
            for (String word : glue(written).split(" ")) {
                widest = Math.max(widest, owner.width(word, true));
            }
        }
        return widest * (Boolean.TRUE.equals(owner.format.upper()) ? SbpReportLook.UPPER : 1);
    }

    /** "Fact / Plan": the slash is not torn off the first word when the name is wrapped. */
    static String glue(String text) {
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
        return ems * SbpReportLook.FONT_PX * (bold ? SbpReportLook.BOLD : 1);
    }

    static double emsOf(char sign) {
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
