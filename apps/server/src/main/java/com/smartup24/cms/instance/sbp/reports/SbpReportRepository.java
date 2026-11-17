package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormat.Format;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads and writes the saved reports and the roles they are shared with (migration V250); a report keeps what it
 * changes over the format of the organization (migration V254). The service sets the transaction.
 */
@Repository
public class SbpReportRepository {

    /** The reports a person owns. */
    public static final String OWNER_MINE = "mine";

    /** The reports of other people shared with a role the person holds. */
    public static final String OWNER_SHARED = "shared";

    private static final String COLUMNS = """
            r.id, r.owner_id, u.name as owner_name, r.name, r.spec, r.format, r.lock_version, r.modified_at,
            exists (select 1 from sbp_report_roles rr where rr.report_id = r.id) as shared
            """;

    /** A report a person may open: own, or shared with one of the roles the person holds. */
    private static final String VISIBLE = """
            (r.owner_id = :userId or exists (
                select 1 from sbp_report_roles rr where rr.report_id = r.id and rr.role_id in (:roleIds)))
            """;

    /** Stands for "no roles" in a list of roles: no role has this number. */
    private static final long NO_ROLE = -1;

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpReportRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_reports");
    }

    /**
     * A saved report.
     *
     * @param format what the report changes over the format of the organization; empty — nothing
     * @param shared the report is shared with at least one role
     */
    public record Stored(
            long id,
            long ownerId,
            String ownerName,
            String name,
            Spec spec,
            Format format,
            long revision,
            Instant modifiedAt,
            boolean shared) {}

    /**
     * The reports a person may open, the newest first; {@code owner} narrows them to own or to shared ones.
     *
     * @param roleIds the roles in use the person holds
     */
    public List<Stored> page(
            long userId, List<Long> roleIds, @Nullable String owner, @Nullable Long beforeId, int limit) {
        return jdbc.sql("select " + COLUMNS + " from sbp_reports r join md_pub_users u on u.id = r.owner_id where "
                        + VISIBLE + scope(owner)
                        + " and (cast(:before as bigint) is null or r.id < :before) order by r.id desc limit :limit")
                .param("userId", userId)
                .param("roleIds", roles(roleIds))
                .param("before", beforeId)
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    public long count(long userId, List<Long> roleIds, @Nullable String owner) {
        return jdbc.sql("select count(*) from sbp_reports r where " + VISIBLE + scope(owner))
                .param("userId", userId)
                .param("roleIds", roles(roleIds))
                .query(Long.class)
                .single();
    }

    private static List<Long> roles(List<Long> roleIds) {
        return roleIds.isEmpty() ? List.of(NO_ROLE) : roleIds;
    }

    private static String scope(@Nullable String owner) {
        if (OWNER_MINE.equals(owner)) {
            return " and r.owner_id = :userId";
        }
        return OWNER_SHARED.equals(owner) ? " and r.owner_id <> :userId" : "";
    }

    /** A report a person may open; empty — there is none, or it is not shared with the person. */
    public Optional<Stored> find(long id, long userId, List<Long> roleIds) {
        return jdbc.sql("select " + COLUMNS + " from sbp_reports r join md_pub_users u on u.id = r.owner_id"
                        + " where r.id = :id and " + VISIBLE)
                .param("id", id)
                .param("userId", userId)
                .param("roleIds", roles(roleIds))
                .query(this::map)
                .optional();
    }

    /**
     * Saves a report of an owner under a name: a new one, or over the one the owner has under that name whatever
     * the case of its letters. One statement, so two savings at once never meet.
     *
     * @param nameKey the name in lower case: the base lowers Latin letters only, so the service lowers the name
     * @param format what the report changes over the format of the organization; null — nothing
     */
    public long save(long ownerId, String name, String nameKey, Spec spec, @Nullable Format format) {
        return jdbc.sql("""
                        insert into sbp_reports (owner_id, name, name_key, spec, format)
                        values (:ownerId, :name, :nameKey, cast(:spec as jsonb), cast(:format as jsonb))
                        on conflict (owner_id, name_key) do update
                        set name = excluded.name, spec = excluded.spec, format = excluded.format,
                            lock_version = sbp_reports.lock_version + 1, modified_at = now()
                        returning id
                        """)
                .param("ownerId", ownerId)
                .param("name", name)
                .param("nameKey", nameKey)
                .param("spec", json.write(spec))
                .param("format", format == null ? null : json.write(format))
                .query(Long.class)
                .single();
    }

    /** Moves the revision of a report on, when it still stands at {@code revision}. */
    public int touch(long id, long revision) {
        return jdbc.sql("""
                        update sbp_reports
                        set lock_version = lock_version + 1, modified_at = now()
                        where id = :id and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .update();
    }

    public int delete(long id) {
        return jdbc.sql("delete from sbp_reports where id = :id").param("id", id).update();
    }

    /** The roles a report is shared with. */
    public List<Long> roles(long id) {
        return jdbc.sql("select role_id from sbp_report_roles where report_id = :id order by role_id")
                .param("id", id)
                .query(Long.class)
                .list();
    }

    public void replaceRoles(long id, List<Long> roles) {
        jdbc.sql("delete from sbp_report_roles where report_id = :id").param("id", id).update();
        for (long role : roles) {
            jdbc.sql("insert into sbp_report_roles (report_id, role_id) values (:id, :role)")
                    .param("id", id)
                    .param("role", role)
                    .update();
        }
    }

    /**
     * A digest of the state of what the numbers of reports are counted from: the loaded loads, what the whole file
     * of each belongs to, and the reference books with their columns and rows. Any change of these gives another
     * digest. How a book and its roles are named is not here, see {@link #namesStamp()}.
     */
    public String dataStamp() {
        return jdbc.sql("""
                        select md5(concat_ws('|',
                          (select coalesce(string_agg(concat_ws(':', id, modified_at, period_source), ',' order by id), '')
                             from sbp_loads where status = 'loaded'),
                          (select coalesce(string_agg(concat_ws(':', load_id, ref_id, code, declined), ',' order by load_id, ref_id), '')
                             from sbp_load_keys),
                          (select coalesce(string_agg(concat_ws(':', id, code_len, code_pad), ',' order by id), '')
                             from sbp_refs where archived_at is null),
                          (select coalesce(string_agg(concat_ws(':', id, ref_id, ordinal, name, col_type, target_ref_id, hidden_at), ',' order by id), '')
                             from sbp_ref_cols),
                          (select concat_ws(':', count(*), max(modified_at), max(id)) from sbp_ref_rows)))
                        """)
                .query(String.class)
                .single();
    }

    /**
     * A digest of what a book and its roles are called and of whether its roles are on: a change of these alone
     * changes no number of a report, only what its fields and headers are named and which roles it offers.
     */
    public String namesStamp() {
        return jdbc.sql("""
                        select md5(concat_ws('|',
                          (select coalesce(string_agg(concat_ws(':', id, name, main_role, roles_on), ',' order by id), '')
                             from sbp_refs where archived_at is null),
                          (select coalesce(string_agg(concat_ws(':', id, ref_id, name), ',' order by id), '')
                             from sbp_ref_roles)))
                        """)
                .query(String.class)
                .single();
    }

    private Stored map(ResultSet rs, int rowNum) throws SQLException {
        String format = rs.getString("format");
        return new Stored(
                rs.getLong("id"),
                rs.getLong("owner_id"),
                rs.getString("owner_name"),
                rs.getString("name"),
                SbpReportSpec.clean(json.read(rs.getString("spec"), Spec.class)),
                format == null ? Format.EMPTY : SbpReportFormat.clean(json.read(format, Format.class)),
                rs.getLong("lock_version"),
                rs.getTimestamp("modified_at").toInstant(),
                rs.getBoolean("shared"));
    }
}
