package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RoleDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RolesDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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

    /**
     * Saves the book and its roles together, all or nothing: the settings window of a book has one "Save". The
     * change is made from the revision the book was read at; an added role the request leaves out is removed, one
     * without an id is added.
     */
    @Transactional
    public RefView saveWithBook(long refId, int lockVersion, StructureDraft draft, RolesDraft rolesDraft, long userId) {
        AuditActor actor = actor(userId);
        books.update(refId, lockVersion, draft, userId);
        Ref ref = books.requireLive(refId);
        List<Role> current = roles.list(refId);
        Checked checked = check(ref, current, rolesDraft);
        Set<Long> kept = new HashSet<>();
        for (CheckedRole role : checked.added()) {
            if (role.id() != null) {
                kept.add(role.id());
            }
        }
        for (Role role : current) {
            if (!kept.contains(role.id())) {
                roles.delete(refId, role.id());
            }
        }
        Map<Long, Role> known = new HashMap<>();
        current.forEach(role -> known.put(role.id(), role));
        // A name that is free only after another role of the same request is renamed is refused as taken.
        String stored = "";
        try {
            for (CheckedRole role : checked.added()) {
                Long id = role.id();
                stored = role.name();
                if (id == null) {
                    roles.insert(refId, role.name(), actor.name());
                } else if (!role.name().equals(known.get(id).name())) {
                    roles.rename(refId, id, role.name(), actor.name());
                }
            }
        } catch (DuplicateKeyException e) {
            throw nameTaken(ref, stored, e);
        }
        if (!checked.mainName().equals(ref.mainRole())) {
            roles.setMainRole(refId, checked.mainName(), actor.name());
        }
        if (rolesDraft.on() != ref.rolesOn()) {
            roles.setRolesOn(refId, rolesDraft.on(), actor.name());
        }
        return books.get(refId);
    }

    /** The roles of a request after the check: the name of the main one and the added ones. */
    private record Checked(String mainName, List<CheckedRole> added) {}

    private record CheckedRole(@Nullable Long id, String name) {}

    /** Every name of the request is checked before anything is stored: the refusal names all of them at once. */
    private static Checked check(Ref ref, List<Role> current, RolesDraft draft) {
        List<FieldErrorItem> errors = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        current.forEach(role -> ids.add(role.id()));
        Set<String> keys = new HashSet<>();
        String main = draft.mainName() == null ? "" : draft.mainName().trim();
        if (main.length() > NAME_MAX) {
            errors.add(SbpRefErrors.field("roles.mainName", "role_name_too_long", Map.of("len", NAME_MAX)));
        } else if (!main.isEmpty()) {
            keys.add(key(main));
        }
        List<CheckedRole> added = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int at = 0; at < draft.added().size(); at++) {
            RoleDraft role = draft.added().get(at);
            String field = "roles.added[" + at + "].name";
            String name = role.name() == null ? "" : role.name().trim();
            Long id = role.id();
            if (id != null && (!ids.contains(id) || !seen.add(id))) {
                throw SbpRefErrors.roleNotFound();
            }
            if (name.isEmpty()) {
                errors.add(SbpRefErrors.field(field, "role_name_required", Map.of()));
            } else if (name.length() > NAME_MAX) {
                errors.add(SbpRefErrors.field(field, "role_name_too_long", Map.of("len", NAME_MAX)));
            } else if (!keys.add(key(name))) {
                errors.add(SbpRefErrors.field(field, "role_name_taken", Map.of("name", name, "ref", ref.name())));
            }
            added.add(new CheckedRole(id, name));
        }
        if (!errors.isEmpty()) {
            throw SbpRefErrors.roleInvalid(errors);
        }
        return new Checked(main, added);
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
