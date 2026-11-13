package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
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
            + " header_top, header_bottom, header_left, modified_at, columns, cut";

    private static final TypeReference<List<String>> TEXTS = new TypeReference<>() {};
    private static final TypeReference<List<Column>> MARKUP = new TypeReference<>() {};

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
     */
    public record Load(
            long id,
            String status,
            UUID fileId,
            String fileName,
            String fileSha256,
            long fileSize,
            List<String> sheets,
            @Nullable String sheet,
            @Nullable Header header,
            Instant modifiedAt,
            @Nullable List<Column> columns,
            @Nullable Integer cut) {}

    /** A file as the storage keeps it and the sheets found in it. */
    public record NewLoad(UUID fileId, String fileName, String fileSha256, long fileSize, List<String> sheets) {}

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

    public Optional<Load> find(long id) {
        return jdbc.sql("select " + COLUMNS + " from sbp_loads where id = :id")
                .param("id", id)
                .query(this::map)
                .optional();
    }

    public long insert(NewLoad load, String actor) {
        return jdbc.sql("""
                        insert into sbp_loads (file_id, file_name, file_sha256, file_size, sheets, created_by, modified_by)
                        values (:fileId, :fileName, :sha256, :size, cast(:sheets as jsonb), :actor, :actor)
                        returning id
                        """)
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
     * forgotten: it was said of another header.
     */
    public int place(long id, String sheet, @Nullable Header header, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set sheet = :sheet, header_top = :top, header_bottom = :bottom, header_left = :left,
                            columns = null, cut = null, modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("id", id)
                .param("sheet", sheet)
                .param("top", header == null ? null : header.top() + 1)
                .param("bottom", header == null ? null : header.bottom() + 1)
                .param("left", header == null ? null : header.left())
                .param("actor", actor)
                .update();
    }

    /** Keeps what the columns hold and the chosen cut; null columns — back to the guess of the program. */
    public int markup(long id, @Nullable List<Column> columns, @Nullable Integer cut, String actor) {
        return jdbc.sql("""
                        update sbp_loads
                        set columns = cast(:columns as jsonb), cut = :cut, modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("id", id)
                .param("columns", columns == null ? null : json.write(columns))
                .param("cut", cut)
                .param("actor", actor)
                .update();
    }

    public int delete(long id) {
        return jdbc.sql("delete from sbp_loads where id = :id").param("id", id).update();
    }

    private Load map(ResultSet rs, int rowNum) throws SQLException {
        int top = rs.getInt("header_top");
        Header header = rs.wasNull() ? null : new Header(top - 1, rs.getInt("header_bottom") - 1, rs.getInt("header_left"));
        String markup = rs.getString("columns");
        int cut = rs.getInt("cut");
        boolean noCut = rs.wasNull();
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
                noCut ? null : cut);
    }
}
