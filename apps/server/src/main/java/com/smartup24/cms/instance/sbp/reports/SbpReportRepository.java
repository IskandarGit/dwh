package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.json.JsonColumns;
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

/** Reads and writes the saved reports and the roles they are shared with (migration V250). The service sets the transaction. */
@Repository
public class SbpReportRepository {

    /** The reports a person owns. */
    public static final String OWNER_MINE = "mine";

    /** The reports of other people shared with a role the person holds. */
    public static final String OWNER_SHARED = "shared";

    private static final String COLUMNS = """
            r.id, r.owner_id, u.name as owner_name, r.name, r.spec, r.lock_version, r.modified_at,
            exists (select 1 from sbp_report_roles rr where rr.report_id = r.id) as shared
            """;

    /** A report a person may open: own, or shared with a role the person holds. */
    private static final String VISIBLE = """
            (r.owner_id = :userId or exists (
                select 1 from sbp_report_roles rr
                join md_user_roles ur on ur.role_id = rr.role_id
                join md_roles role on role.id = rr.role_id and role.state = 'A'
                where rr.report_id = r.id and ur.user_id = :userId))
            """;

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpReportRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_reports");
    }

    /**
     * A saved report.
     *
     * @param shared the report is shared with at least one role
     */
    public record Stored(
            long id,
            long ownerId,
            String ownerName,
            String name,
            Spec spec,
            long revision,
            Instant modifiedAt,
            boolean shared) {}

    /** The reports a person may open, the newest first; {@code owner} narrows them to own or to shared ones. */
    public List<Stored> page(long userId, @Nullable String owner, @Nullable Long beforeId, int limit) {
        return jdbc.sql("select " + COLUMNS + " from sbp_reports r join md_users u on u.id = r.owner_id where "
                        + VISIBLE + scope(owner)
                        + " and (cast(:before as bigint) is null or r.id < :before) order by r.id desc limit :limit")
                .param("userId", userId)
                .param("before", beforeId)
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    public long count(long userId, @Nullable String owner) {
        return jdbc.sql("select count(*) from sbp_reports r where " + VISIBLE + scope(owner))
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    private static String scope(@Nullable String owner) {
        if (OWNER_MINE.equals(owner)) {
            return " and r.owner_id = :userId";
        }
        return OWNER_SHARED.equals(owner) ? " and r.owner_id <> :userId" : "";
    }

    /** A report a person may open; empty — there is none, or it is not shared with the person. */
    public Optional<Stored> find(long id, long userId) {
        return jdbc.sql("select " + COLUMNS + " from sbp_reports r join md_users u on u.id = r.owner_id where r.id = :id"
                        + " and " + VISIBLE)
                .param("id", id)
                .param("userId", userId)
                .query(this::map)
                .optional();
    }

    /** The number of the report of an owner with this name, whatever the case of its letters. */
    public Optional<Long> idByName(long ownerId, String name) {
        return jdbc.sql("select id from sbp_reports where owner_id = :ownerId and lower(name) = lower(:name)")
                .param("ownerId", ownerId)
                .param("name", name)
                .query(Long.class)
                .optional();
    }

    public long insert(long ownerId, String name, Spec spec, String actor) {
        return jdbc.sql("""
                        insert into sbp_reports (owner_id, name, spec, created_by, modified_by)
                        values (:ownerId, :name, cast(:spec as jsonb), :actor, :actor)
                        returning id
                        """)
                .param("ownerId", ownerId)
                .param("name", name)
                .param("spec", json.write(spec))
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    public int update(long id, String name, Spec spec, String actor) {
        return jdbc.sql("""
                        update sbp_reports
                        set name = :name, spec = cast(:spec as jsonb), lock_version = lock_version + 1,
                            modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("id", id)
                .param("name", name)
                .param("spec", json.write(spec))
                .param("actor", actor)
                .update();
    }

    /** Moves the revision of a report on, when it still stands at {@code revision}. */
    public int touch(long id, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_reports
                        set lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id and lock_version = :revision
                        """)
                .param("id", id)
                .param("revision", revision)
                .param("actor", actor)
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

    /** Every one of the roles is there and in use. */
    public boolean rolesActive(List<Long> roles) {
        return roles.isEmpty()
                || jdbc.sql("select count(*) from md_roles where id in (:ids) and state = 'A'")
                                .param("ids", roles)
                                .query(Long.class)
                                .single()
                        == roles.size();
    }

    /**
     * A digest of the state of everything reports are counted from: the loaded loads, what the whole file of each
     * belongs to, and the reference books with their columns, rows and roles. Any change gives another digest.
     */
    public String dataStamp() {
        return jdbc.sql("""
                        select md5(concat_ws('|',
                          (select coalesce(string_agg(concat_ws(':', id, modified_at, period_source), ',' order by id), '')
                             from sbp_loads where status = 'loaded'),
                          (select coalesce(string_agg(concat_ws(':', load_id, ref_id, code, declined), ',' order by load_id, ref_id), '')
                             from sbp_load_keys),
                          (select coalesce(string_agg(concat_ws(':', id, name, code_len, main_role, roles_on, modified_at), ',' order by id), '')
                             from sbp_refs where archived_at is null),
                          (select coalesce(string_agg(concat_ws(':', id, ref_id, ordinal, name, col_type, target_ref_id, hidden_at), ',' order by id), '')
                             from sbp_ref_cols),
                          (select coalesce(string_agg(concat_ws(':', id, ref_id, name), ',' order by id), '')
                             from sbp_ref_roles),
                          (select concat_ws(':', count(*), max(modified_at), max(id)) from sbp_ref_rows)))
                        """)
                .query(String.class)
                .single();
    }

    private Stored map(ResultSet rs, int rowNum) throws SQLException {
        return new Stored(
                rs.getLong("id"),
                rs.getLong("owner_id"),
                rs.getString("owner_name"),
                rs.getString("name"),
                SbpReportSpec.clean(json.read(rs.getString("spec"), Spec.class)),
                rs.getLong("lock_version"),
                rs.getTimestamp("modified_at").toInstant(),
                rs.getBoolean("shared"));
    }
}
