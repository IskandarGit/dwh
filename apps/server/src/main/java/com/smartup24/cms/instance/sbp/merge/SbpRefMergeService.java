package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.ColumnPlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.RolePlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.Side;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.FileKey;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.LinkColumn;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.LoadColumns;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.Memo;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.Report;
import com.smartup24.cms.instance.sbp.refs.SbpRefErrors;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefService;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import com.smartup24.cms.instance.sbp.reports.SbpReportRepoint;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Makes one reference book of two that list the same things under different codes. A person chooses the pair and
 * the book that stays; the program shows what will happen before anything is changed, and then does it all or
 * nothing: the codes of the book taken away become another kind of code of the rows of the book that stays, its
 * rows without a pair become rows of that book, its columns and roles go over, and everything that pointed at it —
 * columns of other books, columns of loads and of the memory of columns, keys of whole files, saved reports —
 * points at the book that stays. The book taken away goes to the archive with everything it held.
 */
@Service
public class SbpRefMergeService {

    private static final Logger log = LoggerFactory.getLogger(SbpRefMergeService.class);

    /** A pair is offered when at least half of the rows of the smaller book find a pair... */
    private static final double PAIRED_SHARE = 0.5;

    /** ...and nine pairs of ten lead to a row of their own: the books list the same things, not parts and wholes. */
    private static final double ONE_TO_ONE_SHARE = 0.9;

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefRoleRepository roles;
    private final SbpRefMergeRepository store;
    private final SbpRefService books;
    private final SbpLoadColumnsService columns;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpRefMergeService(
            SbpRefRepository refs,
            SbpRefRowRepository rows,
            SbpRefRoleRepository roles,
            SbpRefMergeRepository store,
            SbpRefService books,
            SbpLoadColumnsService columns,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.refs = refs;
        this.rows = rows;
        this.roles = roles;
        this.store = store;
        this.books = books;
        this.columns = columns;
        this.actors = actors;
        this.tx = tx;
    }

    /** What a merge brings when one of the two books stays: how many rows pair, are carried, cannot be carried. */
    public record Direction(long keepId, int paired, int carried, int blocked, int nameDiffs) {}

    /**
     * Two books that seem to list the same things.
     *
     * @param how how their rows are brought together: by a link column or, without one, by name
     * @param byNameOnly the books are alike only by their names: a hint, the rows may not pair at all
     * @param keepA what a merge brings when the first book stays
     * @param keepB what a merge brings when the second book stays
     * @param recommendedKeepId the book that loses nothing when it stays: every row of the other one finds a place
     */
    public record Pair(
            Ref a,
            long aRows,
            Ref b,
            long bRows,
            String how,
            boolean byNameOnly,
            Direction keepA,
            Direction keepB,
            long recommendedKeepId) {}

    /** What points at the book that is taken away and is turned to the book that stays. */
    public record Usage(int loads, int memos, int keys, int reports, List<String> bookColumns) {}

    public record Preview(SbpRefMergePlan plan, Usage usage) {}

    /**
     * @param keepVersion the revision of the kept book the screen read; null — not checked
     * @param absorbVersion the revision of the absorbed book the screen read; null — not checked
     * @param kindName the name of the new kind of code: what the codes of the absorbed book are called
     * @param name the name of the book after the merge; null or blank — the kept book keeps its name
     */
    public record Request(
            long keepId,
            long absorbId,
            @Nullable Integer keepVersion,
            @Nullable Integer absorbVersion,
            @Nullable String kindName,
            @Nullable String name) {}

    public record Result(
            RefView book,
            int paired,
            int carried,
            int columnsAdded,
            int columnsHidden,
            int rolesMoved,
            int rolesMerged,
            Usage usage) {}

