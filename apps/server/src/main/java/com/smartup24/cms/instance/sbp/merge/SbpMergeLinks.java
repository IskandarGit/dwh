package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** How a link of a file turns when its book is taken into another: the step through the book taken away goes through the book that stays. */
public final class SbpMergeLinks {

    private SbpMergeLinks() {}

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
    static @Nullable List<Link> turnedLinks(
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
}
