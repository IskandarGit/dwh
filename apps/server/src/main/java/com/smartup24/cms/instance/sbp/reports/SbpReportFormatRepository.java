package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads and writes the formats the organization saved and the format in force (migration V254). The service sets
 * the transaction.
 */
@Repository
public class SbpReportFormatRepository {

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpReportFormatRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_report_formats");
    }

    /** A format saved under a name. */
    public record Stored(long id, String name, Format format) {}

    /**
     * The format in force: a format of the program by its id, or a saved one by its number.
     *
     * @param revision the revision of the choice: a new choice names it
     */
    public record Active(@Nullable String preset, @Nullable Long formatId, long revision) {}

    /** The saved formats by their names; no more than {@code limit}. */
    public List<Stored> saved(int limit) {
        return jdbc.sql("select id, name, format from sbp_report_formats order by name_key, id limit :limit")
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    public Optional<Stored> find(long id) {
        return jdbc.sql("select id, name, format from sbp_report_formats where id = :id")
                .param("id", id)
                .query(this::map)
                .optional();
    }

    public long count() {
        return jdbc.sql("select count(*) from sbp_report_formats")
                .query(Long.class)
                .single();
    }

    public boolean has(String nameKey) {
        return jdbc.sql("select exists (select 1 from sbp_report_formats where name_key = :nameKey)")
                .param("nameKey", nameKey)
                .query(Boolean.class)
                .single();
    }

    /**
     * Saves a format under a name: a new one, or over the one saved under that name whatever the case of its
     * letters. One statement, so two savings at once never meet.
     *
     * @param nameKey the name in lower case: the base lowers Latin letters only, so the service lowers the name
     */
    public long save(String name, String nameKey, Format format) {
        return jdbc.sql("""
                        insert into sbp_report_formats (name, name_key, format)
                        values (:name, :nameKey, cast(:format as jsonb))
                        on conflict (name_key) do update
                        set name = excluded.name, format = excluded.format,
                            lock_version = sbp_report_formats.lock_version + 1, modified_at = now()
                        returning id
                        """)
                .param("name", name)
                .param("nameKey", nameKey)
                .param("format", json.write(format))
                .query(Long.class)
                .single();
    }

    /** The format in force; empty — none is chosen yet, the standard one is in force. */
    public Optional<Active> active() {
        return jdbc.sql("select preset, format_id, lock_version from sbp_report_format_active where id = 1")
                .query((rs, rowNum) -> new Active(
                        rs.getString("preset"), rs.getObject("format_id", Long.class), rs.getLong("lock_version")))
                .optional();
    }

    /** Sets the format in force for the first time; nothing is written when one is set already. */
    public int chooseFirst(@Nullable String preset, @Nullable Long formatId) {
        return jdbc.sql("""
                        insert into sbp_report_format_active (id, preset, format_id, lock_version)
                        values (1, :preset, :formatId, 1)
                        on conflict (id) do nothing
                        """)
                .param("preset", preset)
                .param("formatId", formatId)
                .update();
    }

    /** Sets another format in force, when the choice still stands at {@code revision}. */
    public int choose(@Nullable String preset, @Nullable Long formatId, long revision) {
        return jdbc.sql("""
                        update sbp_report_format_active
                        set preset = :preset, format_id = :formatId,
                            lock_version = lock_version + 1, modified_at = now()
                        where id = 1 and lock_version = :revision
                        """)
                .param("preset", preset)
                .param("formatId", formatId)
                .param("revision", revision)
                .update();
    }

    private Stored map(ResultSet rs, int rowNum) throws SQLException {
        return new Stored(
                rs.getLong("id"),
                rs.getString("name"),
                SbpReportFormat.clean(json.read(rs.getString("format"), Format.class)));
    }
}
