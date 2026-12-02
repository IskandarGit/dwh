package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.core.error.ErrorCode;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Direction;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Pair;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Preview;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Request;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Result;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Usage;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.ColumnPlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.Side;
import com.smartup24.cms.instance.sbp.refs.SbpRefErrors;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefService;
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

    private final SbpRefMergeWriter writer;

    private final SbpRefMergeUsage usages;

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
        this.writer = new SbpRefMergeWriter(refs, rows, roles, store);
        this.usages = new SbpRefMergeUsage(store);
    }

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
        return new Preview(plan, usages.usage(plan, "0", false));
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

        writer.writeRows(plan, kindKey, columnKeys, actor);
        Map<Long, Long> roleIds = writer.moveRoles(plan, actor);
        hidden += writer.turnLinks(plan, actor);
        Usage usage = usages.usage(plan, kindKey, true, roleIds, columnKeys, actor);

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
