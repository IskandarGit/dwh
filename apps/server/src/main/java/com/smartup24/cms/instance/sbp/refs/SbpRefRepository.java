package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RefSummary;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Reads and writes reference books and their columns (migration V239). The service sets the transaction. */
@Repository
public class SbpRefRepository {

    private static final String REF_COLUMNS =
            "id, name, descr, code_len, code_pad, name_len, lock_version, archived_at, modified_at, main_role, roles_on";

    private static final String COL_COLUMNS =
            "id, ref_id, ordinal, name, col_type, text_len, target_ref_id, choices, required, hidden_at, code_kind,"
                    + " parts";

    private static final TypeReference<List<String>> TEXTS = new TypeReference<>() {};

    /** The number of the database-wide lock of {@link #lockWrites}: no other module takes this one. */
    private static final long WRITES_LOCK = 725_310_257L;

    /** How long a change waits for another one to end before the person is told to come again. */
    private static final Duration WRITES_WAIT = Duration.ofSeconds(20);

    private static final Duration WRITES_POLL = Duration.ofMillis(200);

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpRefRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_ref_cols");
    }

    /** Books in the order they were made; {@code afterId} is the last book of the previous page. */
    public List<RefSummary> page(boolean archived, @Nullable Long afterId, int limit) {
        return jdbc.sql("""
                        select r.id, r.name, r.descr, r.modified_at, r.archived_at,
                               (select count(*) from sbp_ref_rows w where w.ref_id = r.id) as row_count
                        from sbp_refs r
                        where (r.archived_at is not null) = :archived
                          and (cast(:after as bigint) is null or r.id > :after)
                        order by r.id
                        limit :limit
                        """)
                .param("archived", archived)
                .param("after", afterId)
                .param("limit", limit)
                .query((rs, n) -> new RefSummary(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("descr"),
                        rs.getLong("row_count"),
                        rs.getTimestamp("modified_at").toInstant(),
                        rs.getTimestamp("archived_at") != null))
                .list();
    }

    public long count(boolean archived) {
        return jdbc.sql("select count(*) from sbp_refs where (archived_at is not null) = :archived")
                .param("archived", archived)
                .query(Long.class)
                .single();
    }

    public Optional<Ref> find(long id) {
        return jdbc.sql("select " + REF_COLUMNS + " from sbp_refs where id = :id")
                .param("id", id)
                .query(SbpRefRepository::mapRef)
                .optional();
    }

    /** Every live book, in the order they were made. */
    public List<Ref> live() {
        return jdbc.sql("select " + REF_COLUMNS + " from sbp_refs where archived_at is null order by id")
                .query(SbpRefRepository::mapRef)
                .list();
    }

    /** A live book with this exact name, other than {@code exceptId}. */
    public boolean nameTaken(String name, long exceptId) {
        return jdbc.sql(
                        "select exists (select 1 from sbp_refs where name = :name and archived_at is null and id <> :id)")
                .param("name", name)
                .param("id", exceptId)
                .query(Boolean.class)
                .single();
    }

    public long insert(StructureData d, String actor) {
        return jdbc.sql("""
                        insert into sbp_refs (name, descr, code_len, code_pad, name_len, created_by, modified_by)
                        values (:name, :descr, :codeLen, :codePad, :nameLen, :actor, :actor)
                        returning id
                        """)
                .param("name", d.name())
                .param("descr", d.descr())
                .param("codeLen", d.codeLen())
                .param("codePad", d.codePad())
                .param("nameLen", d.nameLen())
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    public int update(long id, int expectedLockVersion, StructureData d, String actor) {
        return jdbc.sql("""
                        update sbp_refs
                        set name = :name, descr = :descr, code_len = :codeLen, code_pad = :codePad,
                            name_len = :nameLen, lock_version = lock_version + 1,
                            modified_at = now(), modified_by = :actor
                        where id = :id and lock_version = :lv and archived_at is null
                        """)
                .param("name", d.name())
                .param("descr", d.descr())
                .param("codeLen", d.codeLen())
                .param("codePad", d.codePad())
                .param("nameLen", d.nameLen())
                .param("actor", actor)
                .param("id", id)
                .param("lv", expectedLockVersion)
                .update();
    }

    /**
     * Lets one piece of work at a time change reference books and their rows, until its transaction ends. A changed
     * name is followed through the rows of other books: two such pieces of work at once would each hold rows the
     * other one waits for, and a row saved while the program fills it anew would be checked against names that are
     * no longer true. The one that comes second waits and then sees what the first one stored; when the first one
     * is long — a large sheet is being loaded — the second is told to come again, not kept until its request ends.
     */
    public void lockWrites() {
        long until = System.nanoTime() + WRITES_WAIT.toNanos();
        while (!tryLockWrites()) {
            if (System.nanoTime() >= until) {
                throw SbpRefErrors.busy();
            }
            try {
                Thread.sleep(WRITES_POLL.toMillis());
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw SbpRefErrors.busy();
            }
        }
    }

    private boolean tryLockWrites() {
        return Boolean.TRUE.equals(jdbc.sql("select pg_try_advisory_xact_lock(:key)")
                .param("key", WRITES_LOCK)
                .query(Boolean.class)
                .single());
    }

    /** Marks the book changed: a row was added, changed or removed. */
    public void touch(long id, String actor) {
        jdbc.sql("update sbp_refs set modified_at = now(), modified_by = :actor where id = :id")
                .param("actor", actor)
                .param("id", id)
                .update();
    }

    public int setArchived(long id, boolean archived, String actor) {
        return jdbc.sql("""
                        update sbp_refs
                        set archived_at = case when :archived then now() end,
                            archived_by = case when :archived then cast(:actor as text) end,
                            lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id and (archived_at is not null) <> :archived
                        """)
                .param("archived", archived)
                .param("actor", actor)
                .param("id", id)
                .update();
    }

    /** Every column of the book, hidden ones too, in screen order. */
    public List<Column> columns(long refId) {
        return jdbc.sql("select " + COL_COLUMNS + " from sbp_ref_cols where ref_id = :id order by ordinal, id")
                .param("id", refId)
                .query(this::mapColumn)
                .list();
    }

    public long insertColumn(long refId, int ordinal, ColumnData c, String actor) {
        return jdbc.sql("""
                        insert into sbp_ref_cols (ref_id, ordinal, name, col_type, text_len, target_ref_id, choices,
                                                  required, hidden_at, hidden_by, code_kind, parts)
                        values (:refId, :ordinal, :name, :type, :textLen, :target, cast(:choices as jsonb), :required,
                                case when :hidden then now() end, case when :hidden then cast(:actor as text) end,
                                :codeKind, cast(:parts as jsonb))
                        returning id
                        """)
                .param("refId", refId)
                .param("ordinal", ordinal)
                .param("name", c.name())
                .param("type", stored(c.type()))
                .param("codeKind", c.type() == ColType.CODE)
                .param("parts", c.type() == ColType.COMPOSITE ? json.write(c.parts()) : null)
                .param("textLen", c.textLen())
                .param("target", c.targetRefId())
                .param("choices", c.type() == ColType.CHOICE ? json.write(c.choices()) : null)
                .param("required", c.required())
                .param("hidden", c.hidden())
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    public void updateColumn(long colId, int ordinal, ColumnData c) {
        jdbc.sql("""
                        update sbp_ref_cols
                        set ordinal = :ordinal, name = :name, col_type = :type, text_len = :textLen,
                            target_ref_id = :target, choices = cast(:choices as jsonb), required = :required,
                            hidden_at = null, hidden_by = null, code_kind = :codeKind,
                            parts = cast(:parts as jsonb)
                        where id = :id
                        """)
                .param("ordinal", ordinal)
                .param("name", c.name())
                .param("type", stored(c.type()))
                .param("codeKind", c.type() == ColType.CODE)
                .param("parts", c.type() == ColType.COMPOSITE ? json.write(c.parts()) : null)
                .param("textLen", c.textLen())
                .param("target", c.targetRefId())
                .param("choices", c.type() == ColType.CHOICE ? json.write(c.choices()) : null)
                .param("required", c.required())
                .param("id", colId)
                .update();
    }

    /** Hides a column: it leaves the screen, its values stay in the rows. */
    public void hideColumn(long colId, int ordinal, String actor) {
        jdbc.sql("""
                        update sbp_ref_cols
                        set ordinal = :ordinal, hidden_at = coalesce(hidden_at, now()),
                            hidden_by = coalesce(hidden_by, cast(:actor as text))
                        where id = :id
                        """)
                .param("ordinal", ordinal)
                .param("actor", actor)
                .param("id", colId)
                .update();
    }

    /** Visible columns of live books that point at this book. */
    public List<Usage> usedBy(long refId) {
        return jdbc.sql("""
                        select r.id as ref_id, r.name as ref_name, c.id as col_id, c.name as col_name
                        from sbp_ref_cols c
                        join sbp_refs r on r.id = c.ref_id
                        where c.target_ref_id = :id and c.hidden_at is null and r.archived_at is null
                        order by r.id, c.ordinal
                        """)
                .param("id", refId)
                .query((rs, n) -> new Usage(
                        rs.getLong("ref_id"), rs.getString("ref_name"), rs.getLong("col_id"), rs.getString("col_name")))
                .list();
    }

    /**
     * A kind of code is stored as a text column with the mark code_kind (V253), a composite column — as a text
     * column with its parts (V257).
     */
    private static String stored(ColType type) {
        return type == ColType.CODE || type == ColType.COMPOSITE ? ColType.TEXT.db() : type.db();
    }

    private static Ref mapRef(ResultSet rs, int n) throws SQLException {
        Timestamp archived = rs.getTimestamp("archived_at");
        return new Ref(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("descr"),
                rs.getInt("code_len"),
                rs.getBoolean("code_pad"),
                rs.getInt("name_len"),
                rs.getInt("lock_version"),
                archived == null ? null : archived.toInstant(),
                rs.getTimestamp("modified_at").toInstant(),
                rs.getString("main_role"),
                rs.getBoolean("roles_on"));
    }

    private Column mapColumn(ResultSet rs, int n) throws SQLException {
        String choices = rs.getString("choices");
        String parts = rs.getString("parts");
        return new Column(
                rs.getLong("id"),
                rs.getLong("ref_id"),
                rs.getInt("ordinal"),
                rs.getString("name"),
                type(rs.getBoolean("code_kind"), parts != null, rs.getString("col_type")),
                (Integer) rs.getObject("text_len"),
                (Long) rs.getObject("target_ref_id"),
                choices == null ? List.of() : json.read(choices, TEXTS),
                rs.getBoolean("required"),
                rs.getTimestamp("hidden_at") != null,
                parts == null ? List.of() : json.read(parts, TEXTS));
    }

    private static ColType type(boolean codeKind, boolean composite, String stored) {
        if (codeKind) {
            return ColType.CODE;
        }
        return composite ? ColType.COMPOSITE : ColType.of(stored).orElseThrow();
    }
}
