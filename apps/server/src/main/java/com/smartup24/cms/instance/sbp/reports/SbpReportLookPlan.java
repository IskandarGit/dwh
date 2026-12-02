package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadType;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Line;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Lays a counted report out: its rows in their order with the labels written once, the decimals of every value and the cells of its header. */
final class SbpReportLookPlan {

    private final SbpReportLook owner;

    SbpReportLookPlan(SbpReportLook owner) {
        this.owner = owner;
    }

    void arrange(List<Line> lines, boolean grouped) {
        Map<String, Line> subs = new HashMap<>();
        for (Line line : lines) {
            if (line.kind().equals(SbpReportBuilder.KIND_SUB)) {
                subs.put(line.key(), line);
            }
        }
        String lastGroup = null;
        List<String> above = null;
        for (Line line : lines) {
            if (line.kind().equals(SbpReportBuilder.KIND_SUB)) {
                continue;
            }
            if (line.kind().equals(SbpReportBuilder.KIND_TOTAL)) {
                owner.rows.add(new Row(
                        SbpReportLook.ROW_GRAND,
                        SbpReportBuilder.TOTAL,
                        List.of(owner.totalWord),
                        List.of(owner.totalWord),
                        false,
                        line.cells()));
                above = null;
                continue;
            }
            List<String> labels = line.labels();
            if (grouped) {
                String group = SbpReportLook.firstPart(line.key());
                if (!group.equals(lastGroup)) {
                    lastGroup = group;
                    Line sub = subs.get(group + SbpReportBuilder.SEP + SbpReportBuilder.SUB);
                    if (sub != null) {
                        List<String> name = List.of(labels.getFirst());
                        owner.rows.add(new Row(
                                SbpReportLook.ROW_GROUP,
                                group,
                                name,
                                name,
                                SbpReportBuilder.missKey(group),
                                sub.cells()));
                        above = null;
                    }
                }
                labels = labels.subList(1, labels.size());
            }
            // A label the row above carries is written once, unless the format repeats it in every row.
            List<String> shown = Boolean.TRUE.equals(owner.format.repeat()) ? labels : once(labels, above);
            owner.rows.add(new Row(
                    grouped ? SbpReportLook.ROW_NESTED : SbpReportLook.ROW_PLAIN,
                    line.key(),
                    labels,
                    shown,
                    line.miss(),
                    line.cells()));
            above = labels;
        }
    }

    /** A label the row above carries is written once: left out here while everything before it repeats too. */
    static List<String> once(List<String> labels, @Nullable List<String> above) {
        List<String> shown = new ArrayList<>(labels.size());
        boolean same = above != null;
        for (int at = 0; at < labels.size(); at++) {
            String label = labels.get(at);
            same = same && above != null && above.get(at).equals(label) && at < labels.size() - 1;
            shown.add(same ? "" : label);
        }
        return shown;
    }

    /**
     * How many decimals a value has. The format says it for the value itself, else for its kind, else — for a
     * number — for the whole report. Where nothing is said: a count is whole; a percent has one decimal, a ratio
     * two; a number has none when every number of the value in the report is whole, else two.
     */
    int decimalsOf(String kind, int vi) {
        Integer own = owner.format.measure(owner.key(vi)).dec();
        if (own != null) {
            return own;
        }
        Integer byKind = owner.format.kind(kind).dec();
        if (byKind != null) {
            return byKind;
        }
        String asked = kind.equals(SbpReportBuilder.KIND_NUMBER) ? owner.format.dec() : null;
        if (SbpReportFormat.DECIMALS_AS_IS.equals(asked)) {
            return SbpReportLook.AS_IS;
        }
        if (asked != null && !asked.equals(SbpReportFormat.DECIMALS_AUTO)) {
            return Integer.parseInt(asked);
        }
        if (kind.equals(SbpReportBuilder.KIND_COUNT)) {
            return 0;
        }
        if (kind.equals(SbpReportBuilder.KIND_PERCENT)) {
            return SbpReportLook.DECIMALS_PERCENT;
        }
        if (kind.equals(SbpReportBuilder.KIND_RATIO)) {
            return SbpReportLook.DECIMALS_FRACTION;
        }
        for (Row row : owner.rows) {
            for (List<@Nullable Double> cell : row.cells()) {
                Double value = cell.get(vi);
                if (value != null && Math.abs(value - Math.rint(value)) >= SbpReportLook.WHOLE) {
                    return SbpReportLook.DECIMALS_FRACTION;
                }
            }
        }
        return 0;
    }

    /**
     * The head: a head for every column of labels; a row for every cut of the columns, where a cut joins the columns
     * under it; the names of the values under them. With no cut on the columns the head is one row.
     */
    void planHead() {
        int headRows = owner.headRows();
        int from = owner.heads.size();
        for (int at = 0; at < owner.heads.size(); at++) {
            owner.head.add(new HeadCell(0, at, 1, headRows, owner.heads.get(at), HeadType.LABEL, at, -1, false));
        }
        for (int cut = 0; cut < owner.colCuts; cut++) {
            int at = 0;
            while (at < owner.cols.size()) {
                Col col = owner.cols.get(at);
                int column = from + at * owner.valueCount;
                if (col.key().equals(SbpReportBuilder.TOTAL)) {
                    if (cut == 0) {
                        owner.head.add(new HeadCell(
                                0,
                                column,
                                owner.valueCount,
                                owner.colCuts,
                                owner.totalWord,
                                HeadType.GROUP,
                                at,
                                -1,
                                false));
                    }
                    at++;
                    continue;
                }
                if (col.sub()) {
                    if (cut == 1) {
                        owner.head.add(new HeadCell(
                                1,
                                column,
                                owner.valueCount,
                                owner.colCuts - 1,
                                owner.totalWord,
                                HeadType.GROUP,
                                at,
                                -1,
                                false));
                    }
                    at++;
                    continue;
                }
                List<String> prefix = owner.colParts.get(at).subList(0, cut + 1);
                int next = at + 1;
                while (next < owner.cols.size() && under(next, cut, prefix)) {
                    next++;
                }
                String text = cut < col.labels().size() ? col.labels().get(cut) : "";
                owner.head.add(new HeadCell(
                        cut,
                        column,
                        (next - at) * owner.valueCount,
                        1,
                        text,
                        HeadType.GROUP,
                        at,
                        -1,
                        cut < owner.colCuts - 1));
                at = next;
            }
        }
        for (int at = 0; at < owner.cols.size(); at++) {
            for (int vi = 0; vi < owner.valueCount; vi++) {
                owner.head.add(new HeadCell(
                        headRows - 1,
                        from + at * owner.valueCount + vi,
                        1,
                        1,
                        owner.names.get(vi),
                        HeadType.VALUE,
                        at,
                        vi,
                        false));
            }
        }
    }

    /** The column stands under the cut that starts with these parts: the total of the first cut — under that cut. */
    boolean under(int at, int cut, List<String> prefix) {
        Col col = owner.cols.get(at);
        if (col.key().equals(SbpReportBuilder.TOTAL)) {
            return false;
        }
        List<String> parts = owner.colParts.get(at);
        if (col.sub()) {
            return cut == 0 && parts.getFirst().equals(prefix.getFirst());
        }
        return parts.size() > cut && parts.subList(0, cut + 1).equals(prefix);
    }
}
