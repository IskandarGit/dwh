package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Format;
import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Paint;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadType;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.dhatim.fastexcel.BorderSide;
import org.dhatim.fastexcel.BorderStyle;
import org.dhatim.fastexcel.PaperSize;
import org.dhatim.fastexcel.StyleSetter;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;

/**
 * The table of a report as an Excel sheet, in the format the screen shows it in: the name of the report and the
 * line of its periods, the head by the cuts of the columns with its cells joined, the total first, every part
 * painted as the format says — the font, the sizes, the fills, the colours, bold and italic, the lines, the widths,
 * the decimals of every value; the head, the total and the labels kept in place. A number is written whole, to the
 * fifteen digits Excel keeps, and the format of the cell rounds it for the eye — so the sheet can be counted on.
 */
final class SbpReportExcel {

    private static final String APPLICATION = "smartupcms";
    private static final String APP_VERSION = "1.0";

    /** The fonts of a format as Excel names them; the font of the program has no name there. */
    private static final Map<String, String> FONTS =
            Map.of("std", "Calibri", "calibri", "Calibri", "arial", "Arial", "times", "Times New Roman");

    private static final String FONT_DEFAULT = "Calibri";

    /** A pixel of the screen in points, and a column: its width in characters by its width in pixels. */
    private static final double PT_IN_PX = 0.75;

    private static final double TITLE_ROW = 1.7;
    private static final double LINE_ROW = 1.8;
    private static final double CHAR_PX = 7;
    private static final double COLUMN_PAD_PX = 5;
    private static final double COLUMN_MIN = 4;
    private static final int NESTED_INDENT = 2;
    private static final double PERCENT = 100;
    private static final float MARGIN_SIDE = 0.4f;
    private static final float MARGIN_TOP = 0.5f;

    /** A colour is red enough for Excel's own red of a number below zero. */
    private static final int RED_FROM = 150;

    private static final int RED_OTHERS_BELOW = 110;
    private static final int HEX = 16;

    private final Worksheet sheet;
    private final SbpReportLook look;
    private final Format format;
    private final String font;
    private final BigDecimal fontPt;
    private final boolean fullGrid;
    private final String grid;
    private final String separator;
    private final String numberAlign;

    private SbpReportExcel(Worksheet sheet, SbpReportLook look) {
        this.sheet = sheet;
        this.look = look;
        this.format = look.format();
        this.font = FONTS.getOrDefault(String.valueOf(format.font()), FONT_DEFAULT);
        this.fontPt = points(look.size());
        this.fullGrid = format.fullGrid();
        this.grid = hex(format.gridColor());
        this.separator = hex(format.sepColor());
        this.numberAlign = SbpReportFormat.ALIGN_CENTER.equals(format.align())
                ? SbpReportFormat.ALIGN_CENTER
                : SbpReportFormat.ALIGN_RIGHT;
    }

