package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roles of a reference book. The first role is the main one: it always exists, its name may be empty and it is never
 * removed. The others a person adds, renames and removes; a name is unique in its book, case and spaces ignored.
 * Adding a role switches the roles of the book on.
 */
@Service
public class SbpRefRoleService {

    /** The id the API uses for the main role. */
    public static final long MAIN_ROLE = 0;

    public static final int NAME_MAX = 60;

    private final SbpRefService books;
    private final SbpRefRoleRepository roles;
    private final AuditActorContext actors;

    public SbpRefRoleService(SbpRefService books, SbpRefRoleRepository roles, AuditActorContext actors) {
        this.books = books;
        this.roles = roles;
        this.actors = actors;
    }

    @Transactional
    public RefView add(long refId, @Nullable String name, long userId) {
        AuditActor actor = actor(userId);
        Ref ref = books.requireLive(refId);
        String clean = checkName(ref, name, -1, true);
        try {
            roles.insert(refId, clean, actor.name());
        } catch (DuplicateKeyException e) {
            throw nameTaken(ref, clean, e);
        }
        if (!ref.rolesOn()) {
            roles.setRolesOn(refId, true, actor.name());
        }
        // A screen that read the book before the role came is told so when it changes the roles.
        roles.touch(refId, actor.name());
        return books.get(refId);
    }

    /**
     * Renames a role; for the main one ({@link #MAIN_ROLE}) an empty name is allowed. The change is made from the
     * revision the book was read at.
     */
    @Transactional
    public RefView rename(long refId, long roleId, @Nullable String name, long revision, long userId) {
        AuditActor actor = actor(userId);
        Ref ref = books.requireLive(refId);
        claim(refId, revision, actor);
        if (roleId == MAIN_ROLE) {
            roles.setMainRole(refId, checkName(ref, name, MAIN_ROLE, false), actor.name());
            return books.get(refId);
        }
        ApiException.requirePresent(roles.find(refId, roleId), SbpRefErrors::roleNotFound);
        String clean = checkName(ref, name, roleId, true);
        try {
            roles.rename(refId, roleId, clean, actor.name());
        } catch (DuplicateKeyException e) {
            throw nameTaken(ref, clean, e);
        }
        return books.get(refId);
    }

    /**
     * Removes an added role. Nothing can hold a role yet: the columns of data files that will point at roles come
     * with the upload wizard, and with them comes the refusal to remove a role in use.
     */
    @Transactional
    public RefView delete(long refId, long roleId, long userId) {
        AuditActor actor = actor(userId);
        books.requireLive(refId);
        if (roleId == MAIN_ROLE) {
            throw SbpRefErrors.roleMainKept();
        }
        if (roles.delete(refId, roleId) == 0) {
            throw SbpRefErrors.roleNotFound();
        }
        roles.touch(refId, actor.name());
        return books.get(refId);
    }

    /** Switches the roles of a book on or off, from the revision the book was read at. */
    @Transactional
    public RefView setRolesOn(long refId, boolean on, long revision, long userId) {
        AuditActor actor = actor(userId);
        books.requireLive(refId);
        claim(refId, revision, actor);
        roles.setRolesOn(refId, on, actor.name());
        return books.get(refId);
    }

    /** Refuses a change made from a revision that is no longer the book's. */
    private void claim(long refId, long revision, AuditActor actor) {
        if (roles.claim(refId, revision, actor.name()) == 0) {
            throw SbpRefErrors.stale();
        }
    }

    private AuditActor actor(long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        return actor;
    }

    /**
     * @param selfId the role being renamed, {@link #MAIN_ROLE} for the main one, -1 for a new role
     * @param required whether an empty name is refused
     */
    private String checkName(Ref ref, @Nullable String name, long selfId, boolean required) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) {
            if (required) {
                throw invalid("role_name_required", Map.of());
            }
            return clean;
        }
        if (clean.length() > NAME_MAX) {
            throw invalid("role_name_too_long", Map.of("len", NAME_MAX));
        }
        String key = key(clean);
        boolean taken = selfId != MAIN_ROLE && key.equals(key(ref.mainRole()));
        for (Role other : roles.list(ref.id())) {
            taken = taken || (other.id() != selfId && key.equals(key(other.name())));
        }
        if (taken) {
            throw nameTaken(ref, clean, null);
        }
        return clean;
    }

    /** Names compare without case, outer spaces and runs of inner spaces. */
    private static String key(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static RuntimeException invalid(String reason, Map<String, ?> params) {
        return SbpRefErrors.roleInvalid(List.of(SbpRefErrors.field("name", reason, params)));
    }

    private static RuntimeException nameTaken(Ref ref, String name, @Nullable Exception cause) {
        RuntimeException error = invalid("role_name_taken", Map.of("name", name, "ref", ref.name()));
        if (cause != null) {
            error.addSuppressed(cause);
        }
        return error;
    }
}
