package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadType;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import org.dhatim.fastexcel.BorderSide;
import org.dhatim.fastexcel.BorderStyle;
import org.dhatim.fastexcel.PaperSize;
import org.dhatim.fastexcel.StyleSetter;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;

/**
 * The table of a report as an Excel sheet, in the standard look the screen shows it in: the name of the report and
 * the line of its periods, the head by the cuts of the columns with its cells joined, the total first and filled,
 * the subtotals bold, every value in the format of its kind, the widths by what stands in a column, the head, the
 * total and the labels kept in place. A number is written whole, to the fifteen digits Excel keeps, and the format
 * of the cell rounds it for the eye — so the sheet can be counted on.
 */
final class SbpReportExcel {

    private static final String APPLICATION = "smartupcms";
    private static final String APP_VERSION = "1.0";
    private static final String FONT = "Calibri";
    private static final BigDecimal FONT_PT = new BigDecimal("10");
    private static final BigDecimal TITLE_PT = new BigDecimal("14.5");
    private static final double TITLE_ROW_PT = 24.65;
    private static final double LINE_ROW_PT = 18;
    private static final double ROW_PT = 22.5;

    /** A pixel of the screen in points, and a column: its width in characters by its width in pixels. */
    private static final double PT_IN_PX = 0.75;

    private static final double CHAR_PX = 7;
    private static final double COLUMN_PAD_PX = 5;
    private static final double COLUMN_MIN = 4;
    private static final int NESTED_INDENT = 2;
    private static final double PERCENT = 100;
    private static final float MARGIN_SIDE = 0.4f;
    private static final float MARGIN_TOP = 0.5f;

    private static final String LEFT = "left";
    private static final String CENTER = "center";
    private static final String RIGHT = "right";

    private static final String GRID = "E3E7ED";
    private static final String SEPARATOR = "C5CCD6";
    private static final String ZERO = "A3ABB8";
    private static final Paint NONE = new Paint(false, false, null, null);
    private static final Paint TITLE = new Paint(true, false, "111827", null);
    private static final Paint PERIOD = new Paint(false, false, "667085", null);
    private static final Paint HEAD = new Paint(true, false, "1F2A37", "EEF2F7");
    private static final Paint GRAND = new Paint(true, false, null, "DCE6F5");
    private static final Paint GROUP = new Paint(true, false, null, "F3F6FA");
    private static final Paint TOTAL_COLUMN = new Paint(true, false, null, "F8FAFC");
    private static final Paint MISS = new Paint(false, true, "8A5A00", null);

    private SbpReportExcel() {}

    /**
     * What a part of the report looks like: what is not set here is taken from the part under it.
     *
     * @param color the colour of the text; null — not set
     * @param fill the colour of the cell; null — not set
     */
    private record Paint(boolean bold, boolean italic, @Nullable String color, @Nullable String fill) {

        Paint over(Paint under) {
            return new Paint(
                    bold || under.bold,
                    italic || under.italic,
                    color != null ? color : under.color,
                    fill != null ? fill : under.fill);
        }

        Paint color(String other) {
            return new Paint(bold, italic, other, fill);
        }
    }

