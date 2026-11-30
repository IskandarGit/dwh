package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * What the merge of two reference books reads and rewrites outside the books themselves: the columns of the loads
 * and of the memory of columns, the keys "the whole file belongs to", the saved reports, and the link columns of
 * other books. The service sets the transaction.
 */
@Repository
public class SbpRefMergeRepository {

    private static final TypeReference<List<Column>> MARKUP = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpRefMergeRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_loads");
    }

    /** The columns a person or the program left at a load. */
    public record LoadColumns(long id, List<Column> columns) {}

    /** The columns kept for the header of a file. */
    public record Memo(String signature, List<Column> columns) {}

    public record Report(long id, Spec spec) {}

    /** A link column of a book: {@code hidden} — it is not shown, {@code archived} — its book is in the archive. */
    public record LinkColumn(long id, long refId, String refName, String name, int ordinal, boolean hidden, boolean archived) {

        public String key() {
            return Long.toString(id);
        }
    }

    /** A key "the whole file belongs to a row of the book". */
    public record FileKey(long loadId, @Nullable String code) {}

    /** Holds the book until the end of the transaction: two merges of one book go one after the other. */
    public void lock(long refId) {
        jdbc.sql("select id from sbp_refs where id = :id for update")
                .param("id", refId)
                .query(Long.class)
                .optional();
    }

    public List<LoadColumns> loads() {
        return jdbc.sql("select id, columns from sbp_loads where columns is not null order by id")
                .query((rs, n) -> new LoadColumns(rs.getLong("id"), json.read(rs.getString("columns"), MARKUP)))
                .list();
    }

    /** Keeps the columns of a load and moves its revision on: a screen that read the load before is told so. */
    public void saveLoad(long id, List<Column> columns, String actor) {
        jdbc.sql("""
                        update sbp_loads
                        set columns = cast(:columns as jsonb), modified_at = now(), modified_by = :actor,
                            lock_version = lock_version + 1
                        where id = :id
                        """)
                .param("id", id)
                .param("columns", json.write(columns))
                .param("actor", actor)
                .update();
    }

    public List<Memo> memos() {
        return jdbc.sql("select signature_sha256, columns from sbp_column_memos order by signature_sha256")
                .query((rs, n) -> new Memo(rs.getString("signature_sha256"), json.read(rs.getString("columns"), MARKUP)))
                .list();
    }

    public void saveMemo(String signature, List<Column> columns, String actor) {
        jdbc.sql("""
                        update sbp_column_memos
                        set columns = cast(:columns as jsonb), modified_at = now(), modified_by = :actor
                        where signature_sha256 = :signature
                        """)
                .param("signature", signature)
                .param("columns", json.write(columns))
                .param("actor", actor)
                .update();
    }

    public List<Report> reports() {
        return jdbc.sql("select id, spec from sbp_reports order by id")
                .query((rs, n) -> new Report(rs.getLong("id"), json.read(rs.getString("spec"), Spec.class)))
                .list();
    }

    public void saveReport(long id, Spec spec) {
        jdbc.sql("""
                        update sbp_reports
                        set spec = cast(:spec as jsonb), modified_at = now(), lock_version = lock_version + 1
                        where id = :id
                        """)
                .param("id", id)
                .param("spec", json.write(spec))
                .update();
    }

    /** Every column, of any book, that points at the book. */
    public List<LinkColumn> linksTo(long refId) {
        return jdbc.sql("""
                        select c.id, c.ref_id, r.name as ref_name, c.name, c.ordinal, c.hidden_at, r.archived_at
                        from sbp_ref_cols c
                        join sbp_refs r on r.id = c.ref_id
                        where c.target_ref_id = :id
                        order by c.ref_id, c.ordinal, c.id
                        """)
                .param("id", refId)
                .query((rs, n) -> new LinkColumn(
                        rs.getLong("id"),
                        rs.getLong("ref_id"),
                        rs.getString("ref_name"),
                        rs.getString("name"),
                        rs.getInt("ordinal"),
                        rs.getTimestamp("hidden_at") != null,
                        rs.getTimestamp("archived_at") != null))
                .list();
    }

    /** Turns a link column to another book. */
    public void retarget(long colId, long toRefId) {
        jdbc.sql("update sbp_ref_cols set target_ref_id = :to where id = :id")
                .param("to", toRefId)
                .param("id", colId)
                .update();
    }

    /** Replaces the values of the own columns of a row. */
    public void setVals(long rowId, Map<String, Object> vals, String actor) {
        jdbc.sql("""
                        update sbp_ref_rows
                        set vals = cast(:vals as jsonb), modified_at = now(), modified_by = :actor,
                            lock_version = lock_version + 1
                        where id = :id
                        """)
                .param("id", rowId)
                .param("vals", json.object(vals))
                .param("actor", actor)
                .update();
    }

    /** Gives an added role of one book to another book. */
    public void moveRole(long roleId, long toRefId, String actor) {
        jdbc.sql("update sbp_ref_roles set ref_id = :to, modified_at = now(), modified_by = :actor where id = :id")
                .param("to", toRefId)
                .param("actor", actor)
                .param("id", roleId)
                .update();
    }

    public List<FileKey> keys(long refId) {
        return jdbc.sql("select load_id, code from sbp_load_keys where ref_id = :id order by load_id")
                .param("id", refId)
                .query((rs, n) -> new FileKey(rs.getLong("load_id"), rs.getString("code")))
                .list();
    }

    public boolean hasKey(long loadId, long refId) {
        return jdbc.sql("select exists (select 1 from sbp_load_keys"
                        + " where load_id = :load and ref_id = :ref and auto is null)")
                .param("load", loadId)
                .param("ref", refId)
                .query(Boolean.class)
                .single();
    }

    /** Removes a key the program once found by itself: such keys are read by nobody. */
    public void dropFoundKey(long loadId, long refId) {
        jdbc.sql("delete from sbp_load_keys where load_id = :load and ref_id = :ref and auto is not null")
                .param("load", loadId)
                .param("ref", refId)
                .update();
    }

    public void dropKey(long loadId, long refId) {
        jdbc.sql("delete from sbp_load_keys where load_id = :load and ref_id = :ref")
                .param("load", loadId)
                .param("ref", refId)
                .update();
    }

    /** Gives the key of a load in one book to another book, under the code the row has there. */
    public void moveKey(long loadId, long fromRefId, long toRefId, @Nullable String code) {
        jdbc.sql("update sbp_load_keys set ref_id = :to, code = :code where load_id = :load and ref_id = :from")
                .param("to", toRefId)
                .param("code", code)
                .param("load", loadId)
                .param("from", fromRefId)
                .update();
    }

    /** Renames a live book and moves its revision on. */
    public void rename(long refId, String name, String actor) {
        jdbc.sql("""
                        update sbp_refs
                        set name = :name, lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("name", name)
                .param("actor", actor)
                .param("id", refId)
                .update();
    }

    /** Moves the revision of a book on: its columns, rows and roles were changed by the merge. */
    public void touch(long refId, String actor) {
        jdbc.sql("""
                        update sbp_refs
                        set lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("actor", actor)
                .param("id", refId)
                .update();
    }
}
