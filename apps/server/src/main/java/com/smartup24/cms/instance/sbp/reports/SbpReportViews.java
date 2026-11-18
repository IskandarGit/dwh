package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.ExplainPart;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Line;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the screen of reports gets from the server: the fields, the shelves, the table and where its data is from. */
public final class SbpReportViews {

    private SbpReportViews() {}

    /** A choice of a list: its value and how it reads. */
    public record Option(String value, String text) {}

    /**
     * A field a report may take.
     *
     * @param t "level" — a cut, "period", "measure"
     * @param dim the key of the cut
     * @param name the name of the book, of the measure, or of the period
     * @param roleText the role the cut is taken in by default, when its book offers other roles below
     * @param sub one more role of the book above: a line of its own under the field
     * @param id a measure that is a number of a document: its different values are counted
     * @param on the shelves the field lies on: "rows", "cols", "values", "filters"
     */
    public record FieldView(
            String t,
            @Nullable String dim,
            String name,
            @Nullable String roleText,
            boolean sub,
            boolean id,
            List<String> on) {}

    /**
     * A field on a shelf, with what its setting needs.
     *
     * @param label how the chip is signed
     * @param hint what is set for it, in a few words; empty — nothing to say
     * @param roles a cut: the roles its book may be taken in, when there are several
     * @param noPath a cut: the files that have no column in the role of the cut
     * @param labels a cut on rows or columns: what its rows may be signed with
     * @param codes a filter by a cut: the rows of the book the loads hold
     * @param codesCut the list of {@code codes} is cut short
     * @param files a measure: the files and the columns it comes from
     */
    public record ItemView(
            String label,
            String hint,
            List<Option> roles,
            List<String> noPath,
            List<Option> labels,
            List<Option> codes,
            boolean codesCut,
            boolean id,
            List<String> files) {}

    public record Shelves(List<ItemView> rows, List<ItemView> cols, List<ItemView> values, List<ItemView> filters) {}

    /**
     * The table of a report.
     *
     * @param error why there is no table: "no_loads", "no_values", "no_axes"; null — there is one
     * @param rowHead the names of the fields of the rows, through a dot
     * @param rowHeads the names of the fields of the rows, one for a field
     * @param values the names of the values, in full
     * @param shortValues the names of the values as the head of the table shows them
     * @param valueKeys what a format names the values with: by what a value is, in no language
     * @param kinds the kind of every value: "num" — a number, "cnt" — a count, "pct" — a ratio in percent, "ratio" —
     *     a ratio without percent
     * @param firstPeriod the earliest period of the entries in the report: "2026-01", else "2026-Q1", else "2026";
     *     null — no entry has a period
     * @param lastPeriod the latest one, written the same way
     * @param periodLine the line under the name of the report: its periods in words, and that it is a running total
     * @param pathLines the lines under it: for every cut a file of the report has more than one way to, the cut and
     *     the way taken
     * @param usedFileRows how many rows of the files are in the report
     * @param loadedFileRows how many rows of the files are loaded
     */
    public record TableView(
            @Nullable String error,
            String rowHead,
            List<String> rowHeads,
            List<Line> lines,
            List<Col> cols,
            List<String> values,
            List<String> shortValues,
            List<String> valueKeys,
            List<String> kinds,
            @Nullable String firstPeriod,
            @Nullable String lastPeriod,
            String periodLine,
            List<String> pathLines,
            List<String> warnings,
            int usedFileRows,
            int loadedFileRows) {}

    /** A way from a load to a cut, to choose from. */
    public record PathOption(String key, String text) {}

    /** A row of a book that fits a load, for the hint "several rows fit". */
    public record Fit(String code, String name) {}

    /**
     * How a load reaches a cut of the report.
     *
     * @param role the cut is a role added to its book: what the whole file belongs to cannot be set for it
     * @param state "column" — by a column or a link; "const" — the whole file belongs to one row; "none" — no way
     * @param paths the ways to choose from, when there are several
     * @param chosen the key of the way in force
     * @param text the way in force in words, when it is the only one
     * @param bookId the book of the cut
     * @param constCode the code of the row the whole file belongs to
     * @param constLabel that row: its code and its name
     * @param auto where the program found that row; null — a person set it
     * @param declined a person took the key away: the program sets none again
     * @param fits the rows of the book that fit the load, when there are several and none is set
     * @param fallback the spare column an empty cell of the key column is taken from, in words; null — none
     */
    public record DimLine(
            String dim,
            String name,
            boolean role,
            String state,
            List<PathOption> paths,
            @Nullable String chosen,
            @Nullable String text,
            long bookId,
            @Nullable String constCode,
            @Nullable String constLabel,
            @Nullable List<String> auto,
            boolean declined,
            List<Fit> fits,
            @Nullable String fallback) {}

    /**
     * Where the period of the rows of a load comes from.
     *
     * @param inFile the periods the load holds, in words; empty — none
     */
    public record PeriodLine(List<Option> options, String selected, String inFile) {}

    /**
     * A load under the table: how it took part in the report.
     *
     * @param revision the revision of the load: a change of its period or of its key from the report names it
     * @param inReport the load is counted in the report shown
     * @param grey the load does not take part: another cut of its sheet does
     * @param reasons why it does not
     * @param used how many entries of the load are in the report
     * @param skipped how many the filters took away
     * @param dataRows how many numbers the load holds
     * @param shadow which periods of the load a newer file of the same form took the place of; null — none
     * @param measures the values of the report the load holds, with their columns
     * @param totalState "none" — the file has no total; "empty" — no numbers in it; "ok"; "bad"
     * @param rejected how many rows of the load are not loaded
     */
    public record SourceView(
            long loadId,
            long revision,
            String file,
            String sheet,
            int cut,
            boolean inReport,
            boolean grey,
            List<String> reasons,
            int used,
            int skipped,
            int dataRows,
            List<DimLine> dims,
            @Nullable PeriodLine period,
            @Nullable String shadow,
            List<String> measures,
            String totalState,
            int totalCols,
            int totalBad,
            int rejected) {}

    /** The loads under the table; {@code newest} — when the newest of them was loaded. */
    public record SourcesView(int files, @Nullable Instant newest, List<SourceView> list) {}

    /**
     * Everything the screen shows for a report as it is laid out now.
     *
     * @param token names this counted report for a while: its table is downloaded by it without the layout sent again
     * @param spec the report as the server read it: nothing missing, nothing out of place
     */
    public record ScreenView(
            String token,
            SbpReportSpec.Spec spec,
            boolean hasLoads,
            List<FieldView> fields,
            Shelves shelves,
            TableView table,
            SourcesView sources) {}

    /** What a cell of the table is made of. */
    public record ExplainView(String value, List<ExplainPart> parts) {}
}
