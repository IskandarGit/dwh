package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Missing;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Period;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.Conflict;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What the check of a load answers with. */
public final class SbpCheckViews {

    private SbpCheckViews() {}

    /** A cell of a row that is not loaded, by which the row is told apart; null — an empty cell. */
    public record KeyValue(String letters, @Nullable String value) {}

    /**
     * A row that is not loaded.
     *
     * @param why the code of the reason
     * @param col the letters of the column the reason is in
     * @param text the reason in words
     * @param keys the cells of the link columns, of their spare columns and of the column of the reason
     */
    public record RejectedRow(int rowNo, String why, String col, String text, List<KeyValue> keys) {}

    /**
     * A link column some of whose values are not in its book.
     *
     * @param by how its values are looked for: "code" or "name"
     * @param kindName a link by another kind of code: the name of the kind; null — by the own code of the book
     * @param missingCount how many different values are not in the book
     * @param missingRows in how many rows they stand
     * @param noneFound not one value is in the book, in many rows: the column is most likely not a link
     * @param missing the first of those values, the most frequent first
     */
    public record LinkView(
            String col,
            String name,
            String by,
            @Nullable String kindName,
            @Nullable Long bookId,
            @Nullable String bookName,
            int found,
            int byName,
            int empty,
            int missingCount,
            int missingRows,
            boolean noneFound,
            List<Missing> missing) {}

    /**
     * Rows that are not loaded for one reason in one column.
     *
     * @param fb the letters of the spare column of a link that is in force; empty — none
     * @param rowNos the numbers of the first of those rows
     */
    public record Problem(String why, String col, String name, String fb, int rows, List<Integer> rowNos) {}

    /**
     * A field of reports some of the loaded rows have no value for: reports show them in the row "(empty)".
     *
     * @param name the name of the field in reports
     * @param rows in how many loaded rows it has no value
     */
    public record EmptyFieldView(String name, int rows) {}

    /**
     * A number column over the rows of data, under its name in reports.
     *
     * @param sum the sum over all the rows of data, loaded and not, as the file writes the numbers
     * @param loaded the sum over the rows that are, or will be, loaded
     */
    public record SumView(String col, String name, double sum, double loaded) {}

    /** A column the file works out itself: not loaded. */
    public record CalcColumn(
            String letters, String name, @Nullable Formula formula) {}

    /**
     * @param status "draft" — the rows are not loaded yet; "loaded" — they are
     * @param blocked why there is nothing to load: "all_hidden" — every column is "not loaded", "all_calc" — the
     *     rest are worked out by the file itself; null — there is
     * @param read how many rows under the header hold anything
     * @param loaded how many of them are, or will be, loaded
     * @param rejectedCount how many are not, for a reason of their own
     * @param rejected those rows: the first ones, or all when asked
     * @param totals the rows of totals: not loaded
     * @param revision the revision of the load: a change of it names it
     * @param calc the columns the file works out itself: not loaded
     * @param cut the cut that is loaded, from 1; 0 — the sheet has no cuts
     * @param otherCutRows how many rows lie in the other cuts
     * @param conflicts columns that point at one book with no role: the rows cannot be loaded until told apart
     * @param columnNames the names of the columns that are loaded, by their letters
     * @param emptyFields the fields of reports some loaded rows have no value for, in the order of their columns
     * @param spareRows in how many loaded rows a value came from a spare column
     * @param sums the number columns: the sum of all the rows of data and of the loaded ones
     */
    public record CheckView(
            long loadId,
            long revision,
            String status,
            String fileName,
            @Nullable String sheet,
            @Nullable String blocked,
            int read,
            int loaded,
            int rejectedCount,
            List<RejectedRow> rejected,
            List<LinkView> links,
            List<Problem> problems,
            List<Total> totals,
            List<CalcColumn> calc,
            List<Cut> cuts,
            int cut,
            int otherCutRows,
            @Nullable TotalCheck totalCheck,
            Period period,
            List<Conflict> conflicts,
            Map<String, String> columnNames,
            List<EmptyFieldView> emptyFields,
            int spareRows,
            List<SumView> sums)
            implements Revisioned {}

    /** A file to hand to the browser. */
    public record Download(String fileName, byte[] content) {}
}
