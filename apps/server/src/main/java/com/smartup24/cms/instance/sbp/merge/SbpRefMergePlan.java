package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * How two reference books that list the same things under different codes become one. One book stays ("kept"),
 * the other is taken into it ("absorbed"): the codes of the absorbed book become another kind of code of the rows
 * of the kept one. The rows are brought together by the link between the books — a column of one that points at
 * the other; when there is no link, by a name that is the only one of its kind in both books. Nothing is dropped
 * silently: an absorbed row that found no pair is carried over as a row of its own, a row that cannot be carried is
 * named and stops the merge, and every difference between two paired rows is counted and listed.
 */
public final class SbpRefMergePlan {

    /** The rows were brought together by a link column. */
    public static final String HOW_LINK = "link";

    /** The books have no link: the rows were brought together by name. */
    public static final String HOW_NAME = "name";

    /** The own code of the kept book is taken by another row. */
    public static final String WHY_CODE_TAKEN = "code_taken";

    /** The code is longer than a code of the kept book may be. */
    public static final String WHY_CODE_TOO_LONG = "code_too_long";

    /** The name is longer than a name of the kept book may be. */
    public static final String WHY_NAME_TOO_LONG = "name_too_long";

    /** Several rows of the kept book point at this row: its code would count in each of them. */
    public static final String WHY_AMBIGUOUS = "ambiguous";

    /** A column of the absorbed book goes on as the column of the kept book it is the same as. */
    public static final String COLUMN_SAME = "same";

    /** A column of the absorbed book the kept one has not: it is added to the kept book. */
    public static final String COLUMN_ADDED = "added";

    /** A book with its columns (hidden ones too), rows and added roles, as the merge reads it. */
    public record Side(Ref ref, List<Column> columns, List<Row> rows, List<Role> roles) {}

    /** A row of the absorbed book in a list of the plan; {@code why} — the reason it cannot be carried. */
    public record RowLine(
            String code, String name, @Nullable String why) {}

    /** Two paired rows whose names differ: the name of the kept row stays. */
    public record NameDiff(String absorbedCode, String absorbedName, String keptCode, String keptName) {}

    /**
     * What becomes of a column of the absorbed book.
     *
     * @param sourceKey the key of the column in the absorbed book
     * @param targetKey the key of the same column of the kept book; null — the column is added
     * @param name the name the column has in the kept book
     * @param diffs in how many paired rows both books hold a value and the values differ: the kept one stays
     */
    public record ColumnPlan(String sourceKey, @Nullable String targetKey, String name, String action, int diffs) {}

    /**
     * What becomes of an added role of the absorbed book.
     *
     * @param mergedInto the role of the kept book with the same name; null — the role moves to the kept book
     */
    public record RolePlan(long id, String name, @Nullable Long mergedInto) {}

    private final Side kept;
    private final Side absorbed;
    private final @Nullable Column absorbedLink;
    private final @Nullable Column keptLink;
    private final String how;

    /** The code of an absorbed row — the code of the row of the kept book it becomes a part of. */
    private final Map<String, String> pairs = new LinkedHashMap<>();

    private final List<Row> carried = new ArrayList<>();
    private final List<RowLine> blocked = new ArrayList<>();
    private final List<NameDiff> nameDiffs = new ArrayList<>();
    private final List<ColumnPlan> columns = new ArrayList<>();
    private final List<RolePlan> roles = new ArrayList<>();
    private final Map<String, Row> keptByCode = new HashMap<>();
    private final Map<String, Row> absorbedByCode = new HashMap<>();

    public SbpRefMergePlan(Side kept, Side absorbed) {
        this.kept = kept;
        this.absorbed = absorbed;
        this.absorbedLink = link(absorbed, kept.ref().id());
        this.keptLink = link(kept, absorbed.ref().id());
        this.how = absorbedLink == null && keptLink == null ? HOW_NAME : HOW_LINK;
        kept.rows().forEach(row -> keptByCode.put(row.code(), row));
        absorbed.rows().forEach(row -> absorbedByCode.put(row.code(), row));
        pair();
        planColumns();
        planRoles();
    }

    public Side kept() {
        return kept;
    }

    public Side absorbed() {
        return absorbed;
    }

    public String how() {
        return how;
    }

