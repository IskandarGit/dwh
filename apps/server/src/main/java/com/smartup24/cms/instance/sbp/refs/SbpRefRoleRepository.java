package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes the roles of reference books (migration V241). The service sets the transaction. */
@Repository
public class SbpRefRoleRepository {

    private final JdbcClient jdbc;

    public SbpRefRoleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The roles a person added to the book, in the order they were added. */
    public List<Role> list(long refId) {
        return jdbc.sql("select id, ref_id, name from sbp_ref_roles where ref_id = :refId order by id")
                .param("refId", refId)
                .query((rs, n) -> new Role(rs.getLong("id"), rs.getLong("ref_id"), rs.getString("name")))
                .list();
    }

    public Optional<Role> find(long refId, long roleId) {
        return jdbc.sql("select id, ref_id, name from sbp_ref_roles where ref_id = :refId and id = :id")
                .param("refId", refId)
                .param("id", roleId)
                .query((rs, n) -> new Role(rs.getLong("id"), rs.getLong("ref_id"), rs.getString("name")))
                .optional();
    }

    public long insert(long refId, String name, String actor) {
        return jdbc.sql("""
                        insert into sbp_ref_roles (ref_id, name, created_by, modified_by)
                        values (:refId, :name, :actor, :actor)
                        returning id
                        """)
                .param("refId", refId)
                .param("name", name)
                .param("actor", actor)
                .query(Long.class)
                .single();
    }

    /**
     * Keeps a name unless the book has it already — written a moment ago by somebody else too — and answers with
     * its number either way.
     */
    public long insertOrFind(long refId, String name, String actor) {
        return jdbc.sql("""
                        insert into sbp_ref_roles (ref_id, name, created_by, modified_by)
                        values (:refId, :name, :actor, :actor)
                        on conflict (ref_id, lower(name)) do nothing
                        returning id
                        """)
                .param("refId", refId)
                .param("name", name)
                .param("actor", actor)
                .query(Long.class)
                .optional()
                .orElseGet(() -> jdbc.sql("select id from sbp_ref_roles where ref_id = :refId and lower(name) = lower(:name)")
                        .param("refId", refId)
                        .param("name", name)
                        .query(Long.class)
                        .single());
    }

    public int rename(long refId, long roleId, String name, String actor) {
        return jdbc.sql("""
                        update sbp_ref_roles set name = :name, modified_at = now(), modified_by = :actor
                        where ref_id = :refId and id = :id
                        """)
                .param("name", name)
                .param("actor", actor)
                .param("refId", refId)
                .param("id", roleId)
                .update();
    }

    public int delete(long refId, long roleId) {
        return jdbc.sql("delete from sbp_ref_roles where ref_id = :refId and id = :id")
                .param("refId", refId)
                .param("id", roleId)
                .update();
    }

    /**
     * Moves the revision of a live book on for a change of its roles made from this revision: 0 — the book has moved
     * on.
     */
    public int claim(long refId, long revision, String actor) {
        return jdbc.sql("""
                        update sbp_refs
                        set lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id and lock_version = :revision and archived_at is null
                        """)
                .param("id", refId)
                .param("revision", revision)
                .param("actor", actor)
                .update();
    }

    /** Moves the revision of a book on for a role added to it or removed from it. */
    public void touch(long refId, String actor) {
        jdbc.sql("""
                        update sbp_refs
                        set lock_version = lock_version + 1, modified_at = now(), modified_by = :actor
                        where id = :id
                        """)
                .param("id", refId)
                .param("actor", actor)
                .update();
    }

    /** The name of the main role of the book; an empty text means "no name". */
    public void setMainRole(long refId, String name, String actor) {
        jdbc.sql("update sbp_refs set main_role = :name, modified_at = now(), modified_by = :actor where id = :id")
                .param("name", name)
                .param("actor", actor)
                .param("id", refId)
                .update();
    }

    /** Switches the notion of a role on or off for the book. */
    public void setRolesOn(long refId, boolean on, String actor) {
        jdbc.sql("update sbp_refs set roles_on = :on, modified_at = now(), modified_by = :actor where id = :id")
                .param("on", on)
                .param("actor", actor)
                .param("id", refId)
                .update();
    }
}
