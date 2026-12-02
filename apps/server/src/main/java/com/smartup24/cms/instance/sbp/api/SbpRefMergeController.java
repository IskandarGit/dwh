package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.annotation.RequiresPermission;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.api.SbpRefDtos.RefResponse;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.NameDiff;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.RowLine;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Direction;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Pair;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Preview;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Request;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Result;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeService.Usage;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The merge of two reference books that list the same things under different codes: the pairs the program offers,
 * what a merge would do, and the merge itself. The two books are named in the body of a request.
 */
@RestController
@RequestMapping("/api/v1/sbp/ref-merge")
public class SbpRefMergeController {

    /** How many rows a list of the preview shows; the count beside it tells them all. */
    private static final int LIST_LIMIT = 200;

    private final SbpRefMergeService service;

    public SbpRefMergeController(SbpRefMergeService service) {
        this.service = service;
    }

    /** A book of a pair: {@code lockVersion} is the revision a merge is made from. */
    public record BookResponse(long id, String name, long rows, int lockVersion) {

        static BookResponse of(Ref ref, long rows) {
            return new BookResponse(ref.id(), ref.name(), rows, ref.lockVersion());
        }
    }

    /** What a merge brings when the book {@code keepId} stays. */
    public record DirectionResponse(long keepId, int paired, int carried, int blocked, int nameDiffs) {

        static DirectionResponse of(Direction d) {
            return new DirectionResponse(d.keepId(), d.paired(), d.carried(), d.blocked(), d.nameDiffs());
        }
    }

    /**
     * Two books that seem to list the same things.
     *
     * @param how "link" — their rows are brought together by a link column; "name" — by name
     * @param byNameOnly only the names of the books are alike: a hint
     * @param recommendedKeepId the book that loses the least when it stays
     */
    public record PairResponse(
            BookResponse a,
            BookResponse b,
            String how,
            boolean byNameOnly,
            DirectionResponse keepA,
            DirectionResponse keepB,
            long recommendedKeepId) {

        static PairResponse of(Pair p) {
            return new PairResponse(
                    BookResponse.of(p.a(), p.aRows()),
                    BookResponse.of(p.b(), p.bRows()),
                    p.how(),
                    p.byNameOnly(),
                    DirectionResponse.of(p.keepA()),
                    DirectionResponse.of(p.keepB()),
                    p.recommendedKeepId());
        }
    }

    /** A row of the absorbed book in a list; {@code why} — why it cannot be carried over. */
    public record RowLineResponse(
            String code, String name, @Nullable String why) {

        static List<RowLineResponse> first(List<RowLine> lines) {
            return lines.stream()
                    .limit(LIST_LIMIT)
                    .map(line -> new RowLineResponse(line.code(), line.name(), line.why()))
                    .toList();
        }
    }

    public record NameDiffResponse(String absorbedCode, String absorbedName, String keptCode, String keptName) {

        static List<NameDiffResponse> first(List<NameDiff> diffs) {
            return diffs.stream()
                    .limit(LIST_LIMIT)
                    .map(d -> new NameDiffResponse(d.absorbedCode(), d.absorbedName(), d.keptCode(), d.keptName()))
                    .toList();
        }
    }

    /**
     * What becomes of a column of the absorbed book.
     *
     * @param action "same" — it goes on as the same column of the kept book; "added" — it is added to the kept book
     * @param diffs in how many paired rows the two books hold different values: the value of the kept book stays
     */
    public record ColumnResponse(String name, String action, int diffs) {}

    /** An added role of the absorbed book; {@code merged} — the kept book has a role of this name already. */
    public record RoleResponse(String name, boolean merged) {}

    public record UsageResponse(int loads, int memos, int keys, int reports, List<String> bookColumns) {

        static UsageResponse of(Usage u) {
            return new UsageResponse(u.loads(), u.memos(), u.keys(), u.reports(), u.bookColumns());
        }
    }

