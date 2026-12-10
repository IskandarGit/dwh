package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RefSummary;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reference books a person defines on the screen: the list, one book with its columns, creating, changing, the
 * archive. A book is never deleted — it goes to the archive; a column is never deleted — it is hidden.
 */
@Service
public class SbpRefService {

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefRoleRepository roles;
    private final SbpRefStructureValidator validator;
    private final SbpRefComposites composites;
    private final AuditActorContext actors;

    public SbpRefService(
            SbpRefRepository refs,
            SbpRefRowRepository rows,
            SbpRefRoleRepository roles,
            SbpRefStructureValidator validator,
            SbpRefComposites composites,
            AuditActorContext actors) {
        this.refs = refs;
        this.rows = rows;
        this.roles = roles;
        this.validator = validator;
        this.composites = composites;
        this.actors = actors;
    }

    /**
     * One book as its screen shows it.
     *
     * @param columnsWithData ids of the columns that hold a value in some row: their kind may not change
     * @param usedBy columns of other books that point at this one: while there are any, it may not be archived
     */
    public record RefView(
            Ref ref,
            List<Column> columns,
            long rowCount,
            Set<Long> columnsWithData,
            List<Usage> usedBy,
            List<Role> roles) {}

    @Transactional(readOnly = true)
    public KeysetPage<RefSummary> page(boolean archived, @Nullable Integer limit, @Nullable String cursor) {
        int size = SbpPaging.limit(limit);
        List<RefSummary> found = refs.page(archived, SbpPaging.cursor(cursor), size + 1);
        boolean hasMore = found.size() > size;
        List<RefSummary> items = hasMore ? found.subList(0, size) : found;
        String next = hasMore ? Long.toString(items.getLast().id()) : null;
        return KeysetPage.of(items, next, hasMore, refs.count(archived));
    }

    @Transactional(readOnly = true)
    public RefView get(long id) {
        return view(require(id));
    }

    @Transactional
    public RefView create(StructureDraft draft, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        StructureData data = validator.check(draft, null, List.of());
        long id;
        try {
            id = refs.insert(data, actor.name());
        } catch (DuplicateKeyException e) {
            throw nameTaken(data.name(), e);
        }
        storeColumns(id, data.columns(), actor.name());
        return view(require(id));
    }

    @Transactional
    public RefView update(long id, int lockVersion, StructureDraft draft, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        refs.lockWrites();
        Ref current = requireLive(id);
        List<Column> columns = refs.columns(id);
        StructureData data = validator.check(draft, current, columns);
        try {
            if (refs.update(id, lockVersion, data, actor.name()) == 0) {
                throw SbpRefErrors.stale();
            }
            hideMissing(columns, data.columns(), actor.name());
            storeColumns(id, data.columns(), actor.name());
        } catch (DuplicateKeyException e) {
            throw nameTaken(data.name(), e);
        }
        // A composite column was added, changed or hidden: the rows are filled anew.
        composites.refreshBook(require(id), columns, actor.name());
        return view(require(id));
    }

    /** Moves a book to the archive; refused while a column of another live book points at it. */
    @Transactional
    public void archive(long id, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        Ref ref = requireLive(id);
        List<Usage> users = refs.usedBy(id);
        if (!users.isEmpty()) {
            String list = users.stream()
                    .map(u -> "«" + u.refName() + "» («" + u.colName() + "»)")
                    .collect(Collectors.joining(", "));
            throw SbpRefErrors.refInUse(Map.of("name", ref.name(), "users", list));
        }
        refs.setArchived(id, true, actor.name());
    }

    /** Returns a book from the archive; refused when a live book has taken its name meanwhile. */
    @Transactional
    public RefView restore(long id, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        refs.lockWrites();
        Ref ref = require(id);
        if (ref.archived()) {
            if (refs.nameTaken(ref.name(), id)) {
                throw nameTaken(ref.name(), null);
            }
            refs.setArchived(id, false, actor.name());
            // While the book was in the archive the names its composite columns read might have changed.
            composites.refreshBook(require(id), refs.columns(id), actor.name());
        }
        return view(require(id));
    }

    Ref require(long id) {
        return refs.find(id).orElseThrow(SbpRefErrors::refNotFound);
    }

    /** A book that may be changed: found and not in the archive. */
    Ref requireLive(long id) {
        Ref ref = require(id);
        if (ref.archived()) {
            throw SbpRefErrors.archived();
        }
        return ref;
    }

    private RefView view(Ref ref) {
        List<Column> columns = refs.columns(ref.id());
        Set<Long> withData = new HashSet<>();
        for (Column c : columns) {
            if (rows.columnHasData(ref.id(), c.key())) {
                withData.add(c.id());
            }
        }
        return new RefView(
                ref, columns, rows.count(ref.id(), null), withData, refs.usedBy(ref.id()), roles.list(ref.id()));
    }

    /** Columns a request left out are hidden, never dropped: their values stay in the rows. */
    private void hideMissing(List<Column> current, List<ColumnData> sent, String actor) {
        Set<Long> kept = sent.stream().map(ColumnData::id).collect(Collectors.toSet());
        int ordinal = sent.size();
        for (Column c : current) {
            if (!kept.contains(c.id())) {
                refs.hideColumn(c.id(), ++ordinal, actor);
            }
        }
    }

    private void storeColumns(long refId, List<ColumnData> columns, String actor) {
        int ordinal = 0;
        // Hidden first: a column hidden in this request frees its name for another one of the same request.
        for (ColumnData c : columns) {
            ordinal++;
            if (c.hidden() && c.id() != null) {
                refs.hideColumn(c.id(), ordinal, actor);
            }
        }
        // The composite columns last: a part that is a new column of the same request has its id by then.
        Map<String, String> ids = new HashMap<>();
        for (boolean composite : List.of(false, true)) {
            ordinal = 0;
            for (ColumnData c : columns) {
                ordinal++;
                if (!c.hidden() && (c.type() == ColType.COMPOSITE) == composite) {
                    storeColumn(refId, ordinal, c, ids, actor);
                }
            }
        }
    }

    /** @param ids the name a request gave a new column -> the id it was stored under */
    private void storeColumn(long refId, int ordinal, ColumnData c, Map<String, String> ids, String actor) {
        ColumnData data = c.withParts(
                c.parts().stream().map(part -> ids.getOrDefault(part, part)).toList());
        if (c.id() == null) {
            long id = refs.insertColumn(refId, ordinal, data, actor);
            if (!c.key().isEmpty()) {
                ids.put(c.key(), Long.toString(id));
            }
        } else {
            refs.updateColumn(c.id(), ordinal, data);
        }
    }

    private static RuntimeException nameTaken(String name, @Nullable Exception cause) {
        RuntimeException error =
                SbpRefErrors.refInvalid(List.of(SbpRefErrors.field("name", "ref_name_taken", Map.of("name", name))));
        if (cause != null) {
            error.addSuppressed(cause);
        }
        return error;
    }
}
