package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.refs.SbpRefImportService.Preview;
import com.smartup24.cms.instance.sbp.refs.SbpRefImportService.Result;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RefSummary;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RoleDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RolesDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleService;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowService.RowView;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Requests and responses of the reference book API. */
public final class SbpRefDtos {

    private SbpRefDtos() {}

    /** A book in the list. */
    public record RefItem(long id, String name, String descr, long rowCount, Instant modifiedAt, boolean archived) {

        public static RefItem of(RefSummary s) {
            return new RefItem(s.id(), s.name(), s.descr(), s.rowCount(), s.modifiedAt(), s.archived());
        }
    }

    /**
     * A column of a book.
     *
     * @param hasData some row holds a value in the column: its kind may not change
     * @param parts what a composite column is built of, in order: "code", "name" or the id of a column of the book
     */
    public record ColumnResponse(
            long id,
            String name,
            String type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            List<String> choices,
            boolean required,
            boolean hidden,
            boolean hasData,
            List<String> parts) {

        static ColumnResponse of(Column c, boolean hasData) {
            return new ColumnResponse(
                    c.id(),
                    c.name(),
                    c.type().db(),
                    c.textLen(),
                    c.targetRefId(),
                    c.choices(),
                    c.required(),
                    c.hidden(),
                    hasData,
                    c.parts());
        }
    }

    /** A column of another book that points at this one. */
    public record UsageResponse(long refId, String refName, String columnName) {

        static UsageResponse of(Usage u) {
            return new UsageResponse(u.refId(), u.refName(), u.colName());
        }
    }

    /** One book with its columns, the hidden ones too. */
    public record RefResponse(
            long id,
            String name,
            String descr,
            int codeLen,
            boolean codePad,
            int nameLen,
            int lockVersion,
            boolean archived,
            long rowCount,
            Instant modifiedAt,
            List<ColumnResponse> columns,
            List<UsageResponse> usedBy,
            boolean rolesOn,
            List<RoleResponse> roles) {

        public static RefResponse of(RefView v) {
            return new RefResponse(
                    v.ref().id(),
                    v.ref().name(),
                    v.ref().descr(),
                    v.ref().codeLen(),
                    v.ref().codePad(),
                    v.ref().nameLen(),
                    v.ref().lockVersion(),
                    v.ref().archived(),
                    v.rowCount(),
                    v.ref().modifiedAt(),
                    v.columns().stream()
                            .map(c -> ColumnResponse.of(c, v.columnsWithData().contains(c.id())))
                            .toList(),
                    v.usedBy().stream().map(UsageResponse::of).toList(),
                    v.ref().rolesOn(),
                    RoleResponse.of(v));
        }
    }

    /** A role of a book. The first one is the main role: its id is 0, its name may be empty, it is never removed. */
    public record RoleResponse(long id, String name, boolean main) {

        static List<RoleResponse> of(RefView v) {
            List<RoleResponse> out = new ArrayList<>();
            out.add(new RoleResponse(SbpRefRoleService.MAIN_ROLE, v.ref().mainRole(), true));
            v.roles().forEach(r -> out.add(new RoleResponse(r.id(), r.name(), false)));
            return out;
        }
    }

    /** The name of a role in a request. */
    public record RoleRequest(@Nullable String name) {}

    /** Switches the roles of a book on or off. */
    public record RolesOnRequest(@Nullable Boolean enabled) {}

    /** A column of a sheet: its index, its header and the first values under it. */
    public record SheetColumnResponse(int index, String name, List<String> samples) {}

    /** What a sheet holds, before anything is loaded. */
    public record SheetPreviewResponse(
            List<String> sheets, String sheet, int headerRow, List<SheetColumnResponse> columns, int rowCount) {

        public static SheetPreviewResponse of(Preview p) {
            return new SheetPreviewResponse(
                    p.sheets(),
                    p.sheet(),
                    p.headerRow(),
                    p.columns().stream()
                            .map(c -> new SheetColumnResponse(c.index(), c.name(), c.samples()))
                            .toList(),
                    p.rowCount());
        }
    }

    /** A reason a row of a sheet was refused: the catalog key of its text and the values of the placeholders. */
    public record ReasonResponse(String field, String messageKey, Map<String, Object> params) {}

    /** A row of a sheet that was not added. */
    public record RefusedRowResponse(int rowNo, List<ReasonResponse> reasons) {}

