package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;

/**
 * The table of a report as an Excel sheet: the names of the fields of the rows, then for every column of the table
 * its values side by side; a second row of the head names the values when there are several values or columns.
 * Numbers are written rounded to two decimals, as the screen shows them.
 */
final class SbpReportExcel {

    private static final String APPLICATION = "smartupcms";
    private static final String APP_VERSION = "1.0";
    private static final double CENTS = 100;
    private static final int LABEL_WIDTH = 36;

    private SbpReportExcel() {}

    /**
     * @param rowFields the names of the fields of the rows
     * @param sheetName the name of the sheet
     */
    static byte[] write(Result result, List<String> rowFields, String sheetName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook workbook = new Workbook(out, APPLICATION, APP_VERSION);
            Worksheet sheet = workbook.newWorksheet(sheetName);
            int labels = rowFields.size();
            int values = result.values().size();
            for (int at = 0; at < labels; at++) {
                sheet.value(0, at, rowFields.get(at));
                sheet.width(at, LABEL_WIDTH);
            }
            boolean twoRows = values > 1 || result.cols().size() > 1;
            for (int col = 0; col < result.cols().size(); col++) {
                Col column = result.cols().get(col);
                for (int vi = 0; vi < values; vi++) {
                    int at = labels + col * values + vi;
                    if (vi == 0) {
                        sheet.value(0, at, column.label());
                    }
                    if (twoRows) {
                        sheet.value(1, at, result.values().get(vi));
                    }
                }
            }
            int width = labels + result.cols().size() * values;
            int headRows = twoRows ? 2 : 1;
            if (width > 0) {
                sheet.range(0, 0, headRows - 1, width - 1).style().bold().set();
            }
            sheet.freezePane(labels, headRows);
            int row = headRows;
            for (Line line : result.lines()) {
                for (int at = 0; at < line.labels().size(); at++) {
                    sheet.value(row, at, line.labels().get(at));
                }
                int at = labels;
                for (List<@Nullable Double> cell : line.cells()) {
                    for (Double value : cell) {
                        if (value != null) {
                            sheet.value(row, at, Math.round(value * CENTS) / CENTS);
                        }
                        at++;
                    }
                }
                if (!line.kind().equals(SbpReportBuilder.KIND_ROW) && width > 0) {
                    sheet.range(row, 0, row, width - 1).style().bold().set();
                }
                row++;
            }
            workbook.finish();
        } catch (IOException failure) {
            throw new UncheckedIOException("The table of the report cannot be written", failure);
        }
        return out.toByteArray();
    }
}
