package com.smartup24.cms.instance.sbp.loads;

import static com.smartup24.cms.instance.sbp.loads.SbpSheet.at;

import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.ColumnStat;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the screen "where the header and the data are" shows of a sheet, built from one reading of the sheet. */
public final class SbpLoadViews {

    /** A row above the header: it does not go into the load. */
    public static final String KIND_SKIP = "skip";

    public static final String KIND_HEADER = "header";
    public static final String KIND_DATA = "data";

    private SbpLoadViews() {}

    /**
     * A column of the sheet from the header on.
     *
     * @param name its name by the header; empty — the header has no text for it, but the rows hold values
     * @param examples its first different values
     * @param filled how many rows under the header hold a value in it
     */
    public record Column(int index, String letters, String name, List<String> examples, int filled) {}

    /** A row of the sheet as shown: its number in Excel, what it is, its cells by column from A. */
    public record GridRow(int rowNo, String kind, List<String> cells) {}

    /**
     * @param letters the letters of the shown columns
     * @param moreRows how many rows of the sheet lie below the shown ones
     * @param moreColumns how many columns of the sheet lie to the right of the shown ones
     */
    public record Grid(List<String> letters, List<GridRow> rows, int moreRows, int moreColumns) {}

    /**
     * @param header the place of the header; null — not set
     * @param guess where the program finds the header itself; null — it finds none
     * @param lastRow the number of the last row of the sheet that holds anything
     * @param dataRows how many rows under the header hold anything
     * @param columns the columns of the load; empty while the header is not set
     */
    public record SheetView(
            @Nullable Header header,
            @Nullable Header guess,
            int lastRow,
            int dataRows,
            Grid grid,
            List<Column> columns) {}

    /** The rows where a header may be: the head of the window the reader keeps. */
    static List<List<@Nullable Cell>> head(Scan scan) {
        List<List<@Nullable Cell>> window = scan.window();
        return window.subList(0, Math.min(window.size(), SbpPref.HEADER_WINDOW_ROWS));
    }

    static SheetView sheetView(Scan scan, @Nullable Header header) {
        Header guess = SbpHeaderGuess.guess(head(scan), scan.merges());
        return new SheetView(header, guess, scan.lastRow(), scan.dataRows(), grid(scan, header), columns(scan, header));
    }

    /** The named columns of the header, and the unnamed ones that hold values under it. */
    static List<Column> columns(Scan scan, @Nullable Header header) {
        if (header == null) {
            return List.of();
        }
        List<String> names = SbpHeaderGuess.names(head(scan), scan.merges(), header);
        List<Column> columns = new ArrayList<>();
        for (int index = header.left(); index < scan.width(); index++) {
            String name = index < names.size() ? names.get(index) : "";
            ColumnStat stat = scan.stats().get(index);
            if (name.isEmpty() && stat == null) {
                continue;
            }
            columns.add(new Column(
                    index,
                    SbpSheet.columnLetters(index),
                    name,
                    stat == null ? List.of() : stat.examples(),
                    stat == null ? 0 : stat.filled()));
        }
        return columns;
    }

    /** The top of the sheet down to a few rows under the header; a merged cell shows its text in its whole area. */
    private static Grid grid(Scan scan, @Nullable Header header) {
        int wanted = header == null ? SbpPref.GRID_ROWS_NO_HEADER : header.bottom() + 1 + SbpPref.GRID_DATA_ROWS;
        int shownRows = Math.min(Math.min(scan.lastRow(), wanted), scan.window().size());
        int shownColumns = Math.min(scan.width(), SbpPref.GRID_MAX_COLUMNS);
        String[][] text = new String[shownRows][shownColumns];
        for (int row = 0; row < shownRows; row++) {
            for (int column = 0; column < shownColumns; column++) {
                Cell cell = at(scan.window(), row, column);
                text[row][column] = cell == null ? "" : cut(cell.text());
            }
        }
        for (Merge merge : scan.merges()) {
            Cell cell = at(scan.window(), merge.firstRow(), merge.firstColumn());
            if (cell == null) {
                continue;
            }
            for (int row = merge.firstRow(); row <= Math.min(merge.lastRow(), shownRows - 1); row++) {
                for (int column = merge.firstColumn();
                        column <= Math.min(merge.lastColumn(), shownColumns - 1);
                        column++) {
                    if (text[row][column].isEmpty()) {
                        text[row][column] = cut(cell.text());
                    }
                }
            }
        }
        List<String> letters = new ArrayList<>(shownColumns);
        for (int column = 0; column < shownColumns; column++) {
            letters.add(SbpSheet.columnLetters(column));
        }
        List<GridRow> rows = new ArrayList<>(shownRows);
        for (int row = 0; row < shownRows; row++) {
            rows.add(new GridRow(row + 1, kind(row, header), List.of(text[row])));
        }
        return new Grid(letters, rows, scan.lastRow() - shownRows, scan.width() - shownColumns);
    }

    private static String kind(int row, @Nullable Header header) {
        if (header == null || row > header.bottom()) {
            return KIND_DATA;
        }
        return row < header.top() ? KIND_SKIP : KIND_HEADER;
    }

    private static String cut(String text) {
        return text.length() > SbpPref.GRID_CELL_CHARS ? text.substring(0, SbpPref.GRID_CELL_CHARS) + "…" : text;
    }
}