    /**
     * The outcome of loading a sheet.
     *
     * @param refusedCount how many rows were refused; {@code refused} lists the first of them
     */
    public record SheetImportResponse(
            String sheet, int added, int refusedCount, List<RefusedRowResponse> refused, RefResponse ref) {

        public static SheetImportResponse of(Result r) {
            return new SheetImportResponse(
                    r.sheet(),
                    r.added(),
                    r.refusedCount(),
                    r.refused().stream()
                            .map(x -> new RefusedRowResponse(
                                    x.rowNo(),
                                    x.errors().stream()
                                            .map(e -> new ReasonResponse(
                                                    e.field(),
                                                    e.messageKey(),
                                                    e.params() == null ? Map.of() : e.params()))
                                            .toList()))
                            .toList(),
                    RefResponse.of(r.ref()));
        }
    }

    /**
     * A column in a request: without {@code id} it is a new one; {@code hidden} hides or returns it.
     *
     * @param key the name the request gives a new column (a lower-case word), so a composite column of the same
     *     request can name it as a part
     * @param parts what a composite column is built of, in order: "code", "name", the id of a saved column or the
     *     {@code key} of a new one
     */
    public record ColumnRequest(
            @Nullable Long id,
            @Nullable String name,
            @Nullable String type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            @Nullable List<String> choices,
            @Nullable Boolean required,
            @Nullable Boolean hidden,
            @Nullable String key,
            @Nullable List<String> parts) {

        ColumnDraft toDraft() {
            return new ColumnDraft(
                    id,
                    name,
                    type,
                    textLen,
                    targetRefId,
                    choices,
                    Boolean.TRUE.equals(required),
                    Boolean.TRUE.equals(hidden),
                    key,
                    parts);
        }
    }

    /** An added role in the request of a book: without {@code id} it is a new one. */
    public record RoleItemRequest(
            @Nullable Long id, @Nullable String name) {}

    /**
     * The roles of a book in the request that changes the book: the switch, the name of the main role and the added
     * roles — one that is left out is removed.
     */
    public record RolesRequest(
            @Nullable Boolean enabled,
            @Nullable String mainName,
            @Nullable List<RoleItemRequest> added) {

        public RolesDraft toDraft() {
            List<RoleDraft> drafts = new ArrayList<>();
            if (added != null) {
                for (RoleItemRequest item : added) {
                    drafts.add(item == null ? new RoleDraft(null, null) : new RoleDraft(item.id(), item.name()));
                }
            }
            return new RolesDraft(Boolean.TRUE.equals(enabled), mainName, drafts);
        }
    }

    /**
     * A book in a request; {@code lockVersion} is required when an existing book is changed. {@code roles} changes
     * the roles together with the book; left out — the roles stay as they are.
     */
    public record RefRequest(
            @Nullable String name,
            @Nullable String descr,
            @Nullable Integer codeLen,
            @Nullable Boolean codePad,
            @Nullable Integer nameLen,
            @Nullable Integer lockVersion,
            @Nullable List<ColumnRequest> columns,
            @Nullable RolesRequest roles) {

        public StructureDraft toDraft() {
            List<ColumnDraft> drafts = columns == null
                    ? List.of()
                    : columns.stream().map(c -> c == null ? null : c.toDraft()).toList();
            return new StructureDraft(name, descr, codeLen, Boolean.TRUE.equals(codePad), nameLen, drafts);
        }
    }

    /** A row in a request: {@code vals} holds the values of the own columns by column id. */
    public record RowRequest(
            @Nullable String code,
            @Nullable String name,
            @Nullable Map<String, Object> vals) {

        public RowDraft toDraft() {
            return new RowDraft(code, name, vals == null ? Map.of() : vals);
        }
    }

    /**
     * A row of a book.
     *
     * @param vals the values of the own columns by column id; a composite column holds the text the program built
     * @param labels for the columns that point at another book: column id -> the name of the row behind the code
     */
    public record RowResponse(
            long id, long revision, String code, String name, Map<String, Object> vals, Map<String, String> labels)
            implements Revisioned {

        public static RowResponse of(RowView v) {
            return new RowResponse(
                    v.row().id(),
                    v.row().revision(),
                    v.row().code(),
                    v.row().name(),
                    v.row().vals(),
                    v.labels());
        }
    }
}
