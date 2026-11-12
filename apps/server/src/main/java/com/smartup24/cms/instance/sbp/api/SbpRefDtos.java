package com.smartup24.cms.instance.sbp.api;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RefSummary;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowService.RowView;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import java.time.Instant;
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
            boolean hasData) {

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
                    hasData);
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
            List<UsageResponse> usedBy) {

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
                    v.usedBy().stream().map(UsageResponse::of).toList());
        }
    }

    /** A column in a request: without {@code id} it is a new one; {@code hidden} hides or returns it. */
    public record ColumnRequest(
            @Nullable Long id,
            @Nullable String name,
            @Nullable String type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            @Nullable List<String> choices,
            @Nullable Boolean required,
            @Nullable Boolean hidden) {

        ColumnDraft toDraft() {
            return new ColumnDraft(
                    id,
                    name,
                    type,
                    textLen,
                    targetRefId,
                    choices,
                    Boolean.TRUE.equals(required),
                    Boolean.TRUE.equals(hidden));
        }
    }

    /** A book in a request; {@code lockVersion} is required when an existing book is changed. */
    public record RefRequest(
            @Nullable String name,
            @Nullable String descr,
            @Nullable Integer codeLen,
            @Nullable Boolean codePad,
            @Nullable Integer nameLen,
            @Nullable Integer lockVersion,
            @Nullable List<ColumnRequest> columns) {

        public StructureDraft toDraft() {
            List<ColumnDraft> drafts = columns == null
                    ? List.of()
                    : columns.stream().map(c -> c == null ? null : c.toDraft()).toList();
            return new StructureDraft(name, descr, codeLen, Boolean.TRUE.equals(codePad), nameLen, drafts);
        }
    }

    /** A row in a request: {@code vals} holds the values of the own columns by column id. */
    public record RowRequest(@Nullable String code, @Nullable String name, @Nullable Map<String, Object> vals) {

        public RowDraft toDraft() {
            return new RowDraft(code, name, vals == null ? Map.of() : vals);
        }
    }

    /**
     * A row of a book.
     *
     * @param labels for the columns that point at another book: column id -> the name of the row behind the code
     */
    public record RowResponse(long id, String code, String name, Map<String, Object> vals, Map<String, String> labels) {

        public static RowResponse of(RowView v) {
            return new RowResponse(v.row().id(), v.row().code(), v.row().name(), v.row().vals(), v.labels());
        }
    }
}