    /** The column of the kept book that points at the absorbed one: it gives way to the new kind of code. */
    public @Nullable Column keptLink() {
        return keptLink;
    }

    /** The column of the absorbed book that points at the kept one: the pairs are read from it. */
    public @Nullable Column absorbedLink() {
        return absorbedLink;
    }

    public Map<String, String> pairs() {
        return pairs;
    }

    /** The absorbed rows without a pair: each becomes a row of the kept book under its own code. */
    public List<Row> carried() {
        return carried;
    }

    /** The absorbed rows that can neither be paired nor carried: while there is one, the books are not merged. */
    public List<RowLine> blocked() {
        return blocked;
    }

    public List<NameDiff> nameDiffs() {
        return nameDiffs;
    }

    public List<ColumnPlan> columns() {
        return columns;
    }

    public List<RolePlan> roles() {
        return roles;
    }

    public boolean possible() {
        return blocked.isEmpty();
    }

    /** How many rows of the kept book get a code of the new kind from a pair. */
    public int keptWithCode() {
        return new HashSet<>(pairs.values()).size();
    }

    /** The code a value that named a row of the absorbed book names after the merge; null — the book had no such row. */
    public @Nullable String codeAfter(String absorbedCode) {
        String paired = pairs.get(absorbedCode);
        if (paired != null) {
            return paired;
        }
        return absorbedByCode.containsKey(absorbedCode) && !isBlocked(absorbedCode) ? absorbedCode : null;
    }

    /** The codes of the new kind by the row of the kept book: the codes of the absorbed rows paired with it. */
    public Map<String, List<String>> kindCodes() {
        Map<String, List<String>> codes = new LinkedHashMap<>();
        pairs.forEach((absorbedCode, keptCode) ->
                codes.computeIfAbsent(keptCode, code -> new ArrayList<>()).add(absorbedCode));
        return codes;
    }

    /** The main role of the kept book after the merge: its own, or the one of the absorbed book when it has none. */
    public String mainRole() {
        return kept.ref().mainRole().isBlank()
                ? absorbed.ref().mainRole()
                : kept.ref().mainRole();
    }

    /** The main roles of the two books are named differently: the name of the kept one stays. */
    public boolean mainRolesDiffer() {
        String mine = kept.ref().mainRole().strip();
        String theirs = absorbed.ref().mainRole().strip();
        return !mine.isEmpty() && !theirs.isEmpty() && !mine.equalsIgnoreCase(theirs);
    }

    private boolean isBlocked(String code) {
        return blocked.stream().anyMatch(line -> line.code().equals(code));
    }

    private static @Nullable Column link(Side from, long toId) {
        for (Column column : from.columns()) {
            Long target = column.targetRefId();
            if (!column.hidden() && column.type() == ColType.REF && target != null && target == toId) {
                return column;
            }
        }
        return null;
    }

    private void pair() {
        Map<String, List<Row>> pointing = new HashMap<>();
        if (keptLink != null) {
            for (Row row : kept.rows()) {
                String at = text(row, keptLink.key());
                if (!at.isEmpty()) {
                    pointing.computeIfAbsent(at, code -> new ArrayList<>()).add(row);
                }
            }
        }
        Map<String, List<Row>> keptByName = HOW_NAME.equals(how) ? byName(kept.rows()) : Map.of();
        Map<String, List<Row>> absorbedByName = HOW_NAME.equals(how) ? byName(absorbed.rows()) : Map.of();
        for (Row row : absorbed.rows()) {
            String own = absorbedLink == null ? "" : text(row, absorbedLink.key());
            if (!own.isEmpty() && keptByCode.containsKey(own)) {
                pairs.put(row.code(), own);
                continue;
            }
            List<Row> back = pointing.getOrDefault(row.code(), List.of());
            if (absorbedLink == null && back.size() > 1) {
                blocked.add(new RowLine(row.code(), row.name(), WHY_AMBIGUOUS));
                continue;
            }
            if (back.size() == 1) {
                pairs.put(row.code(), back.getFirst().code());
                continue;
            }
            String name = SbpReportBridge.normName(row.name());
            List<Row> same = name.isEmpty() ? List.of() : keptByName.getOrDefault(name, List.of());
            if (same.size() == 1 && absorbedByName.getOrDefault(name, List.of()).size() == 1) {
                pairs.put(row.code(), same.getFirst().code());
                continue;
            }
            carry(row);
        }
        pairs.forEach((absorbedCode, keptCode) -> {
            Row theirs = absorbedByCode.get(absorbedCode);
            Row mine = keptByCode.get(keptCode);
            if (theirs != null
                    && mine != null
                    && !SbpReportBridge.normName(theirs.name()).equals(SbpReportBridge.normName(mine.name()))) {
                nameDiffs.add(new NameDiff(theirs.code(), theirs.name(), mine.code(), mine.name()));
            }
        });
    }