    /**
     * What a merge would do.
     *
     * @param possible false — some rows can neither be paired nor carried: they are listed in {@code blocked}
     * @param keptWithCode how many rows of the kept book get a code of the new kind
     * @param keptWithout how many rows of the kept book have no pair: their code of the new kind stays empty
     * @param carried the absorbed rows without a pair, the first of them: each becomes a row of the kept book
     */
    public record PreviewResponse(
            BookResponse keep,
            BookResponse absorb,
            String how,
            boolean possible,
            int paired,
            int keptWithCode,
            int keptWithout,
            int carriedCount,
            List<RowLineResponse> carried,
            int blockedCount,
            List<RowLineResponse> blocked,
            int nameDiffCount,
            List<NameDiffResponse> nameDiffs,
            List<ColumnResponse> columns,
            List<RoleResponse> roles,
            String mainRole,
            String absorbedMainRole,
            boolean mainRolesDiffer,
            UsageResponse usage) {

        static PreviewResponse of(Preview preview) {
            SbpRefMergePlan plan = preview.plan();
            int keptRows = plan.kept().rows().size();
            return new PreviewResponse(
                    BookResponse.of(plan.kept().ref(), keptRows),
                    BookResponse.of(
                            plan.absorbed().ref(), plan.absorbed().rows().size()),
                    plan.how(),
                    plan.possible(),
                    plan.pairs().size(),
                    plan.keptWithCode(),
                    keptRows - plan.keptWithCode(),
                    plan.carried().size(),
                    RowLineResponse.first(plan.carried().stream()
                            .map(row -> new RowLine(row.code(), row.name(), null))
                            .toList()),
                    plan.blocked().size(),
                    RowLineResponse.first(plan.blocked()),
                    plan.nameDiffs().size(),
                    NameDiffResponse.first(plan.nameDiffs()),
                    plan.columns().stream()
                            .map(column -> new ColumnResponse(column.name(), column.action(), column.diffs()))
                            .toList(),
                    plan.roles().stream()
                            .map(role -> new RoleResponse(role.name(), role.mergedInto() != null))
                            .toList(),
                    plan.mainRole(),
                    plan.absorbed().ref().mainRole(),
                    plan.mainRolesDiffer(),
                    UsageResponse.of(preview.usage()));
        }
    }

    /** The two books of a merge: the one that stays and the one taken into it. */
    public record PairRequest(
            @Nullable Long keepId, @Nullable Long absorbId) {}

    /**
     * A merge.
     *
     * @param keepVersion the revision of the kept book the screen read
     * @param absorbVersion the revision of the absorbed book the screen read
     * @param kindName what the codes of the absorbed book are called in the kept one
     * @param name the name of the book after the merge; left out — the kept book keeps its name
     */
    public record MergeRequest(
            @Nullable Long keepId,
            @Nullable Long absorbId,
            @Nullable Integer keepVersion,
            @Nullable Integer absorbVersion,
            @Nullable String kindName,
            @Nullable String name) {}

    /** What a merge did, with the book that stays as it is now. */
    public record MergeResponse(
            RefResponse ref,
            int paired,
            int carried,
            int columnsAdded,
            int columnsHidden,
            int rolesMoved,
            int rolesMerged,
            UsageResponse usage) {

        static MergeResponse of(Result r) {
            return new MergeResponse(
                    RefResponse.of(r.book()),
                    r.paired(),
                    r.carried(),
                    r.columnsAdded(),
                    r.columnsHidden(),
                    r.rolesMoved(),
                    r.rolesMerged(),
                    UsageResponse.of(r.usage()));
        }
    }

    @Operation(
            summary = "List reference books that seem to be one",
            description = "The pairs of reference books that list the same things under different codes, with what "
                    + "a merge would bring whichever of the two stays. All of them come in one page: a department "
                    + "has tens of books and a few such pairs.")
    @GetMapping("/pairs")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<KeysetPage<PairResponse>> pairs() {
        List<PairResponse> pairs =
                service.pairs().stream().map(PairResponse::of).toList();
        return ResponseEntity.ok(KeysetPage.of(pairs, null, false, pairs.size()));
    }

    @Operation(
            summary = "Preview a merge of two reference books",
            description = "What merging one reference book into another would do: the rows that pair, the rows "
                    + "carried over, the rows that stop the merge, and everything that points at the book taken "
                    + "away. Nothing is changed.")
    @PostMapping("/preview")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_VIEW)
    public ResponseEntity<PreviewResponse> preview(@Valid @RequestBody PairRequest request) {
        return ResponseEntity.ok(PreviewResponse.of(
                service.preview(required("keepId", request.keepId()), required("absorbId", request.absorbId()))));
    }

    @Operation(
            summary = "Merge two reference books",
            description = "Takes one reference book into another, all or nothing: its codes become another kind of "
                    + "code of the book that stays, and loads, saved reports and other books that pointed at it "
                    + "point at that book. The book taken away goes to the archive.")
    @PostMapping("/apply")
    @RequiresPermission(form = SbpPref.FORM_REFS, action = SbpPref.ACTION_ARCHIVE)
    public ResponseEntity<MergeResponse> merge(@Valid @RequestBody MergeRequest request) {
        Request merge = new Request(
                required("keepId", request.keepId()),
                required("absorbId", request.absorbId()),
                request.keepVersion(),
                request.absorbVersion(),
                request.kindName(),
                request.name());
        return ResponseEntity.ok(MergeResponse.of(service.merge(merge, SbpRefController.userId())));
    }

    private static long required(String field, @Nullable Long id) {
        if (id == null) {
            throw ApiException.validation(
                    "error.validation_failed",
                    List.of(FieldErrorItem.keyed(field, "REQUIRED", "error.sbp.merge_book_required")));
        }
        return id;
    }
}
