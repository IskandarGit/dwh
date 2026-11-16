package com.smartup24.cms.instance.sbp.refs;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Reference books of module sbp: a book, its columns and rows, and the drafts a person sends to change them. */
public final class SbpRefModel {

    private SbpRefModel() {}

    /** What a column holds. */
    public enum ColType {
        TEXT,
        NUMBER,
        DATE,
        BOOL,
        CHOICE,
        REF,
        /** Another kind of code of the row: the code, or the codes through a semicolon, the row goes by elsewhere. */
        CODE;

        public String db() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Optional<ColType> of(@Nullable String value) {
            for (ColType type : values()) {
                if (type.db().equals(value)) {
                    return Optional.of(type);
                }
            }
            return Optional.empty();
        }
    }

    public record Ref(
            long id,
            String name,
            String descr,
            int codeLen,
            boolean codePad,
            int nameLen,
            int lockVersion,
            @Nullable Instant archivedAt,
            Instant modifiedAt,
            String mainRole,
            boolean rolesOn) {

        public boolean archived() {
            return archivedAt != null;
        }
    }

    public record Column(
            long id,
            long refId,
            int ordinal,
            String name,
            ColType type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            List<String> choices,
            boolean required,
            boolean hidden) {

        /** The key of this column's value in a row. */
        public String key() {
            return Long.toString(id);
        }
    }

    /** A role a person added to a book; the main role is not one of these, it is {@code Ref.mainRole}. */
    public record Role(long id, long refId, String name) {}

    public record Row(long id, long refId, String code, String name, Map<String, Object> vals, long revision) {}

    public record RefSummary(long id, String name, String descr, long rowCount, Instant modifiedAt, boolean archived) {}

    /** A column of another book that points at this one. */
    public record Usage(long refId, String refName, long colId, String colName) {}

    /** A column as a person sent it: nothing is checked yet. */
    public record ColumnDraft(
            @Nullable Long id,
            @Nullable String name,
            @Nullable String type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            @Nullable List<String> choices,
            boolean required,
            boolean hidden) {}

    /** A book as a person sent it: nothing is checked yet. */
    public record StructureDraft(
            @Nullable String name,
            @Nullable String descr,
            @Nullable Integer codeLen,
            boolean codePad,
            @Nullable Integer nameLen,
            List<ColumnDraft> columns) {}

    /** An added role as a person sent it with the book: without {@code id} it is a new one. */
    public record RoleDraft(@Nullable Long id, @Nullable String name) {}

    /**
     * The roles of a book as a person sent them with the book: the switch, the name of the main role and the added
     * roles — one that is left out is removed.
     */
    public record RolesDraft(boolean on, @Nullable String mainName, List<RoleDraft> added) {}

    /** A row as a person sent it: values by column id. */
    public record RowDraft(@Nullable String code, @Nullable String name, Map<String, Object> vals) {}

    /** A checked column ready to be stored. */
    public record ColumnData(
            @Nullable Long id,
            String name,
            ColType type,
            @Nullable Integer textLen,
            @Nullable Long targetRefId,
            List<String> choices,
            boolean required,
            boolean hidden) {}

    /** A checked book ready to be stored. */
    public record StructureData(
            String name, String descr, int codeLen, boolean codePad, int nameLen, List<ColumnData> columns) {}

    /** A checked row ready to be stored. */
    public record RowData(String code, String name, Map<String, Object> vals) {}
}