    /**
     * @param look the report laid out in the format in force
     * @param title the name of the report
     * @param sheetName the name of the sheet
     */
    static byte[] write(Result result, SbpReportLook look, String title, String sheetName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook workbook = new Workbook(out, APPLICATION, APP_VERSION);
            new SbpReportExcel(workbook.newWorksheet(sheetName), look).sheet(result, title);
            workbook.finish();
        } catch (IOException failure) {
            throw new UncheckedIOException("The table of the report cannot be written", failure);
        }
        return out.toByteArray();
    }

    private void sheet(Result result, String title) {
        int width = look.width();
        int[] widths = look.sizes().columnWidths();
        for (int at = 0; at < width; at++) {
            sheet.width(at, Math.max(COLUMN_MIN, (widths[at] - COLUMN_PAD_PX) / CHAR_PX));
        }
        Integer titleSize = format.titleSize();
        BigDecimal titlePt = points(titleSize == null ? look.size() : titleSize);
        int row = 0;
        line(row++, width, title, SbpReportFormat.PART_TITLE, titlePt, titlePt.doubleValue() * TITLE_ROW);
        if (!Boolean.FALSE.equals(format.showSub()) && !result.periodLine().isEmpty()) {
            line(row++, width, result.periodLine(), SbpReportFormat.PART_SUB, fontPt, fontPt.doubleValue() * LINE_ROW);
        }
        if (!Boolean.FALSE.equals(format.showSub())) {
            for (String pathLine : result.pathLines()) {
                line(row++, width, pathLine, SbpReportFormat.PART_SUB, fontPt, fontPt.doubleValue() * LINE_ROW);
            }
        }
        head(row, widths);
        row += look.headRows();
        // The head stays in place as on the screen, and the total with it when the format keeps it there.
        sheet.freezePane(look.sizes().frozenLabels(), row + (Boolean.FALSE.equals(format.stickyTotal()) ? 0 : 1));
        for (Row line : look.rows()) {
            labels(line, row);
            values(line, row);
            sheet.rowHeight(row, look.sizes().rowHeight(line, widths) * PT_IN_PX);
            row++;
        }
        sheet.hideGridLines();
        page();
    }

    /** A size of the screen in points, to a half of a point. */
    private static BigDecimal points(double px) {
        return BigDecimal.valueOf(Math.round(px * PT_IN_PX * 2)).divide(BigDecimal.valueOf(2));
    }

    /** A colour as the sheet takes it: six signs without "#"; null stays null. */
    private static @Nullable String hexOrNull(@Nullable String color) {
        return color == null || color.isEmpty() ? null : color.substring(1);
    }

    private static String hex(@Nullable String color) {
        String value = hexOrNull(color);
        return value == null ? "000000" : value;
    }

    /** A line above the table, over all its columns. */
    private void line(int row, int width, String text, String part, BigDecimal size, double height) {
        sheet.value(row, 0, text);
        StyleSetter style = painted(sheet.style(row, 0), Paint.NONE.painted(format.part(part)))
                .fontSize(size);
        style.horizontalAlignment(SbpReportFormat.ALIGN_LEFT)
                .verticalAlignment(SbpReportFormat.ALIGN_CENTER)
                .set();
        if (width > 1) {
            sheet.range(row, 0, row, width - 1).merge();
        }
        sheet.rowHeight(row, height);
    }

    private void head(int top, int[] widths) {
        double[] heights = look.sizes().headHeights(widths);
        for (int at = 0; at < heights.length; at++) {
            sheet.rowHeight(top + at, heights[at] * PT_IN_PX);
        }
        String groupAlign = format.headAlign() == null ? SbpReportFormat.ALIGN_CENTER : format.headAlign();
        for (HeadCell cell : look.head()) {
            boolean label = cell.type() == HeadType.LABEL;
            boolean first = !label && cell.at() > 0 && (cell.type() == HeadType.GROUP || cell.value() == 0);
            boolean last = label && cell.at() == look.labelCols() - 1;
            String align = label || cell.upper()
                    ? SbpReportFormat.ALIGN_LEFT
                    : cell.type() == HeadType.GROUP ? groupAlign : numberAlign;
            int bottom = top + cell.row() + cell.rowSpan() - 1;
            int right = cell.col() + cell.colSpan() - 1;
            sheet.value(top + cell.row(), cell.col(), look.sizes().headText(cell.text()));
            StyleSetter style = painted(
                    sheet.range(top + cell.row(), cell.col(), bottom, right).style(), look.headPaint(cell));
            style.horizontalAlignment(align)
                    .verticalAlignment(SbpReportFormat.ALIGN_CENTER)
                    .wrapText(true);
            edged(style, first, last, first && look.newGroup(cell.at())).set();
            if (bottom > top + cell.row() || right > cell.col()) {
                sheet.range(top + cell.row(), cell.col(), bottom, right).merge();
            }
        }
    }

    private void labels(Row line, int row) {
        int labels = look.labelCols();
        Paint paint = look.labelPaint(line);
        boolean wrapped = Boolean.TRUE.equals(format.wrapLabels()) && !line.top();
        for (int at = 0; at < labels; at++) {
            String text = line.top()
                    ? (at == 0 ? line.labels().getFirst() : "")
                    : line.shown().get(at);
            if (!text.isEmpty()) {
                sheet.value(row, at, text);
            }
            StyleSetter style = painted(sheet.style(row, at), paint);
            style.horizontalAlignment(SbpReportFormat.ALIGN_LEFT).verticalAlignment(SbpReportFormat.ALIGN_CENTER);
            if (wrapped) {
                style.wrapText(true);
            }
            if (at == 0 && line.kind().equals(SbpReportLook.ROW_NESTED)) {
                style.indent(NESTED_INDENT);
            }
            edged(style, false, at == labels - 1, false).set();
        }
        if (line.top() && labels > 1) {
            sheet.range(row, 0, row, labels - 1).merge();
        }
    }

    private void values(Row line, int row) {
        int at = look.labelCols();
        String zero = hexOrNull(format.zeroColor());
        boolean red = red(format.negColor());
        for (int col = 0; col < look.cols().size(); col++) {
            List<@Nullable Double> cell = line.cells().get(col);
            for (int vi = 0; vi < look.valueCount(); vi++, at++) {
                Double value = cell.get(vi);
                boolean percent = look.kind(vi).equals(SbpReportBuilder.KIND_PERCENT);
                Paint paint = look.cellPaint(line, col, vi);
                if (value != null) {
                    sheet.value(
                            row,
                            at,
                            SbpReportSizes.exact(percent ? value / PERCENT : value)
                                    .doubleValue());
                    // A zero is paler than a number, unless its part has a colour of its own.
                    if (value == 0 && paint.color() == null && zero != null) {
                        paint = paint.withColor("#" + zero);
                    }
                }
                StyleSetter style = painted(sheet.style(row, at), paint);
                style.horizontalAlignment(numberAlign)
                        .verticalAlignment(SbpReportFormat.ALIGN_CENTER)
                        .format(numberFormat(percent, look.decimals(vi), red));
                boolean first = vi == 0 && col > 0;
                edged(style, first, false, first && look.newGroup(col)).set();
            }
        }
    }

    /** The colour the format gives to a number below zero is a red: Excel writes such a number in its own red. */
    private static boolean red(@Nullable String color) {
        String value = hexOrNull(color);
        if (value == null) {
            return false;
        }
        int r = Integer.parseInt(value.substring(0, 2), HEX);
        int g = Integer.parseInt(value.substring(2, 4), HEX);
        int b = Integer.parseInt(value.substring(4, 6), HEX);
        return r > RED_FROM && g < RED_OTHERS_BELOW && b < RED_OTHERS_BELOW;
    }

    /**
     * The format of a value by its kind: a percent with its sign, a number by thousands; so many decimals, or — a
     * value shown as it is — two at most.
     */
    static String numberFormat(boolean percent, int decimals, boolean red) {
        String tail = decimals == SbpReportLook.AS_IS ? ".##" : decimals == 0 ? "" : "." + "0".repeat(decimals);
        if (percent) {
            return "0" + tail + "%";
        }
        String number = "#,##0" + tail;
        return red ? number + ";[Red]-" + number : number;
    }

    private StyleSetter painted(StyleSetter style, Paint paint) {
        style.fontName(font).fontSize(fontPt);
        if (paint.boldOn()) {
            style.bold();
        }
        if (paint.italicOn()) {
            style.italic();
        }
        String color = paint.colorHex();
        if (color != null) {
            style.fontColor(color);
        }
        String fill = paint.fillHex();
        if (fill != null) {
            style.fillColor(fill);
        }
        return style;
    }

    /**
     * The lines of a cell. With a line under every row: one under the cell; a darker one before a group of columns
     * and after the labels, a heavy one before the columns of another first cut. With lines around every cell: all
     * four, the same darker ones before a group and after the labels.
     */
    private StyleSetter edged(StyleSetter style, boolean first, boolean last, boolean heavy) {
        style.borderStyle(BorderSide.BOTTOM, BorderStyle.THIN).borderColor(BorderSide.BOTTOM, grid);
        if (fullGrid) {
            style.borderStyle(BorderSide.TOP, BorderStyle.THIN).borderColor(BorderSide.TOP, grid);
            style.borderStyle(BorderSide.LEFT, BorderStyle.THIN).borderColor(BorderSide.LEFT, first ? separator : grid);
            style.borderStyle(BorderSide.RIGHT, BorderStyle.THIN)
                    .borderColor(BorderSide.RIGHT, last ? separator : grid);
            return style;
        }
        if (first) {
            style.borderStyle(BorderSide.LEFT, heavy ? BorderStyle.MEDIUM : BorderStyle.THIN)
                    .borderColor(BorderSide.LEFT, separator);
        }
        if (last) {
            style.borderStyle(BorderSide.RIGHT, BorderStyle.THIN).borderColor(BorderSide.RIGHT, separator);
        }
        return style;
    }

    private void page() {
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
