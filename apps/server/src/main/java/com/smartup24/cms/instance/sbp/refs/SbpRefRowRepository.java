package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpBookNames;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** Reads and writes the rows of reference books (migration V239). The service sets the transaction. */
@Repository
public class SbpRefRowRepository {

    private static final String ROW_COLUMNS = "id, ref_id, code, name, vals, lock_version";

    /** Free search: the code, the name or any value of the row holds the text, case ignored. */
    private static final String SEARCH = """
             and (cast(:like as text) is null
                  or code ilike cast(:like as text) escape '\\'
                  or name ilike cast(:like as text) escape '\\'
                  or cast(vals as text) ilike cast(:like as text) escape '\\')
            """;

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpRefRowRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_ref_rows");
    }

    /** Newest rows first; {@code beforeId} is the last row of the previous page. */
    public List<Row> page(long refId, @Nullable String q, @Nullable Long beforeId, int limit) {
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId" + SEARCH
                        + " and (cast(:before as bigint) is null or id < :before) order by id desc limit :limit")
                .param("refId", refId)
                .param("like", like(q))
                .param("before", beforeId)
                .param("limit", limit)
                .query(this::mapRow)
                .list();
    }

    /** Every row of the book, in the order they were added. */
    public List<Row> all(long refId) {
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId order by id")
                .param("refId", refId)
                .query(this::mapRow)
                .list();
    }

    /**
     * Every row of the book, held for the program until its work is stored: a person who saves one of these rows
     * meanwhile waits and is then told the row has moved on.
     */
    public List<Row> allForUpdate(long refId) {
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId order by id for update")
                .param("refId", refId)
                .query(this::mapRow)
                .list();
    }

    public long count(long refId, @Nullable String q) {
        return jdbc.sql("select count(*) from sbp_ref_rows where ref_id = :refId" + SEARCH)
                .param("refId", refId)
                .param("like", like(q))
                .query(Long.class)
                .single();
    }

    public Optional<Row> find(long refId, long rowId) {
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId and id = :id")
                .param("refId", refId)
                .param("id", rowId)
                .query(this::mapRow)
                .optional();
    }

    public Optional<Row> findByCode(long refId, String code) {
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId and code = :code")
                .param("refId", refId)
                .param("code", code)
                .query(this::mapRow)
                .optional();
    }

    /**
     * A row of the book, other than {@code exceptId}, that goes by this code in the kind of code the column holds.
     */
    public Optional<Row> findByKindCode(long refId, String colKey, String code, long exceptId) {
        return jdbc
                .sql("select " + ROW_COLUMNS + " from sbp_ref_rows"
                        + " where ref_id = :refId and id <> :id and position(:code in vals ->> :key) > 0 order by id")
                .param("refId", refId)
                .param("id", exceptId)
                .param("code", code)
                .param("key", colKey)
                .query(this::mapRow)
                .list()
                .stream()
                .filter(row -> SbpBookNames.kindCodes(String.valueOf(row.vals().get(colKey)))
                        .contains(code))
                .findFirst();
    }

    /** Rows of the book with this exact name, other than {@code exceptId}: the candidates for a twin row. */
    public List<Row> findByName(long refId, String name, long exceptId) {
        return jdbc.sql("select " + ROW_COLUMNS
                        + " from sbp_ref_rows where ref_id = :refId and btrim(name) = :name and id <> :id order by id")
                .param("refId", refId)
                .param("name", name)
                .param("id", exceptId)
                .query(this::mapRow)
                .list();
    }

    /** The rows of the book with these codes. */
    public List<Row> findByCodes(long refId, Collection<String> codes) {
        if (codes.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + ROW_COLUMNS + " from sbp_ref_rows where ref_id = :refId and code in (:codes)")
                .param("refId", refId)
                .param("codes", codes)
                .query(this::mapRow)
                .list();
    }

    /** The rows of the book that hold one of these codes in a column that points at another book. */
    public List<Row> findByValuesForUpdate(long refId, String colKey, Collection<String> codes) {
        if (codes.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(
                        "select " + ROW_COLUMNS
                                + " from sbp_ref_rows where ref_id = :refId and vals ->> :key in (:codes) order by id for update")
                .param("refId", refId)
                .param("key", colKey)
                .param("codes", codes)
                .query(this::mapRow)
                .list();
    }

    /** The largest code of the book among the codes that are whole numbers; empty — the book has none. */
    public Optional<Long> largestNumberCode(long refId) {
        return jdbc.sql("select max(cast(code as bigint)) from sbp_ref_rows"
                        + " where ref_id = :refId and code ~ '^[0-9]{1,18}$'")
                .param("refId", refId)
                .query((rs, n) -> Optional.ofNullable((Long) rs.getObject(1, Long.class)))
                .single();
    }

    /** The longest code of the book, if it has rows. */
    public Optional<String> longestCode(long refId) {
        return jdbc.sql("select code from sbp_ref_rows where ref_id = :refId order by length(code) desc, id limit 1")
                .param("refId", refId)
                .query(String.class)
                .optional();
    }

    /** Whether any row holds a value in this column. */
    public boolean columnHasData(long refId, String colKey) {
        return jdbc.sql("select exists (select 1 from sbp_ref_rows where ref_id = :refId and jsonb_exists(vals, :key))")
                .param("refId", refId)
                .param("key", colKey)
                .query(Boolean.class)
                .single();
    }

    /** How many rows of a book hold this code in a column that points at another book. */
    public long countWithValue(long refId, String colKey, String code) {
        return jdbc.sql("select count(*) from sbp_ref_rows where ref_id = :refId and vals ->> :key = :code")
                .param("refId", refId)
                .param("key", colKey)
                .param("code", code)
                .query(Long.class)
                .single();
    }

    /** Rewrites a code other books point at, after the code of the row changed. */
    public void replaceValue(long refId, String colKey, String oldCode, String newCode, String actor) {
        jdbc.sql("""
                        update sbp_ref_rows
                        set vals = jsonb_set(vals, array[cast(:key as text)], to_jsonb(cast(:newCode as text))),
                            modified_at = now(), modified_by = :actor, lock_version = lock_version + 1
                        where ref_id = :refId and vals ->> :key = :oldCode
                        """)
                .param("refId", refId)
                .param("key", colKey)
                .param("oldCode", oldCode)
                .param("newCode", newCode)
                .param("actor", actor)
                .update();
    }

    public long insert(long refId, RowData d, String actor) {
        return jdbc.sql("""
                        insert into sbp_ref_rows (ref_id, code, name, vals, created_by, modified_by)
                        values (:refId, :code, :name, cast(:vals as jsonb), :actor, :actor)
                        returning id
                        """)
                .param("refId", refId)
                .param("code", d.code())
                .param("name", d.name())
                .param("vals", json.object(d.vals()))
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    /** Replaces a row from the revision it was read at: 0 — the row has moved on. */
    public int update(long refId, long rowId, RowData d, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_ref_rows
                        set code = :code, name = :name, vals = cast(:vals as jsonb),
                            modified_at = now(), modified_by = :actor, lock_version = lock_version + 1
                        where ref_id = :refId and id = :id and lock_version = :revision
                        """)
                .param("revision", revision)
                .param("refId", refId)
                .param("id", rowId)
                .param("code", d.code())
                .param("name", d.name())
                .param("vals", json.object(d.vals()))
                .param("actor", actor)
                .update();
    }

    /**
     * Puts the texts the program worked out into the composite columns of a row; every other value of the row,
     * its code and its name stay as they are.
     *
     * @param keys the keys of the composite columns of the book
     * @param texts the texts by key; a column without an entry holds nothing
     */
    public void setComposites(long rowId, Collection<String> keys, Map<String, Object> texts, String actor) {
        Map<String, Object> cleared = new LinkedHashMap<>();
        keys.forEach(key -> cleared.put(key, true));
        jdbc.sql("""
                        update sbp_ref_rows
                        set vals = (vals - coalesce(
                                (select array_agg(k) from jsonb_object_keys(cast(:cleared as jsonb)) as k),
                                cast(array[] as text[]))) || cast(:texts as jsonb),
                            modified_at = now(), modified_by = :actor, lock_version = lock_version + 1
                        where id = :id
                        """)
                .param("id", rowId)
                .param("cleared", json.object(cleared))
                .param("texts", json.object(texts))
                .param("actor", actor)
                .update();
    }

    public int delete(long refId, long rowId) {
        return jdbc.sql("delete from sbp_ref_rows where ref_id = :refId and id = :id")
                .param("refId", refId)
                .param("id", rowId)
                .update();
    }

    private static @Nullable String like(@Nullable String q) {
        if (q == null) {
            return null;
        }
        return "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private Row mapRow(ResultSet rs, int n) throws SQLException {
        return new Row(
                rs.getLong("id"),
                rs.getLong("ref_id"),
                rs.getString("code"),
                rs.getString("name"),
                json.readObject(rs.getString("vals")),
                rs.getLong("lock_version"));
    }
}
