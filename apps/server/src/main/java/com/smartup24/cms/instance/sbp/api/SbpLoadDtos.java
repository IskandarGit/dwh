package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.loads.SbpCardViews.Item;
import com.smartup24.cms.instance.sbp.loads.SbpCardViews.KeyView;
import com.smartup24.cms.instance.sbp.loads.SbpCardViews.Origin;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnEdit;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.Edit;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Counts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadParts.LoadView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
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

    /**
     * A load in the list.
     *
     * @param loadedAt when the rows were loaded; null — not yet
     * @param counts how many rows are read, loaded and not loaded, and how the sums stand against the total of the
     *     file; null — the rows are not loaded yet
     * @param keys what the whole file belongs to
     * @param origin the load the file is brought for, while its rows are not loaded
     * @param periodSource where the period comes from: "header", "load" or the letters of a date column
     * @param periodName the name of that date column
     * @param formLoads how many loads the form of this one has
     */
    public record LoadItem(
            long id,
            String status,
            String fileName,
            @Nullable String sheet,
            Instant modifiedAt,
            @Nullable Instant loadedAt,
            @Nullable Counts counts,
            List<KeyView> keys,
            @Nullable Origin origin,
            @Nullable String periodSource,
            @Nullable String periodName,
            int formLoads) {

        public static LoadItem of(Item item) {
            Load load = item.load();
            return new LoadItem(
                    load.id(),
                    load.status(),
                    load.fileName(),
                    load.sheet(),
                    load.modifiedAt(),
                    load.loadedAt(),
                    item.counts(),
                    item.keys(),
                    item.origin(),
                    load.draft() ? null : load.periodSource(),
                    item.periodName(),
                    item.formLoads());
        }
    }

    /** The row of a reference book the whole file belongs to: its code. */
    public record KeyRequest(@Nullable String code) {}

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
    public record HeaderRequest(
            @Nullable String firstCell, @Nullable Integer lastRow) {}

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
     * @param kind a link by code: the key of the column of the book that holds the kind of code the values are
     *     written in; an empty text — the own code of the book
     * @param measure a number or a number of a document: the measure the column counts in, one of the measures the
     *     files have; an empty text — the one its header names
     * @param field a link: the name of the field of reports the column is — a name already given to a field of its
     *     book, or a new one; an empty text — as the book is named
     * @param inReports a text: the column is a field of reports — its values go as the rows of a report
     * @param empty a link: what becomes of a row with an empty cell — "load" (the row is loaded with an empty
     *     value), "skip" (the row is not loaded) or "spare" (the value is taken from the column {@code fb}; empty
     *     there too — the row is loaded with an empty value)
     * @param fbBy a link with a spare column: the field of the book the value of the spare column is looked for
     *     by — "code", "name", "any" or "kind:" and the key of a kind of code of the book
     */
    public record ColumnChange(
            @Nullable String letters,
            @Nullable String name,
            @Nullable String role,
            @Nullable Boolean hidden,
            @Nullable String by,
            @Nullable Boolean req,
            @Nullable String fb,
            @Nullable Integer unit,
            @Nullable String kind,
            @Nullable String measure,
            @Nullable String field,
            @Nullable Boolean inReports,
            @Nullable String empty,
            @Nullable String fbBy) {

        ColumnEdit edit() {
            return new ColumnEdit(
                    letters, name, role, hidden, by, req, fb, unit, kind, measure, field, inReports, empty, fbBy);
        }
    }

    /**
     * The measure a column of a loaded load counts in.
     *
     * @param letters the letters of the column
     * @param measure one of the measures the files have; an empty text or left out — the one the header names
     */
    public record MeasureRequest(
            @Nullable String letters, @Nullable String measure) {}

    /**
     * The links of a loaded load to the reference books as a person left them on the page of links.
     *
     * @param columns the columns of the file that point at a book: the name of the field each is and its links
     *     further on
     */
    public record LinksRequest(@Nullable List<SbpLinksViews.ColumnEdit> columns) {}

    /**
     * What a person changed on the step "what every column holds".
     *
     * @param cut the cut of the sheet to load, from 1; left out — as it was
     * @param columns the changed columns
     */
    public record ColumnsRequest(
            @Nullable Integer cut, @Nullable List<ColumnChange> columns) {

        public Edit edit() {
            return new Edit(
                    cut,
                    columns == null
                            ? List.of()
                            : columns.stream()
                                    .filter(java.util.Objects::nonNull)
                                    .map(ColumnChange::edit)
                                    .toList());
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
     * @param origin the load the file is brought for: to take its place or as its new period
     * @param revision the revision of the load: a change of it names it in If-Match
     */
    public record LoadResponse(
            long id,
            long revision,
            String status,
            String fileName,
            long fileSize,
            List<String> sheets,
            @Nullable String sheet,
            @Nullable SheetResponse sheetView,
            @Nullable Origin origin)
            implements Revisioned {

        public static LoadResponse of(LoadView view, @Nullable Origin origin) {
            Load load = view.load();
            return new LoadResponse(
                    load.id(),
                    load.revision(),
                    load.status(),
                    load.fileName(),
                    load.fileSize(),
                    load.sheets(),
                    load.sheet(),
                    SheetResponse.of(view.sheetView()),
                    origin);
        }
    }
}
