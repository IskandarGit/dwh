package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.MeasureLine;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What the step of the columns of a load answers with and takes. */
public final class SbpColumnsViews {

    private SbpColumnsViews() {}

    /** A role of a book or of its family a link column may take. */
    public record RoleOption(long id, String name) {}

    /** A kind of code of a book the values of a link column may be written in: the key and the name of its column. */
    public record KindOption(String key, String name) {}

    /**
     * A book a column may point at.
     *
     * @param mainRole the name of the field of reports the book is when a person gives it no other
     * @param rolesOn always true: a column that points at a book is a field under a name
     * @param roles the names already given to fields of the book and of the books of its family
     * @param family the book and the books that are the same thing in another coding
     * @param kinds the other kinds of code of the book; none — the book has its own code only
     */
    public record BookOption(
            long id,
            String name,
            String mainRole,
            boolean rolesOn,
            List<RoleOption> roles,
            List<Long> family,
            List<KindOption> kinds) {}

    /**
     * Two columns that reports could not tell apart. There are none now: columns that point at one book under one
     * name are one field, and a row takes the first of them that is not empty.
     */
    public record Conflict(List<Long> books, List<String> letters) {}

    /**
     * @param changed a person changed the guess of the program
     * @param dataRows how many rows under the header hold anything in the loaded columns
     * @param totals the rows of totals: not loaded
     * @param cuts the cuts of the sheet; empty — the sheet is one piece
     * @param cut the cut that is loaded, from 1; 0 — the sheet has no cuts
     * @param revision the revision of the load: a change of the columns names it
     * @param empty for a link column, by its letters: how many of the rows that are loaded have an empty cell in it
     * @param measures the measures of the sheet: what its columns of numbers and of numbers of documents count in
     * @param measureOptions the measures a column may count in: the ones the loaded files have, the newest file
     *     first, and the ones the header of this sheet names
     */
    public record ColumnsView(
            long loadId,
            long revision,
            boolean changed,
            List<Column> columns,
            int dataRows,
            List<Total> totals,
            List<Cut> cuts,
            int cut,
            Map<String, Integer> empty,
            List<Conflict> conflicts,
            List<BookOption> books,
            List<MeasureLine> measures,
            List<Known> measureOptions)
            implements Revisioned {}

    /**
     * The measures of a sheet and the ones its columns may count in.
     *
     * @param lines the measures of the sheet, in the order of its columns
     * @param options the measures the other loaded files have, the newest file first, and after them the ones the
     *     header of the sheet names
     */
    public record MeasuresView(List<MeasureLine> lines, List<Known> options) {}

    /**
     * What a person changed in a column; a null field is left as it is.
     *
     * @param measure the measure the column counts in: one of the measures the files have; an empty text — the
     *     one its header names. The columns of the sheet that count in the same measure go with it
     * @param field a link: the name of the field of reports the column is; an empty text — as its book is named
     * @param inReports a text: whether the column is a field of reports
     * @param empty a link: what becomes of a row with an empty cell — "load" (loaded with an empty value), "skip"
     *     (not loaded) or "spare" (the value is taken from the column {@code fb})
     * @param fbBy a link with a spare column: the field of the book the spare value is looked for by — "code",
     *     "name", "any" or "kind:&lt;key&gt;"
     */
    public record ColumnEdit(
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

        /** A change that says nothing of an empty cell of a link. */
        public ColumnEdit(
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
                @Nullable Boolean inReports) {
            this(letters, name, role, hidden, by, req, fb, unit, kind, measure, field, inReports, null, null);
        }

        /** The same change with the name of the field told as the role of the link. */
        ColumnEdit named(String role) {
            return new ColumnEdit(
                    letters, name, role, hidden, by, req, fb, unit, kind, measure, null, inReports, empty, fbBy);
        }
    }

    public record Edit(@Nullable Integer cut, @Nullable List<ColumnEdit> columns) {}
}