    private void carry(Row row) {
        if (keptByCode.containsKey(row.code())) {
            blocked.add(new RowLine(row.code(), row.name(), WHY_CODE_TAKEN));
        } else if (row.code().length() > kept.ref().codeLen()) {
            blocked.add(new RowLine(row.code(), row.name(), WHY_CODE_TOO_LONG));
        } else if (row.name().length() > kept.ref().nameLen()) {
            blocked.add(new RowLine(row.code(), row.name(), WHY_NAME_TOO_LONG));
        } else {
            carried.add(row);
        }
    }

    private static Map<String, List<Row>> byName(List<Row> rows) {
        Map<String, List<Row>> byName = new HashMap<>();
        for (Row row : rows) {
            String name = SbpReportBridge.normName(row.name());
            if (!name.isEmpty()) {
                byName.computeIfAbsent(name, key -> new ArrayList<>()).add(row);
            }
        }
        return byName;
    }

    /**
     * A column of the absorbed book is the same as a column of the kept one when both hold the same kind of thing
     * under the same name — for a link, when both point at the same book. Any other column is added to the kept book.
     */
    private void planColumns() {
        Set<String> taken = new HashSet<>();
        List<Column> mine =
                kept.columns().stream().filter(column -> !column.hidden()).toList();
        mine.forEach(column -> taken.add(column.name().toLowerCase(Locale.ROOT)));
        Set<Long> used = new HashSet<>();
        for (Column column : absorbed.columns()) {
            Long target = column.targetRefId();
            if (column.hidden() || (target != null && target == kept.ref().id())) {
                continue;
            }
            Column same = null;
            for (Column other : mine) {
                boolean alike = other.type() == column.type()
                        && (column.type() == ColType.REF
                                ? target != null && target.equals(other.targetRefId())
                                : other.name().equalsIgnoreCase(column.name()));
                if (alike && !used.contains(other.id()) && other != keptLink) {
                    same = other;
                    break;
                }
            }
            if (same != null) {
                used.add(same.id());
                columns.add(new ColumnPlan(column.key(), same.key(), same.name(), COLUMN_SAME, diffs(column, same)));
                continue;
            }
            String name = column.name();
            if (!taken.add(name.toLowerCase(Locale.ROOT))) {
                name = column.name() + " (" + absorbed.ref().name() + ")";
                taken.add(name.toLowerCase(Locale.ROOT));
            }
            columns.add(new ColumnPlan(column.key(), null, name, COLUMN_ADDED, 0));
        }
    }

    private int diffs(Column theirs, Column mine) {
        int diffs = 0;
        for (Map.Entry<String, String> pair : pairs.entrySet()) {
            Row from = absorbedByCode.get(pair.getKey());
            Row to = keptByCode.get(pair.getValue());
            if (from == null || to == null) {
                continue;
            }
            String left = text(from, theirs.key());
            String right = text(to, mine.key());
            if (!left.isEmpty() && !right.isEmpty() && !left.equals(right)) {
                diffs++;
            }
        }
        return diffs;
    }

    private void planRoles() {
        Map<String, Long> mine = new HashMap<>();
        kept.roles().forEach(role -> mine.put(roleKey(role.name()), role.id()));
        for (Role role : absorbed.roles()) {
            roles.add(new RolePlan(role.id(), role.name(), mine.get(roleKey(role.name()))));
        }
    }

    private static String roleKey(String name) {
        return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** The value of a column of a row as a text; empty — the cell is empty. */
    static String text(Row row, String key) {
        Object value = row.vals().get(key);
        return value == null ? "" : String.valueOf(value).strip();
    }
}
