package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.ColumnEdit;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.Edit;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadService.LoadView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadViews.Column;
import com.smartup24.cms.instance.sbp.loads.SbpLoadViews.Grid;
import com.smartup24.cms.instance.sbp.loads.SbpLoadViews.SheetView;
import com.smartup24.cms.instance.sbp.loads.SbpSheet;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Requests and responses of the data load API. */
public final class SbpLoadDtos {

    private SbpLoadDtos() {}

    /** A load in the list. */
    public record LoadItem(long id, String status, String fileName, @Nullable String sheet, Instant modifiedAt) {

        public static LoadItem of(Load load) {
            return new LoadItem(load.id(), load.status(), load.fileName(), load.sheet(), load.modifiedAt());
        }
    }

    /** Where the period of the rows comes from: "header", "load" or the letters of a date column. */
    public record PeriodRequest(@Nullable String source) {}

    /** The sheet a person chose. */
    public record SheetRequest(@Nullable String sheet) {}

    /**
     * The place of the header as a person says it.
     *
     * @param firstCell the first cell of the header as Excel names it, "B3"
     * @param lastRow the last row of the header as Excel numbers it
     */
    public record HeaderRequest(@Nullable String firstCell, @Nullable Integer lastRow) {}

    /**
     * What a person changed in a column of a load; a field left out stays as it is.
     *
     * @param letters the letters of the column, "B"
     * @param name its name in reports; empty — the name by the header of the file
     * @param role "num", "date", "id", "text", "calc", "ref:&lt;book&gt;" or "ref:&lt;book&gt;:&lt;role&gt;"
     * @param hidden the column is not loaded
     * @param by a link: values are looked for by "code" or by "name"
     * @param req a link: a row with an empty cell is not loaded
     * @param fb a link: the letters of the column an empty cell is taken from; empty — none
     * @param unit a number: 1, 1000 or 1000000 — what one of the file stands for
     */
    public record ColumnChange(
            @Nullable String letters,
            @Nullable String name,
            @Nullable String role,
            @Nullable Boolean hidden,
            @Nullable String by,
            @Nullable Boolean req,
            @Nullable String fb,
            @Nullable Integer unit) {

        ColumnEdit edit() {
            return new ColumnEdit(letters, name, role, hidden, by, req, fb, unit);
        }
    }

    /**
     * What a person changed on the step "what every column holds".
     *
     * @param cut the cut of the sheet to load, from 1; left out — as it was
     * @param columns the changed columns
     */
    public record ColumnsRequest(@Nullable Integer cut, @Nullable List<ColumnChange> columns) {

        public Edit edit() {
            return new Edit(cut, columns == null ? List.of() : columns.stream().map(ColumnChange::edit).toList());
        }
    }

    /**
     * The place of a header in the terms of Excel.
     *
     * @param firstCell the first cell, "B3"
     * @param firstRow the number of the first row
     * @param lastRow the number of the last row
     * @param firstColumn the index of the first column, from 0
     */
    public record HeaderResponse(String firstCell, int firstRow, int lastRow, int firstColumn) {

        static @Nullable HeaderResponse of(@Nullable Header header) {
            if (header == null) {
                return null;
            }
            return new HeaderResponse(
                    SbpSheet.columnLetters(header.left()) + (header.top() + 1),
                    header.top() + 1,
                    header.bottom() + 1,
                    header.left());
        }
    }

    /**
     * The chosen sheet as the screen "where the header and the data are" shows it.
     *
     * @param header the place of the header; null — not set: the program found none and a person set none
     * @param guess where the program finds the header itself; null — it finds none
     * @param lastRow the number of the last row of the sheet that holds anything
     * @param dataRows how many rows under the header hold anything
     * @param grid the top of the sheet down to a few rows under the header
     * @param columns the columns of the load by the header; empty while the header is not set
     */
    public record SheetResponse(
            @Nullable HeaderResponse header,
            @Nullable HeaderResponse guess,
            int lastRow,
            int dataRows,
            Grid grid,
            List<Column> columns) {

        static @Nullable SheetResponse of(@Nullable SheetView view) {
            if (view == null) {
                return null;
            }
            return new SheetResponse(
                    HeaderResponse.of(view.header()),
                    HeaderResponse.of(view.guess()),
                    view.lastRow(),
                    view.dataRows(),
                    view.grid(),
                    view.columns());
        }
    }

    /**
     * A load with its file and, when a sheet is chosen, the sheet.
     *
     * @param sheets the names of the sheets of the file, in its order
     * @param sheet the chosen sheet; null — none chosen yet
     */
    public record LoadResponse(
            long id,
            String status,
            String fileName,
            long fileSize,
            List<String> sheets,
            @Nullable String sheet,
            @Nullable SheetResponse sheetView) {

        public static LoadResponse of(LoadView view) {
            Load load = view.load();
            return new LoadResponse(
                    load.id(),
                    load.status(),
                    load.fileName(),
                    load.fileSize(),
                    load.sheets(),
                    load.sheet(),
                    SheetResponse.of(view.sheetView()));
        }
    }
}
