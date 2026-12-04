package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the merge of two reference books is asked with and answers with. */
public final class SbpMergeViews {

    private SbpMergeViews() {}

    /** What a merge brings when one of the two books stays: how many rows pair, are carried, cannot be carried. */
    public record Direction(long keepId, int paired, int carried, int blocked, int nameDiffs) {}

    /**
     * Two books that seem to list the same things.
     *
     * @param how how their rows are brought together: by a link column or, without one, by name
     * @param byNameOnly the books are alike only by their names: a hint, the rows may not pair at all
     * @param keepA what a merge brings when the first book stays
     * @param keepB what a merge brings when the second book stays
     * @param recommendedKeepId the book that loses nothing when it stays: every row of the other one finds a place
     */
    public record Pair(
            Ref a,
            long aRows,
            Ref b,
            long bRows,
            String how,
            boolean byNameOnly,
            Direction keepA,
            Direction keepB,
            long recommendedKeepId) {}

    /** What points at the book that is taken away and is turned to the book that stays. */
    public record Usage(int loads, int memos, int keys, int reports, List<String> bookColumns) {}

    public record Preview(SbpRefMergePlan plan, Usage usage) {}

    /**
     * @param keepVersion the revision of the kept book the screen read; null — not checked
     * @param absorbVersion the revision of the absorbed book the screen read; null — not checked
     * @param kindName the name of the new kind of code: what the codes of the absorbed book are called
     * @param name the name of the book after the merge; null or blank — the kept book keeps its name
     */
    public record Request(
            long keepId,
            long absorbId,
            @Nullable Integer keepVersion,
            @Nullable Integer absorbVersion,
            @Nullable String kindName,
            @Nullable String name) {}

    public record Result(
            RefView book,
            int paired,
            int carried,
            int columnsAdded,
            int columnsHidden,
            int rolesMoved,
            int rolesMerged,
            Usage usage) {}
}