    /**
     * The pairs of live books that seem to be one thing in two codings: one points at the other and their rows go
     * one to one, or — as a hint only — their names are made of the same words.
     */
    public List<Pair> pairs() {
        List<Ref> live = refs.live();
        Map<Long, Side> sides = new HashMap<>();
        List<Pair> pairs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Ref a : live) {
            for (Ref b : live) {
                if (a.id() >= b.id() || !(linked(side(a, sides), b.id()) || linked(side(b, sides), a.id()))) {
                    continue;
                }
                Pair pair = pair(side(a, sides), side(b, sides), false);
                Direction best = pair.recommendedKeepId() == a.id() ? pair.keepA() : pair.keepB();
                long smaller = Math.min(pair.aRows(), pair.bRows());
                SbpRefMergePlan plan = pair.recommendedKeepId() == a.id()
                        ? new SbpRefMergePlan(side(a, sides), side(b, sides))
                        : new SbpRefMergePlan(side(b, sides), side(a, sides));
                boolean sameThings = smaller > 0
                        && best.paired() >= smaller * PAIRED_SHARE
                        && plan.keptWithCode() >= best.paired() * ONE_TO_ONE_SHARE;
                if (sameThings && seen.add(a.id() + ":" + b.id())) {
                    pairs.add(pair);
                }
            }
        }
        SbpBooks inMemory = columns.books();
        for (Book book : inMemory.all()) {
            for (Book sibling : inMemory.siblings(book)) {
                long first = Math.min(book.id(), sibling.id());
                long second = Math.max(book.id(), sibling.id());
                Ref a = live.stream()
                        .filter(ref -> ref.id() == first)
                        .findFirst()
                        .orElse(null);
                Ref b = live.stream()
                        .filter(ref -> ref.id() == second)
                        .findFirst()
                        .orElse(null);
                if (a != null && b != null && seen.add(first + ":" + second)) {
                    pairs.add(pair(side(a, sides), side(b, sides), true));
                }
            }
        }
        return pairs;
    }

    /** What the merge of two books would do, with nothing changed. */
    public Preview preview(long keepId, long absorbId) {
        SbpRefMergePlan plan = plan(keepId, absorbId);
        return new Preview(plan, usage(plan, "0", false));
    }

    /** Merges two books, all or nothing. */
    public Result merge(Request request, long userId) {
        Result result = Objects.requireNonNull(tx.execute(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            store.lock(Math.min(request.keepId(), request.absorbId()));
            store.lock(Math.max(request.keepId(), request.absorbId()));
            return merge(request, actor.name());
        }));
        log.info(
                "sbp_ref_merged kept={} absorbed={} paired={} carried={} loads={} reports={}",
                request.keepId(),
                request.absorbId(),
                result.paired(),
                result.carried(),
                result.usage().loads(),
                result.usage().reports());
        return result;
    }

    private Result merge(Request request, String actor) {
        SbpRefMergePlan plan = plan(request.keepId(), request.absorbId());
        Side kept = plan.kept();
        Side absorbed = plan.absorbed();
        boolean moved = (request.keepVersion() != null
                        && request.keepVersion() != kept.ref().lockVersion())
                || (request.absorbVersion() != null
                        && request.absorbVersion() != absorbed.ref().lockVersion());
        if (moved) {
            throw SbpRefErrors.stale();
        }
        if (!plan.possible()) {
            throw ApiException.conflict(
                    ErrorCode.CONFLICT,
                    "error.sbp.merge_blocked",
                    Map.of("n", plan.blocked().size()));
        }
        String kindName = checkedKindName(request.kindName(), plan);
        String name = checkedName(request.name(), kept.ref(), absorbed.ref());
        long keepId = kept.ref().id();
        long absorbId = absorbed.ref().id();

        // The columns of the kept book: its links to the absorbed one give way to the new kind of code.
        int ordinal = 0;
        int hidden = 0;
        for (var column : kept.columns()) {
            ordinal = Math.max(ordinal, column.ordinal());
            Long target = column.targetRefId();
            if (!column.hidden() && column.type() == ColType.REF && target != null && target == absorbId) {
                refs.hideColumn(column.id(), column.ordinal(), actor);
                hidden++;
            }
        }
        String kindKey = Long.toString(refs.insertColumn(
                keepId,
                ++ordinal,
                new ColumnData(null, kindName, ColType.CODE, null, null, List.of(), false, false),
                actor));
        Map<String, String> columnKeys = new LinkedHashMap<>();
        int added = 0;
        Map<String, com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column> theirs = new HashMap<>();
        absorbed.columns().forEach(column -> theirs.put(column.key(), column));
        for (ColumnPlan column : plan.columns()) {
            String target = column.targetKey();
            if (target == null) {
                var source = Objects.requireNonNull(theirs.get(column.sourceKey()));
                ColumnData data = new ColumnData(
                        null,
                        column.name(),
                        source.type(),
                        source.textLen(),
                        source.targetRefId(),
                        source.choices(),
                        false,
                        false);
                target = Long.toString(refs.insertColumn(keepId, ++ordinal, data, actor));
                added++;
            }
            columnKeys.put(column.sourceKey(), target);
        }

        writeRows(plan, kindKey, columnKeys, actor);
        Map<Long, Long> roleIds = moveRoles(plan, actor);
        hidden += turnLinks(plan, actor);
        Usage usage = usage(plan, kindKey, true, roleIds, columnKeys, actor);

        refs.setArchived(absorbId, true, actor);
        if (name != null) {
            store.rename(keepId, name, actor);
        } else {
            store.touch(keepId, actor);
        }
        int merged = (int)
                plan.roles().stream().filter(role -> role.mergedInto() != null).count();
        return new Result(
                books.get(keepId),
                plan.pairs().size(),
                plan.carried().size(),
                added,
                hidden,
                plan.roles().size() - merged,
                merged,
                usage);
    }

    /** The rows of the kept book get the codes of the new kind and what the absorbed rows hold; the rest is carried. */
    private void writeRows(SbpRefMergePlan plan, String kindKey, Map<String, String> columnKeys, String actor) {
        Map<String, Row> absorbedRows = new HashMap<>();
        plan.absorbed().rows().forEach(row -> absorbedRows.put(row.code(), row));
        Map<String, List<String>> kindCodes = plan.kindCodes();
        for (Row row : plan.kept().rows()) {
            List<String> codes = kindCodes.get(row.code());
            if (codes == null) {
                continue;
            }
            Map<String, Object> vals = new LinkedHashMap<>(row.vals());
            vals.put(kindKey, String.join("; ", codes));
            for (String code : codes) {
                copyValues(Objects.requireNonNull(absorbedRows.get(code)), vals, columnKeys);
            }
            store.setVals(row.id(), vals, actor);
        }
        for (Row row : plan.carried()) {
            Map<String, Object> vals = new LinkedHashMap<>();
            vals.put(kindKey, row.code());
            copyValues(row, vals, columnKeys);
            rows.insert(plan.kept().ref().id(), new RowData(row.code(), row.name(), vals), actor);
        }
    }

    /** A value of the absorbed row goes to the cell of the same column of the kept row when that cell is empty. */
    private static void copyValues(Row from, Map<String, Object> vals, Map<String, String> columnKeys) {
        columnKeys.forEach((source, target) -> {
            Object value = from.vals().get(source);
            Object mine = vals.get(target);
            boolean empty = mine == null || String.valueOf(mine).isBlank();
            if (value != null && !String.valueOf(value).isBlank() && empty) {
                vals.put(target, value);
            }
        });
    }

    /** The added roles of the absorbed book go to the kept one; a role named as a role of the kept book becomes it. */
    private Map<Long, Long> moveRoles(SbpRefMergePlan plan, String actor) {
        long keepId = plan.kept().ref().id();
        Map<Long, Long> roleIds = new HashMap<>();
        for (RolePlan role : plan.roles()) {
            Long into = role.mergedInto();
            if (into == null) {
                store.moveRole(role.id(), keepId, actor);
            } else {
                roleIds.put(role.id(), into);
                roles.delete(plan.absorbed().ref().id(), role.id());
            }
        }
        if (!plan.mainRole().equals(plan.kept().ref().mainRole())) {
            roles.setMainRole(keepId, plan.mainRole(), actor);
        }
        if (!plan.kept().ref().rolesOn() && plan.absorbed().ref().rolesOn()) {
            roles.setRolesOn(keepId, true, actor);
        }
        return roleIds;
    }

    /**
     * The link columns of other books that pointed at the absorbed book point at the kept one, with the codes of
     * its rows. A book that then has two shown links to the kept book holding the same thing in every row keeps
     * one of them: the other is hidden, its values stay.
     *
     * @return how many columns were hidden as repeats
     */
    private int turnLinks(SbpRefMergePlan plan, String actor) {
        long keepId = plan.kept().ref().id();
        long absorbId = plan.absorbed().ref().id();
        Map<Long, List<LinkColumn>> turned = new LinkedHashMap<>();
        for (LinkColumn link : store.linksTo(absorbId)) {
            if (link.refId() != keepId && link.refId() != absorbId) {
                turned.computeIfAbsent(link.refId(), id -> new ArrayList<>()).add(link);
            }
        }
        Map<Long, List<LinkColumn>> already = new HashMap<>();
        for (LinkColumn link : store.linksTo(keepId)) {
            if (!link.hidden()) {
                already.computeIfAbsent(link.refId(), id -> new ArrayList<>()).add(link);
            }
        }
        int hidden = 0;
        for (Map.Entry<Long, List<LinkColumn>> book : turned.entrySet()) {
            List<Row> bookRows = rows.all(book.getKey());
            Map<Long, Map<String, Object>> changed = new LinkedHashMap<>();
            for (LinkColumn link : book.getValue()) {
                store.retarget(link.id(), keepId);
                for (Row row : bookRows) {
                    String value = SbpRefMergePlan.text(row, link.key());
                    String after = value.isEmpty() ? null : plan.codeAfter(value);
                    if (after != null && !after.equals(value)) {
                        changed.computeIfAbsent(row.id(), id -> new LinkedHashMap<>(row.vals()))
                                .put(link.key(), after);
                    }
                }
            }
            List<LinkColumn> mine = already.getOrDefault(book.getKey(), List.of());
            for (LinkColumn link : book.getValue()) {
                if (link.hidden() || link.archived() || mine.isEmpty()) {
                    continue;
                }
                LinkColumn first = mine.getFirst();
                if (!sameInEveryRow(bookRows, changed, first.key(), link.key())) {
                    continue;
                }
                for (Row row : bookRows) {
                    Map<String, Object> vals = changed.getOrDefault(row.id(), row.vals());
                    String theirs = text(vals, link.key());
                    if (text(vals, first.key()).isEmpty() && !theirs.isEmpty()) {
                        changed.computeIfAbsent(row.id(), id -> new LinkedHashMap<>(row.vals()))
                                .put(first.key(), theirs);
                    }
                }
                refs.hideColumn(link.id(), link.ordinal(), actor);
                hidden++;
            }
            changed.forEach((rowId, vals) -> store.setVals(rowId, vals, actor));
        }
        return hidden;
    }

    private static boolean sameInEveryRow(
            List<Row> bookRows, Map<Long, Map<String, Object>> changed, String firstKey, String secondKey) {
        for (Row row : bookRows) {
            Map<String, Object> vals = changed.getOrDefault(row.id(), row.vals());
            String first = text(vals, firstKey);
            String second = text(vals, secondKey);
            if (!first.isEmpty() && !second.isEmpty() && !first.equals(second)) {
                return false;
            }
        }
        return true;
    }

    private static String text(Map<String, Object> vals, String key) {
        Object value = vals.get(key);
        return value == null ? "" : String.valueOf(value).strip();
    }

    private Usage usage(SbpRefMergePlan plan, String kindKey, boolean write) {
        Map<Long, Long> roleIds = new HashMap<>();
        plan.roles().forEach(role -> {
            if (role.mergedInto() != null) {
                roleIds.put(role.id(), role.mergedInto());
            }
        });
        Map<String, String> columnKeys = new HashMap<>();
        plan.columns()
                .forEach(column ->
                        columnKeys.put(column.sourceKey(), Objects.requireNonNullElse(column.targetKey(), "0")));
        return usage(plan, kindKey, write, roleIds, columnKeys, "");
    }

    /**
     * Counts — and, with {@code write}, rewrites — everything outside the books that names the absorbed book: the
     * columns of loads and of the memory of columns, the keys of whole files, the saved reports.
     */
    private Usage usage(
            SbpRefMergePlan plan,
            String kindKey,
            boolean write,
            Map<Long, Long> roleIds,
            Map<String, String> columnKeys,
            String actor) {
        long keepId = plan.kept().ref().id();
        long absorbId = plan.absorbed().ref().id();
        // The link columns that tied the two books to each other are gone once the books are one.
        Set<String> goneHops = new HashSet<>();
        if (plan.keptLink() != null) {
            goneHops.add(plan.keptLink().key());
        }
        if (plan.absorbedLink() != null) {
            goneHops.add(plan.absorbedLink().key());
        }
        int loads = 0;
        for (LoadColumns load : store.loads()) {
            List<Column> turned = turned(load.columns(), keepId, absorbId, kindKey, roleIds, columnKeys, goneHops);
            if (turned != null) {
                loads++;
                if (write) {
                    store.saveLoad(load.id(), turned, actor);
                }
            }
        }
        int memos = 0;
        for (Memo memo : store.memos()) {
            List<Column> turned = turned(memo.columns(), keepId, absorbId, kindKey, roleIds, columnKeys, goneHops);
            if (turned != null) {
                memos++;
                if (write) {
                    store.saveMemo(memo.signature(), turned, actor);
                }
            }
        }
        List<FileKey> keys = store.keys(absorbId);
        if (write) {
            for (FileKey key : keys) {
                // Only a key a person set at the kept book stands in the way: one the program once found there
                // is read by nobody and gives its place up.
                if (store.hasKey(key.loadId(), keepId)) {
                    store.dropKey(key.loadId(), absorbId);
                    continue;
                }
                store.dropFoundKey(key.loadId(), keepId);
                String code = key.code();
                String after = code == null ? null : plan.codeAfter(code);
                store.moveKey(key.loadId(), absorbId, keepId, after == null ? code : after);
            }
        }
        SbpReportRepoint.Change change = new SbpReportRepoint.Change(
                absorbId, keepId, roleIds, code -> code == null ? null : plan.codeAfter(code), columnKeys, goneHops);
        int reports = 0;
        for (Report report : store.reports()) {
            Spec turned = SbpReportRepoint.apply(report.spec(), change);
            if (turned != report.spec()) {
                reports++;
                if (write) {
                    store.saveReport(report.id(), turned);
                }
            }
        }
        List<String> bookColumns = new ArrayList<>();
        for (LinkColumn link : store.linksTo(absorbId)) {
            if (!link.hidden() && !link.archived() && link.refId() != keepId && link.refId() != absorbId) {
                bookColumns.add("«" + link.refName() + "» · «" + link.name() + "»");
            }
        }
        return new Usage(loads, memos, keys.size(), reports, bookColumns);
    }

    /**
     * The columns of a load after the merge: a link to the absorbed book points at the kept one by the new kind of
     * code, a role that became another role is named by its new number. Null — the columns name neither.
     */
    static @Nullable List<Column> turned(
            List<Column> columns, long keepId, long absorbId, String kindKey, Map<Long, Long> roleIds) {
        return turned(columns, keepId, absorbId, kindKey, roleIds, Map.of(), Set.of());
    }

    /**
     * The same with the links of the columns further on turned too.
     *
     * @param columnKeys the key of a column of the absorbed book — the key of its column in the kept one
     * @param goneHops the keys of the link columns that tied the two books to each other
     */
    static @Nullable List<Column> turned(
            List<Column> columns,
            long keepId,
            long absorbId,
            String kindKey,
            Map<Long, Long> roleIds,
            Map<String, String> columnKeys,
            Set<String> goneHops) {
        List<Column> out = new ArrayList<>();
        boolean any = false;
        for (Column column : columns) {
            Target target = Target.of(column.role());
            if (target == null) {
                out.add(column);
                continue;
            }
            List<Link> links = turnedLinks(column.links(), keepId, absorbId, roleIds, columnKeys, goneHops);
            long role = roleIds.getOrDefault(target.roleId(), target.roleId());
            boolean ofAbsorbed = target.bookId() == absorbId;
            if (!ofAbsorbed && role == target.roleId()) {
                out.add(links == null ? column : column.linked(column.role(), links));
                any |= links != null;
                continue;
            }
            long book = ofAbsorbed ? keepId : target.bookId();
            String kind = ofAbsorbed ? (SbpColumns.BY_NAME.equals(column.by()) ? null : kindKey) : column.kind();
            Column pointed = column.pointing(SbpColumns.ROLE_REF + book + (role == 0 ? "" : ":" + role), kind);
            out.add(links == null ? pointed : pointed.linked(pointed.role(), links));
            any = true;
        }
        return any ? out : null;
    }

    /**
     * The links of a column further on after the merge: a link that ended at the absorbed book ends at the kept one,
     * a name that became another name is told by its new number, a step through a column of the absorbed book goes
     * through its column in the kept one, and a step from one of the two books to the other is no step any more.
     * A link left with no step — it led from one of the two books to the other — is gone: the column of the file
     * points at that book itself. Null — the links name none of these.
     */
    private static @Nullable List<Link> turnedLinks(
            @Nullable List<Link> links,
            long keepId,
            long absorbId,
            Map<Long, Long> roleIds,
            Map<String, String> columnKeys,
            Set<String> goneHops) {
        if (links == null) {
            return null;
        }
        List<Link> out = new ArrayList<>();
        boolean any = false;
        for (Link link : links) {
            long book = link.bookId() == absorbId ? keepId : link.bookId();
            long role = roleIds.getOrDefault(link.roleId(), link.roleId());
            List<String> hops = new ArrayList<>();
            for (String hop : link.hops()) {
                if (!goneHops.contains(hop)) {
                    hops.add(columnKeys.getOrDefault(hop, hop));
                }
            }
            any |= book != link.bookId() || role != link.roleId() || !hops.equals(link.hops());
            if (!hops.isEmpty()) {
                out.add(new Link(List.copyOf(hops), book, role));
            }
        }
        return any ? out : null;
    }

    private SbpRefMergePlan plan(long keepId, long absorbId) {
        if (keepId == absorbId) {
            throw ApiException.conflict(ErrorCode.CONFLICT, "error.sbp.merge_same");
        }
        return new SbpRefMergePlan(
                side(requireLive(keepId), new HashMap<>()), side(requireLive(absorbId), new HashMap<>()));
    }

    private Ref requireLive(long id) {
        Ref ref = refs.find(id).orElseThrow(SbpRefErrors::refNotFound);
        if (ref.archived()) {
            throw SbpRefErrors.archived();
        }
        return ref;
    }

    private Side side(Ref ref, Map<Long, Side> known) {
        return known.computeIfAbsent(ref.id(), id -> new Side(ref, refs.columns(id), rows.all(id), roles.list(id)));
    }

    private static boolean linked(Side from, long toId) {
        return from.columns().stream().anyMatch(column -> {
            Long target = column.targetRefId();
            return !column.hidden() && column.type() == ColType.REF && target != null && target == toId;
        });
    }

    private static Pair pair(Side a, Side b, boolean byNameOnly) {
        SbpRefMergePlan keepA = new SbpRefMergePlan(a, b);
        SbpRefMergePlan keepB = new SbpRefMergePlan(b, a);
        Direction first = direction(keepA);
        Direction second = direction(keepB);
        int lostA = first.carried() + first.blocked() * 1000;
        int lostB = second.carried() + second.blocked() * 1000;
        boolean keepFirst =
                lostA != lostB ? lostA < lostB : a.rows().size() >= b.rows().size();
        return new Pair(
                a.ref(),
                a.rows().size(),
                b.ref(),
                b.rows().size(),
                keepA.how(),
                byNameOnly,
                first,
                second,
                keepFirst ? a.ref().id() : b.ref().id());
    }

    private static Direction direction(SbpRefMergePlan plan) {
        return new Direction(
                plan.kept().ref().id(),
                plan.pairs().size(),
                plan.carried().size(),
                plan.blocked().size(),
                plan.nameDiffs().size());
    }

    /** The name of the new kind of code: given, not too long and not the name of a column the kept book will show. */
    private static String checkedKindName(@Nullable String asked, SbpRefMergePlan plan) {
        String name = asked == null ? "" : asked.strip();
        if (name.isEmpty()) {
            throw invalid("kindName", "merge_kind_name_required", Map.of());
        }
        if (name.length() > SbpPref.REF_NAME_MAX) {
            throw invalid(
                    "kindName", "col_name_too_long", Map.of("label", "«" + name + "»", "len", SbpPref.REF_NAME_MAX));
        }
        long absorbId = plan.absorbed().ref().id();
        Set<String> taken = new HashSet<>();
        for (var column : plan.kept().columns()) {
            Long target = column.targetRefId();
            boolean givesWay = column.type() == ColType.REF && target != null && target == absorbId;
            if (!column.hidden() && !givesWay) {
                taken.add(column.name().toLowerCase(Locale.ROOT));
            }
        }
        plan.columns().forEach(column -> taken.add(column.name().toLowerCase(Locale.ROOT)));
        if (taken.contains(name.toLowerCase(Locale.ROOT))) {
            throw invalid("kindName", "merge_kind_name_taken", Map.of("name", name));
        }
        return name;
    }

    /** The new name of the kept book, or null when it keeps its own: free among the live books but these two. */
    private @Nullable String checkedName(@Nullable String asked, Ref kept, Ref absorbed) {
        String name = asked == null ? "" : asked.strip();
        if (name.isEmpty() || name.equals(kept.name())) {
            return null;
        }
        if (name.length() > SbpPref.REF_NAME_MAX) {
            throw invalid("name", "ref_name_too_long", Map.of("len", SbpPref.REF_NAME_MAX));
        }
        if (!name.equals(absorbed.name()) && refs.nameTaken(name, kept.id())) {
            throw invalid("name", "ref_name_taken", Map.of("name", name));
        }
        return name;
    }

    private static RuntimeException invalid(String field, String reason, Map<String, ?> params) {
        return SbpRefErrors.refInvalid(List.of(SbpRefErrors.field(field, reason, params)));
    }
}
