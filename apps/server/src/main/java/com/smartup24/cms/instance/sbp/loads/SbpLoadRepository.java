package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Reads and writes the loads of data files (migration V242). The service sets the transaction. */
@Repository
public class SbpLoadRepository {

    private static final String COLUMNS = "id, status, file_id, file_name, file_sha256, file_size, sheets, sheet,"
            + " header_top, header_bottom, header_left, modified_at, columns, cut, period_source, cuts,"
            + " form_no, origin_id, origin_kind, period_chosen, above, loaded_at, lock_version";

    private static final TypeReference<List<String>> TEXTS = new TypeReference<>() {};
    private static final TypeReference<List<Column>> MARKUP = new TypeReference<>() {};
    private static final TypeReference<List<Cut>> CUTS = new TypeReference<>() {};
    private static final TypeReference<List<Above>> ABOVE = new TypeReference<>() {};

    /** The file is brought to take the place of an older load: that one is removed once this one is loaded. */
    public static final String ORIGIN_REPLACE = "replace";

    /** The file is brought as a new period of an older load: that one stays. */
    public static final String ORIGIN_PERIOD = "period";

    public static final String STATUS_DRAFT = "draft";
    public static final String STATUS_LOADED = "loaded";

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpLoadRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_loads");
    }

    /**
     * A load of a data file.
     *
     * @param sheets the names of the sheets of the file, in its order
     * @param sheet the chosen sheet; null — none chosen yet
     * @param header the place of the header on the chosen sheet; null — not set
     * @param columns what the columns hold as a person left it; null — nobody changed the guess of the program
     * @param cut the cut of the sheet that is loaded, from 1; null — not chosen
     * @param fileId the file in the storage; null — the rows are loaded and the file is no longer kept
     * @param periodSource where the period of the rows comes from: "header", "load" or the letters of a date
     *     column; null — as the program chooses
     * @param cuts the cuts of the sheet as they were when the rows were loaded; null — a draft
     * @param formNo the form the load is of: the number of the load its chain began with; null — a draft
     * @param originId the load this file is brought for; null — for none, or that load is gone
     * @param originKind "replace" or "period"; null — the file is brought for no load
     * @param periodChosen a person chose where the period comes from, not the program
     * @param above the text cells above the header as they were when the rows were loaded; null — a draft
     * @param loadedAt when the rows were loaded; null — a draft
     * @param revision the revision a change of the load names: every change moves it on
     */
    public record Load(
            long id,
            String status,
            @Nullable UUID fileId,
            String fileName,
            String fileSha256,
            long fileSize,
            List<String> sheets,
            @Nullable String sheet,
            @Nullable Header header,
            Instant modifiedAt,
            @Nullable List<Column> columns,
            @Nullable Integer cut,
            @Nullable String periodSource,
            @Nullable List<Cut> cuts,
            @Nullable Long formNo,
            @Nullable Long originId,
            @Nullable String originKind,
            boolean periodChosen,
            @Nullable List<Above> above,
            @Nullable Instant loadedAt,
            long revision) {

        public boolean draft() {
            return STATUS_DRAFT.equals(status);
        }
    }

    /**
     * A file as the storage keeps it and the sheets found in it.
     *
     * @param originId the load the file is brought for; null — for none
     * @param originKind "replace" or "period"; null — for none
     */
    public record NewLoad(
            UUID fileId,
            String fileName,
            String fileSha256,
            long fileSize,
            List<String> sheets,
            @Nullable Long originId,
            @Nullable String originKind) {}

    /**
     * What is kept when the rows are loaded.
     *
     * @param formNo the form of the load; null — the load begins a form of its own
     */
    public record Finish(
            List<Column> columns,
            @Nullable Integer cut,
            List<Cut> cuts,
            String periodSource,
            boolean periodChosen,
            @Nullable Long formNo,
            List<Above> above) {}

    /** The newest loads first; {@code beforeId} is the last load of the previous page. */
    public List<Load> page(@Nullable Long beforeId, int limit) {
        return jdbc.sql("select " + COLUMNS + " from sbp_loads"
                        + " where (cast(:before as bigint) is null or id < :before) order by id desc limit :limit")
                .param("before", beforeId)
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    public long count() {
        return jdbc.sql("select count(*) from sbp_loads").query(Long.class).single();
    }

    /** Whether some load still reads this file: the storage keeps one file per content, so loads may share it. */
    public boolean fileInUse(UUID fileId) {
        return jdbc.sql("select exists (select 1 from sbp_loads where file_id = :file)")
                .param("file", fileId)
                .query(Boolean.class)
                .single();
    }

    public Optional<Load> find(long id) {
        return jdbc.sql("select " + COLUMNS + " from sbp_loads where id = :id")
                .param("id", id)
                .query(this::map)
                .optional();
    }

    public long insert(NewLoad load, String actor) {
        return jdbc.sql("""
                        insert into sbp_loads (file_id, file_name, file_sha256, file_size, sheets, origin_id,
                            origin_kind, created_by, modified_by)
                        values (:fileId, :fileName, :sha256, :size, cast(:sheets as jsonb), :originId, :originKind,
                            :actor, :actor)
                        returning id
                        """)
                .param("originId", load.originId())
                .param("originKind", load.originKind())
                .param("fileId", load.fileId())
                .param("fileName", load.fileName())
                .param("sha256", load.fileSha256())
                .param("size", load.fileSize())
                .param("sheets", json.write(load.sheets()))
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    /**
     * Sets the sheet and the place of its header; a null header — the header is not set. What the columns hold is
     * forgotten: it was said of another header. With a revision the change is made only from it: 0 — the load has
     * moved on.
     */
    public int place(long id, String sheet, @Nullable Header header, @Nullable Long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set sheet = :sheet, header_top = :top, header_bottom = :bottom, header_left = :left,
                            columns = null, cut = null, period_source = null, modified_at = now(),
                            modified_by = :actor, lock_version = lock_version + 1
                        where id = :id and (cast(:revision as integer) is null or lock_version = :revision)
                        """)
                .param("revision", revision)
                .param("id", id)
                .param("sheet", sheet)
                .param("top", header == null ? null : header.top() + 1)
                .param("bottom", header == null ? null : header.bottom() + 1)
                .param("left", header == null ? null : header.left())
                .param("actor", actor)
                .update();
    }

    /**
     * Keeps what the columns hold and the chosen cut; null columns — back to the guess of the program. With a
     * revision the change is made only from it: 0 — the load has moved on.
     */
    public int markup(
            long id, @Nullable List<Column> columns, @Nullable Integer cut, @Nullable Long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set columns = cast(:columns as jsonb), cut = :cut, modified_at = now(), modified_by = :actor,
                            lock_version = lock_version + 1
                        where id = :id and (cast(:revision as integer) is null or lock_version = :revision)
                        """)
                .param("revision", revision)
                .param("id", id)
                .param("columns", columns == null ? null : json.write(columns))
                .param("cut", cut)
                .param("actor", actor)
                .update();
    }

    /**
     * Keeps what the columns of a loaded load hold after a person changed how reports read them; the rows are not
     * touched. The change is made only from the revision: 0 — the load is a draft or has moved on.
     */
    public int remark(long id, List<Column> columns, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set columns = cast(:columns as jsonb), modified_at = now(), modified_by = :actor,
                            lock_version = lock_version + 1
                        where id = :id and status = 'loaded' and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .param("columns", json.write(columns))
                .param("actor", actor)
                .update();
    }

    /**
     * Keeps where the period of the rows comes from, as a person chose it; null — as the program chooses. The change
     * is made only from the revision: 0 — the load has moved on.
     */
    public int period(long id, @Nullable String source, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set period_source = :source, period_chosen = (status = 'loaded' and :source is not null),
                            modified_at = now(), modified_by = :actor, lock_version = lock_version + 1
                        where id = :id and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .param("source", source)
                .param("actor", actor)
                .update();
    }

    /**
     * The rows are loaded: the columns, the cut and the period are kept as they were at that moment, and the file is
     * let go. 0 — the load is loaded already or is no longer at this revision.
     */
    public int finish(long id, Finish finish, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set status = 'loaded', loaded_at = now(), file_id = null,
                            columns = cast(:columns as jsonb), cut = :cut, cuts = cast(:cuts as jsonb),
                            period_source = :source, period_chosen = :chosen,
                            form_no = coalesce(cast(:formNo as bigint), id), above = cast(:above as jsonb),
                            modified_at = now(), modified_by = :actor, lock_version = lock_version + 1
                        where id = :id and status = 'draft' and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .param("columns", json.write(finish.columns()))
                .param("cut", finish.cut())
                .param("cuts", json.write(finish.cuts()))
                .param("source", finish.periodSource())
                .param("chosen", finish.periodChosen())
                .param("formNo", finish.formNo())
                .param("above", json.write(finish.above()))
                .param("actor", actor)
                .update();
    }

    /** How many loaded loads every form of these has. */
    public java.util.Map<Long, Integer> formSizes(java.util.Collection<Long> formNos) {
        java.util.Map<Long, Integer> sizes = new java.util.HashMap<>();
        if (formNos.isEmpty()) {
            return sizes;
        }
        jdbc.sql("select form_no, count(*) as loads from sbp_loads where form_no in (:forms) group by form_no")
                .param("forms", formNos)
                .query((rs, rowNum) -> sizes.put(rs.getLong("form_no"), rs.getInt("loads")))
                .list();
        return sizes;
    }

    /**
     * Moves the revision of a load on for a change kept outside its row, made from this revision: 0 — the load has
     * moved on.
     */
    public int claim(long id, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .param("actor", actor)
                .update();
    }

    /** Holds a load till the end of the transaction, so that nobody else changes or removes it meanwhile. */
    public void lock(long id) {
        jdbc.sql("select id from sbp_loads where id = :id for update")
                .param("id", id)
                .query(Long.class)
                .optional();
    }

    /** How many files that are not loaded yet are brought to take the place of a load. */
    public int replacing(long id) {
        return jdbc.sql("""
                        select count(*) from sbp_loads
                        where origin_id = :id and origin_kind = :kind and status = 'draft'
                        """)
                .param("id", id)
                .param("kind", ORIGIN_REPLACE)
                .query(Integer.class)
                .single();
    }

    /** The files brought for one load become files brought for another. */
    public int moveOrigin(long from, long to) {
        return jdbc.sql("update sbp_loads set origin_id = :to where origin_id = :from and id <> :to")
                .param("from", from)
                .param("to", to)
                .update();
    }

    public int delete(long id) {
        return jdbc.sql("delete from sbp_loads where id = :id").param("id", id).update();
    }

    private Load map(ResultSet rs, int rowNum) throws SQLException {
        int top = rs.getInt("header_top");
        Header header =
                rs.wasNull() ? null : new Header(top - 1, rs.getInt("header_bottom") - 1, rs.getInt("header_left"));
        String markup = rs.getString("columns");
        int cut = rs.getInt("cut");
        boolean noCut = rs.wasNull();
        String cuts = rs.getString("cuts");
        long formNo = rs.getLong("form_no");
        boolean noForm = rs.wasNull();
        long originId = rs.getLong("origin_id");
        boolean noOrigin = rs.wasNull();
        String above = rs.getString("above");
        java.sql.Timestamp loadedAt = rs.getTimestamp("loaded_at");
        return new Load(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getObject("file_id", UUID.class),
                rs.getString("file_name"),
                rs.getString("file_sha256"),
                rs.getLong("file_size"),
                json.read(rs.getString("sheets"), TEXTS),
                rs.getString("sheet"),
                header,
                rs.getTimestamp("modified_at").toInstant(),
                markup == null ? null : json.read(markup, MARKUP),
                noCut ? null : cut,
                rs.getString("period_source"),
                cuts == null ? null : json.read(cuts, CUTS),
                noForm ? null : formNo,
                noOrigin ? null : originId,
                rs.getString("origin_kind"),
                rs.getBoolean("period_chosen"),
                above == null ? null : json.read(above, ABOVE),
                loadedAt == null ? null : loadedAt.toInstant(),
                rs.getLong("lock_version"));
    }
}