    /**
     * @param look the report laid out the standard way
     * @param title the name of the report
     * @param sheetName the name of the sheet
     */
    static byte[] write(Result result, SbpReportLook look, String title, String sheetName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook workbook = new Workbook(out, APPLICATION, APP_VERSION);
            Worksheet sheet = workbook.newWorksheet(sheetName);
            int width = look.width();
            int[] widths = look.columnWidths();
            for (int at = 0; at < width; at++) {
                sheet.width(at, Math.max(COLUMN_MIN, (widths[at] - COLUMN_PAD_PX) / CHAR_PX));
            }
            int row = 0;
            line(sheet, row++, width, title, TITLE, TITLE_PT, TITLE_ROW_PT);
            if (!result.periodLine().isEmpty()) {
                line(sheet, row++, width, result.periodLine(), PERIOD, FONT_PT, LINE_ROW_PT);
            }
            head(sheet, look, row, widths);
            row += look.headRows();
            // The head and the total stay in place, as on the screen.
            sheet.freezePane(look.frozenLabels(), row + 1);
            for (Row line : look.rows()) {
                labels(sheet, look, line, row);
                values(sheet, look, line, row);
                sheet.rowHeight(row, ROW_PT);
                row++;
            }
            sheet.hideGridLines();
            page(sheet);
            workbook.finish();
        } catch (IOException failure) {
            throw new UncheckedIOException("The table of the report cannot be written", failure);
        }
        return out.toByteArray();
    }

    /** A line above the table, over all its columns. */
    private static void line(
            Worksheet sheet, int row, int width, String text, Paint paint, BigDecimal size, double height) {
        sheet.value(row, 0, text);
        StyleSetter style = painted(sheet.style(row, 0), paint).fontSize(size);
        style.horizontalAlignment(LEFT).verticalAlignment(CENTER).set();
        if (width > 1) {
            sheet.range(row, 0, row, width - 1).merge();
        }
        sheet.rowHeight(row, height);
    }

    private static void head(Worksheet sheet, SbpReportLook look, int top, int[] widths) {
        double[] heights = look.headHeights(widths);
        for (int at = 0; at < heights.length; at++) {
            sheet.rowHeight(top + at, heights[at] * PT_IN_PX);
        }
        for (HeadCell cell : look.head()) {
            boolean label = cell.type() == HeadType.LABEL;
            boolean first = !label && cell.at() > 0 && (cell.type() == HeadType.GROUP || cell.value() == 0);
            boolean last = label && cell.at() == look.labelCols() - 1;
            String align = label || cell.upper() ? LEFT : cell.type() == HeadType.GROUP ? CENTER : RIGHT;
            int bottom = top + cell.row() + cell.rowSpan() - 1;
            int right = cell.col() + cell.colSpan() - 1;
            sheet.value(top + cell.row(), cell.col(), cell.text());
            StyleSetter style = painted(sheet.range(top + cell.row(), cell.col(), bottom, right).style(), HEAD);
            style.horizontalAlignment(align).verticalAlignment(CENTER).wrapText(true);
            edged(style, first, last, first && look.newGroup(cell.at())).set();
            if (bottom > top + cell.row() || right > cell.col()) {
                sheet.range(top + cell.row(), cell.col(), bottom, right).merge();
            }
        }
    }

    private static void labels(Worksheet sheet, SbpReportLook look, Row line, int row) {
        int labels = look.labelCols();
        Paint paint = line.miss() ? MISS.over(rowPaint(line)) : rowPaint(line);
        for (int at = 0; at < labels; at++) {
            String text = line.top() ? (at == 0 ? line.labels().getFirst() : "") : line.shown().get(at);
            if (!text.isEmpty()) {
                sheet.value(row, at, text);
            }
            StyleSetter style = painted(sheet.style(row, at), paint);
            style.horizontalAlignment(LEFT).verticalAlignment(CENTER);
            if (at == 0 && line.kind().equals(SbpReportLook.ROW_NESTED)) {
                style.indent(NESTED_INDENT);
            }
            edged(style, false, at == labels - 1, false).set();
        }
        if (line.top() && labels > 1) {
            sheet.range(row, 0, row, labels - 1).merge();
        }
    }

    private static void values(Worksheet sheet, SbpReportLook look, Row line, int row) {
        int at = look.labelCols();
        List<Col> cols = look.cols();
        for (int col = 0; col < cols.size(); col++) {
            Paint paint = cellPaint(look, line, cols.get(col));
            List<@Nullable Double> cell = line.cells().get(col);
            for (int vi = 0; vi < look.valueCount(); vi++, at++) {
                Double value = cell.get(vi);
                boolean percent = look.kind(vi).equals(SbpReportBuilder.KIND_PERCENT);
                Paint own = paint;
                if (value != null) {
                    sheet.value(row, at, SbpReportLook.exact(percent ? value / PERCENT : value).doubleValue());
                    if (value == 0 && paint.color() == null) {
                        own = paint.color(ZERO);
                    }
                }
                StyleSetter style = painted(sheet.style(row, at), own);
                style.horizontalAlignment(RIGHT).verticalAlignment(CENTER).format(format(percent, look.decimals(vi)));
                boolean first = vi == 0 && col > 0;
                edged(style, first, false, first && look.newGroup(col)).set();
            }
        }
    }

    private static Paint rowPaint(Row line) {
        return switch (line.kind()) {
            case SbpReportLook.ROW_GRAND -> GRAND;
            case SbpReportLook.ROW_GROUP -> GROUP;
            default -> NONE;
        };
    }

    /**
     * What a number of the table looks like. The order of the rules is one for every report: the column of a total
     * or of a subtotal, over it the row of a subtotal or of the total, over it the row of what is not in the book.
     */
    private static Paint cellPaint(SbpReportLook look, Row line, Col col) {
        boolean totalColumn = col.sub() || (col.key().equals(SbpReportBuilder.TOTAL) && look.colCuts() > 0);
        Paint paint = rowPaint(line).over(totalColumn ? TOTAL_COLUMN : NONE);
        return line.miss() ? MISS.over(paint) : paint;
    }

    /** The format of a value by its kind: a percent with its sign, a number by thousands, a minus in red. */
    private static String format(boolean percent, int decimals) {
        String zeros = decimals == 0 ? "" : "." + "0".repeat(decimals);
        if (percent) {
            return "0" + zeros + "%";
        }
        String number = "#,##0" + zeros;
        return number + ";[Red]-" + number;
    }

    private static StyleSetter painted(StyleSetter style, Paint paint) {
        style.fontName(FONT).fontSize(FONT_PT);
        if (paint.bold()) {
            style.bold();
        }
        if (paint.italic()) {
            style.italic();
        }
        if (paint.color() != null) {
            style.fontColor(paint.color());
        }
        if (paint.fill() != null) {
            style.fillColor(paint.fill());
        }
        return style;
    }

    /**
     * The lines of a cell: one under every cell; a darker one before a group of columns and after the labels, a heavy
     * one before the columns of another first cut.
     */
    private static StyleSetter edged(StyleSetter style, boolean first, boolean last, boolean heavy) {
        style.borderStyle(BorderSide.BOTTOM, BorderStyle.THIN).borderColor(BorderSide.BOTTOM, GRID);
        if (first) {
            style.borderStyle(BorderSide.LEFT, heavy ? BorderStyle.MEDIUM : BorderStyle.THIN)
                    .borderColor(BorderSide.LEFT, SEPARATOR);
        }
        if (last) {
            style.borderStyle(BorderSide.RIGHT, BorderStyle.THIN).borderColor(BorderSide.RIGHT, SEPARATOR);
        }
        return style;
    }

    private static void page(Worksheet sheet) {
        sheet.setFitToPage(true);
        sheet.fitToWidth((short) 1);
        sheet.fitToHeight((short) 0);
        sheet.pageOrientation("landscape");
        sheet.paperSize(PaperSize.A4_PAPER);
        sheet.leftMargin(MARGIN_SIDE);
        sheet.rightMargin(MARGIN_SIDE);
        sheet.topMargin(MARGIN_TOP);
        sheet.bottomMargin(MARGIN_TOP);
    }
}
