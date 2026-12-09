package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Usage;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Rows of a reference book: a page of them with search, adding, changing and removing. */
@Service
public class SbpRefRowService {

    private final SbpRefService books;
    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefRowValidator validator;
    private final SbpRefLabels names;
    private final AuditActorContext actors;

    public SbpRefRowService(
            SbpRefService books,
            SbpRefRepository refs,
            SbpRefRowRepository rows,
            SbpRefRowValidator validator,
            SbpRefLabels names,
            AuditActorContext actors) {
        this.books = books;
        this.refs = refs;
        this.rows = rows;
        this.validator = validator;
        this.names = names;
        this.actors = actors;
    }

    /**
     * A row as the screen shows it.
     *
     * @param label the name lists show the row by: its own, or — when it has none — the one its links and its
     *     suffix give it
     * @param labels for the columns that point at another book: column id -> the name of the row behind the code,
     *     found the same way; a code that is no longer in that book has no entry
     */
    public record RowView(Row row, String label, Map<String, String> labels) {}

    @Transactional(readOnly = true)
    public KeysetPage<RowView> page(long refId, @Nullable String q, @Nullable Integer limit, @Nullable String cursor) {
        books.require(refId);
        int size = SbpPaging.limit(limit);
        String search = q == null || q.isBlank() ? null : q.trim();
        List<Row> found = rows.page(refId, search, SbpPaging.cursor(cursor), size + 1);
        boolean hasMore = found.size() > size;
        List<Row> items = hasMore ? found.subList(0, size) : found;
        String next = hasMore ? Long.toString(items.getLast().id()) : null;
        return KeysetPage.of(withLabels(refId, items), next, hasMore, rows.count(refId, search));
    }

    @Transactional
    public RowView create(long refId, RowDraft draft, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        Ref ref = books.requireLive(refId);
        RowData data = validator.check(ref, refs.columns(refId), draft, null);
        long id;
        try {
            id = rows.insert(refId, data, actor.name());
        } catch (DuplicateKeyException e) {
            throw codeTaken(data.code(), e);
        }
        refs.touch(refId, actor.name());
        return one(refId, id);
    }

    /** Replaces a row from the revision it was read at. */
    @Transactional
    public RowView update(long refId, long rowId, RowDraft draft, long revision, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        Ref ref = books.requireLive(refId);
        Row current = rows.find(refId, rowId).orElseThrow(SbpRefErrors::rowNotFound);
        RowData data = validator.check(ref, refs.columns(refId), draft, current);
        try {
            if (rows.update(refId, rowId, data, revision, actor.name()) == 0) {
                throw Revisions.conflict();
            }
        } catch (DuplicateKeyException e) {
            throw codeTaken(data.code(), e);
        }
        if (!current.code().equals(data.code())) {
            // The code changed: the rows of other books that point at it follow.
            for (Usage u : refs.usedBy(refId)) {
                rows.replaceValue(u.refId(), Long.toString(u.colId()), current.code(), data.code(), actor.name());
            }
        }
        refs.touch(refId, actor.name());
        return one(refId, rowId);
    }

    /** Removes a row; refused while rows of other books point at its code. */
    @Transactional
    public void delete(long refId, long rowId, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        books.requireLive(refId);
        Row current = rows.find(refId, rowId).orElseThrow(SbpRefErrors::rowNotFound);
        List<String> users = new ArrayList<>();
        for (Usage u : refs.usedBy(refId)) {
            long count = rows.countWithValue(u.refId(), Long.toString(u.colId()), current.code());
            if (count > 0) {
                users.add("«" + u.refName() + "» («" + u.colName() + "») — " + count);
            }
        }
        if (!users.isEmpty()) {
            throw SbpRefErrors.rowInUse(Map.of("code", current.code(), "users", String.join(", ", users)));
        }
        rows.delete(refId, rowId);
        refs.touch(refId, actor.name());
    }

    private RowView one(long refId, long rowId) {
        Row row = rows.find(refId, rowId).orElseThrow(SbpRefErrors::rowNotFound);
        return withLabels(refId, List.of(row)).getFirst();
    }

    /** Adds the names of the rows and the names behind the codes of the columns that point at other books. */
    private List<RowView> withLabels(long refId, List<Row> items) {
        Map<String, String> own = names.ofRows(refId, items);
        Map<String, Map<String, String>> namesByColumn = new HashMap<>();
        for (Column c : refs.columns(refId)) {
            if (c.hidden() || c.type() != ColType.REF || c.targetRefId() == null) {
                continue;
            }
            Set<String> codes = new HashSet<>();
            for (Row row : items) {
                Object value = row.vals().get(c.key());
                if (value != null) {
                    codes.add(String.valueOf(value));
                }
            }
            namesByColumn.put(c.key(), names.ofCodes(c.targetRefId(), codes));
        }
        List<RowView> out = new ArrayList<>(items.size());
        for (Row row : items) {
            Map<String, String> labels = new HashMap<>();
            namesByColumn.forEach((key, names) -> {
                Object value = row.vals().get(key);
                if (value != null && names.containsKey(String.valueOf(value))) {
                    labels.put(key, names.get(String.valueOf(value)));
                }
            });
            out.add(new RowView(row, own.getOrDefault(row.code(), row.name()), labels));
        }
        return out;
    }

    private static RuntimeException codeTaken(String code, Exception cause) {
        RuntimeException error =
                SbpRefErrors.rowInvalid(List.of(SbpRefErrors.field("code", "row_code_taken", Map.of("code", code))));
        error.addSuppressed(cause);
        return error;
    }
}
