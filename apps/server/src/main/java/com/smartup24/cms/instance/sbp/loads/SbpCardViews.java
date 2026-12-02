package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Counts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.MeasureLine;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the list of loads and the card of a load answer with. */
public final class SbpCardViews {

    private SbpCardViews() {}

    /**
     * What the whole file belongs to in one book.
     *
     * @param name the full name of the row; empty — the book has no row with this code any more
     * @param auto where the program found the key; null — a person set it
     */
    public record KeyView(
            long bookId,
            String bookName,
            String code,
            String name,
            @Nullable List<String> auto) {}

    /** The load a file is brought for. */
    public record Origin(
            long id, String kind, String fileName, @Nullable String sheet) {}

    /**
     * A load in the list.
     *
     * @param counts the counts of its rows; null — the rows are not loaded yet
     * @param periodName the name of the date column the period comes from; null — it comes from elsewhere
     * @param formLoads how many loads its form has
     */
    public record Item(
            Load load,
            @Nullable Counts counts,
            List<KeyView> keys,
            @Nullable Origin origin,
            @Nullable String periodName,
            int formLoads) {}

    /** A loaded column on the card: the book and the role of a link in words. */
    public record ColumnLine(
            String letters,
            String name,
            String role,
            @Nullable String bookName,
            @Nullable String roleName) {}

    /** The rows of a book that fit the load, while it has no key in that book. */
    public record Hint(long bookId, String bookName, List<Candidate> candidates) {}

    public record BookRef(long id, String name) {}

    /** A row of a book to choose as a key. */
    public record KeyOption(String code, String name) {}

    /**
     * The rows of a book to choose a key from.
     *
     * @param more the book has more rows than are offered here
     */
    public record KeyOptions(List<KeyOption> rows, boolean more) {}

    /**
     * The card of a loaded load.
     *
     * @param revision the revision of the load: a change of a key names it
     * @param hints the books a row of which fits the load: one row — the program will set it itself once a report
     *     asks for the book; two and more — a person chooses
     * @param books the books a key may be set in
     * @param measures the measures of the load, in the order of its columns
     * @param measureOptions the measures a column may count in: the ones the other loaded files have and the
     *     ones the header of this load names
     */
    public record CardView(
            long loadId,
            long revision,
            String fileName,
            @Nullable String sheet,
            @Nullable Instant loadedAt,
            @Nullable String headerFirstCell,
            @Nullable Integer headerLastRow,
            List<ColumnLine> columns,
            List<KeyView> keys,
            List<Hint> hints,
            List<BookRef> books,
            @Nullable Origin origin,
            int formLoads,
            List<MeasureLine> measures,
            List<Known> measureOptions)
            implements Revisioned {}
}
