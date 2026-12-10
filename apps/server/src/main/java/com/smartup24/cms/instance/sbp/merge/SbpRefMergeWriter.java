package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.ColumnPlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.RolePlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.LinkColumn;
import com.smartup24.cms.instance.sbp.refs.SbpRefComposites;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The writes of a merge into the book that stays: its rows, its roles and the links of its columns. */
final class SbpRefMergeWriter {

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefRoleRepository roles;
    private final SbpRefMergeRepository store;

    SbpRefMergeWriter(
            SbpRefRepository refs, SbpRefRowRepository rows, SbpRefRoleRepository roles, SbpRefMergeRepository store) {
        this.refs = refs;
        this.rows = rows;
        this.roles = roles;
        this.store = store;
    }

    /**
     * The columns of the book that stays after a merge.
     *
     * @param kindKey the key of the column of the new kind of code
     * @param keys the key of every column of the book taken away — the key of the column that holds it now
     * @param added how many columns were added
     * @param hidden how many links to the book taken away were hidden
     */
    record Columns(String kindKey, Map<String, String> keys, int added, int hidden) {}

    /** The columns of the kept book: its links to the absorbed one give way to the new kind of code. */
    Columns writeColumns(SbpRefMergePlan plan, String kindName, String actor) {
        long keepId = plan.kept().ref().id();
        long absorbId = plan.absorbed().ref().id();
        int ordinal = 0;
        int hidden = 0;
        for (var column : plan.kept().columns()) {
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
                ColumnData.plain(null, kindName, ColType.CODE, null, null, List.of(), false, false),
                actor));
        Map<String, String> columnKeys = new LinkedHashMap<>();
        int added = 0;
        Map<String, Column> theirs = new HashMap<>();
        plan.absorbed().columns().forEach(column -> theirs.put(column.key(), column));
        // The composite columns come last: their parts go by the keys of the columns that hold them now.
        for (boolean composite : List.of(false, true)) {
            for (ColumnPlan column : plan.columns()) {
                Column source = Objects.requireNonNull(theirs.get(column.sourceKey()));
                if ((source.type() == ColType.COMPOSITE) != composite) {
                    continue;
                }
                String target = column.targetKey();
                if (target == null) {
                    ColumnData data = carried(column.name(), source, columnKeys);
                    target = Long.toString(refs.insertColumn(keepId, ++ordinal, data, actor));
                    added++;
                }
                columnKeys.put(column.sourceKey(), target);
            }
        }
        return new Columns(kindKey, columnKeys, added, hidden);
    }

    /**
     * A column of the book taken away as the kept book gets it. The parts of a composite column are named by the
     * columns of the kept book that hold them now; one left without a part comes as a plain text column — its
     * values are carried as they stand.
     */
    static ColumnData carried(String name, Column source, Map<String, String> columnKeys) {
        if (source.type() != ColType.COMPOSITE) {
            return ColumnData.plain(
                    null, name, source.type(), source.textLen(), source.targetRefId(), source.choices(), false, false);
        }
        List<String> parts = new ArrayList<>();
        for (String part : source.parts()) {
            boolean builtIn = part.equals(SbpRefComposites.PART_CODE) || part.equals(SbpRefComposites.PART_NAME);
            String now = builtIn ? part : columnKeys.get(part);
            if (now != null && !parts.contains(now)) {
                parts.add(now);
            }
        }
        if (parts.isEmpty()) {
            return ColumnData.plain(null, name, ColType.TEXT, SbpPref.TEXT_LEN_MAX, null, List.of(), false, false);
        }
        return ColumnData.plain(null, name, ColType.COMPOSITE, null, null, List.of(), false, false)
                .withParts(parts);
    }

    /** The rows of the kept book get the codes of the new kind and what the absorbed rows hold; the rest is carried. */
    void writeRows(SbpRefMergePlan plan, String kindKey, Map<String, String> columnKeys, String actor) {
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
    static void copyValues(Row from, Map<String, Object> vals, Map<String, String> columnKeys) {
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
    Map<Long, Long> moveRoles(SbpRefMergePlan plan, String actor) {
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
    int turnLinks(SbpRefMergePlan plan, String actor) {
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

    static boolean sameInEveryRow(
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

    static String text(Map<String, Object> vals, String key) {
        Object value = vals.get(key);
        return value == null ? "" : String.valueOf(value).strip();
    }
}
