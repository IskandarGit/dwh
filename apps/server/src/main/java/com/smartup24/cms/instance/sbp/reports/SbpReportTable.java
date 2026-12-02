package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Hop;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Acc;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.LineHead;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Part;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.RowKey;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Span;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** The table of a counted report: the value of every cell, the rows of a reference book that no file names, the order of the lines and the line of the period. */
final class SbpReportTable {

    private final SbpReportBuilder owner;

    SbpReportTable(SbpReportBuilder owner) {
        this.owner = owner;
    }

    /**
     * The rows of the book of the rows that no file holds: a report asked for every row of the book shows them too,
     * with empty cells — a branch that issued nothing is seen as well as the others. With several cuts on the rows
     * the rows of one book are listed: of the one whose rows tell the row of every other cut by the links of the
     * books (a branch tells its bank), each with the rows it belongs to; the cut nearest to the end of the rows is
     * tried first. A report with the period on its rows, or with cuts no book ties together, gets no rows added.
     */
    void addBookRows(Map<String, RowKey> known) {
        List<String> dks = new ArrayList<>();
        for (Field field : owner.rows) {
            String dim = field.dim();
            if (!SbpReportSpec.T_LEVEL.equals(field.t()) || dim == null || owner.dims.book(dim) == null) {
                return;
            }
            dks.add(dim);
        }
        for (int base = dks.size() - 1; base >= 0; base--) {
            if (addRowsOf(dks, base, known)) {
                return;
            }
        }
    }

    /** Adds the rows of the book of one cut of the rows; false — its rows do not tell the other cuts or a filter. */
    boolean addRowsOf(List<String> dks, int base, Map<String, RowKey> known) {
        Book book = Objects.requireNonNull(owner.dims.book(dks.get(base)));
        List<Book> targets = new ArrayList<>();
        List<List<Hop>> ways = new ArrayList<>();
        for (String dk : dks) {
            Book target = Objects.requireNonNull(owner.dims.book(dk));
            List<Hop> way = owner.dims.way(dks.get(base), dk);
            if (way == null) {
                return false;
            }
            targets.add(target);
            ways.add(way);
        }
        List<Book> filterBooks = new ArrayList<>();
        List<List<Hop>> filterWays = new ArrayList<>();
        List<Set<String>> filterCodes = new ArrayList<>();
        for (Filter filter : owner.filters) {
            String dim = filter.dim();
            Book target = SbpReportSpec.T_LEVEL.equals(filter.t()) && dim != null ? owner.dims.book(dim) : null;
            if (target == null || filter.codesOrNone().isEmpty()) {
                continue;
            }
            List<Hop> way = owner.dims.way(dks.get(base), Objects.requireNonNull(dim));
            if (way == null) {
                return false;
            }
            filterBooks.add(target);
            filterWays.add(way);
            filterCodes.add(new HashSet<>(filter.codesOrNone()));
        }
        for (BookRow row : book.rows()) {
            boolean stays = true;
            for (int at = 0; at < filterBooks.size() && stays; at++) {
                String code = owner.dims.follow(row.code(), filterWays.get(at), filterBooks.get(at));
                stays = code != null && filterCodes.get(at).contains(code);
            }
            List<Part> parts = new ArrayList<>();
            for (int at = 0; at < dks.size() && stays; at++) {
                String dk = dks.get(at);
                Book target = targets.get(at);
                String code = owner.dims.follow(row.code(), ways.get(at), target);
                stays = code != null;
                if (code != null) {
                    parts.add(owner.labelCache
                            .computeIfAbsent(dk, key -> new HashMap<>())
                            .computeIfAbsent(code, key -> owner.signed(dk, target, code)));
                }
            }
            if (stays) {
                String key = keyOf(parts, parts.size());
                known.putIfAbsent(key, new RowKey(key, List.copyOf(parts)));
            }
        }
        return true;
    }

    /** The line under the name of a report: "January–June 2026", and that the report is a running total. */
    String periodLine(Span span, boolean periodShown) {
        String first = span.first();
        String last = span.last();
        String range = first == null || last == null ? "" : rangeText(first, last);
        if (!owner.ytd || !periodShown) {
            return range;
        }
        String running = owner.texts.of("kind.ytd");
        return range.isEmpty() ? running : range + " · " + running;
    }

    String rangeText(String first, String last) {
        String firstYear = first.substring(0, SbpReportBuilder.YEAR_CHARS);
        String lastYear = last.substring(0, SbpReportBuilder.YEAR_CHARS);
        if (first.length() == SbpReportBuilder.YEAR_CHARS) {
            return first.equals(last) ? first : first + "–" + last;
        }
        if (first.charAt(SbpReportBuilder.MONTH_FROM) == 'Q') {
            String from = owner.quarterLabel(
                    "period.quarter", first.charAt(SbpReportBuilder.MONTH_FROM + 1) - '0', Integer.parseInt(firstYear));
            String to = owner.quarterLabel(
                    "period.quarter", last.charAt(SbpReportBuilder.MONTH_FROM + 1) - '0', Integer.parseInt(lastYear));
            return first.equals(last) ? from : from + " – " + to;
        }
        int fromMonth = Integer.parseInt(first.substring(SbpReportBuilder.MONTH_FROM));
        int toMonth = Integer.parseInt(last.substring(SbpReportBuilder.MONTH_FROM));
        if (first.equals(last)) {
            return owner.texts.month(fromMonth) + " " + firstYear;
        }
        if (firstYear.equals(lastYear)) {
            return owner.texts.month(fromMonth) + "–" + owner.texts.monthInside(toMonth) + " " + firstYear;
        }
        return owner.texts.month(fromMonth) + " " + firstYear + " – " + owner.texts.monthInside(toMonth) + " "
                + lastYear;
    }

    String part(@Nullable Integer at, boolean full) {
        if (at == null || at < 0 || at >= owner.values.size()) {
            return "?";
        }
        Value value = owner.values.get(at);
        if (full || SbpReportSpec.T_RATIO.equals(value.t())) {
            return owner.valueName(value);
        }
        return owner.fieldName(value.t(), value.dim(), value.name());
    }

    @Nullable
    Double cellValue(Value value, Acc[] accs, int vi) {
        if (SbpReportSpec.T_MEASURE.equals(value.t())) {
            Acc acc = accs[vi];
            if (acc.cnt == 0) {
                return null;
            }
            String agg = value.aggOr(SbpReportSpec.AGG_SUM);
            if (agg.equals(SbpReportSpec.AGG_UNIQ)) {
                return (double) (acc.set == null ? 0 : acc.set.size());
            }
            if (agg.equals(SbpReportSpec.AGG_COUNT)) {
                return (double) acc.cnt;
            }
            double number = switch (agg) {
                case SbpReportSpec.AGG_AVG -> acc.sum / acc.cnt;
                case SbpReportSpec.AGG_MAX -> acc.max;
                case SbpReportSpec.AGG_MIN -> acc.min;
                default -> acc.sum;
            };
            return Double.isNaN(number) ? null : number / value.divOr1();
        }
        if (SbpReportSpec.T_LEVEL.equals(value.t())) {
            Acc acc = accs[vi];
            if (acc.cnt == 0) {
                // No row of a file is counted here over this cut: the cell holds numbers of files that have no way
                // to the cut (the row "not set"). The count does not apply to them — the cell is empty, as a
                // measure with no number is, not 0.
                return null;
            }
            if (SbpReportSpec.AGG_COUNT.equals(value.agg())) {
                return (double) acc.cnt;
            }
            return (double) (acc.set == null ? 0 : acc.set.size());
        }
        Integer a = value.a();
        Integer b = value.b();
        if (a == null || b == null || a < 0 || b < 0 || a >= owner.values.size() || b >= owner.values.size()) {
            return null;
        }
        Value top = owner.values.get(a);
        Value bottom = owner.values.get(b);
        if (SbpReportSpec.T_RATIO.equals(top.t()) || SbpReportSpec.T_RATIO.equals(bottom.t())) {
            return null;
        }
        Double x = cellValue(top, accs, a);
        Double y = cellValue(bottom, accs, b);
        if (x == null || y == null || y == 0) {
            return null;
        }
        return x / y * (value.percent() ? SbpReportBuilder.PERCENT : 1);
    }

    static List<String> labels(RowKey row) {
        List<String> labels = new ArrayList<>();
        row.parts().forEach(part -> labels.add(part.label()));
        return labels;
    }

    static List<RowKey> sorted(Map<String, RowKey> keys) {
        List<RowKey> list = new ArrayList<>(keys.values());
        list.sort((one, other) -> {
            for (int at = 0; at < one.parts().size(); at++) {
                int order = one.parts()
                        .get(at)
                        .sort()
                        .compareTo(other.parts().get(at).sort());
                if (order == 0) {
                    // Two rows signed alike are still two rows: each keeps its own rows under it.
                    order = one.parts()
                            .get(at)
                            .key()
                            .compareTo(other.parts().get(at).key());
                }
                if (order != 0) {
                    return order;
                }
            }
            return 0;
        });
        return list;
    }

    static String keyOf(List<Part> parts, int count) {
        if (count == 1) {
            return parts.getFirst().key();
        }
        StringBuilder key = new StringBuilder();
        for (int at = 0; at < count; at++) {
            if (at > 0) {
                key.append(SbpReportBuilder.SEP);
            }
            key.append(parts.get(at).key());
        }
        return key.toString();
    }

    /** The heads of the lines of the table: the total first, then every row with the subtotal after its group. */
    List<LineHead> rowHeads(List<RowKey> rowList) {
        boolean subRows = !Boolean.FALSE.equals(owner.spec.subRows());
        List<LineHead> heads = new ArrayList<>();
        List<String> totalLabels = new ArrayList<>();
        for (int at = 0; at < owner.rows.size(); at++) {
            totalLabels.add(at == 0 ? owner.texts.of("total") : "");
        }
        heads.add(new LineHead(SbpReportBuilder.TOTAL, SbpReportBuilder.KIND_TOTAL, totalLabels, false));
        for (int index = 0; index < rowList.size(); index++) {
            RowKey row = rowList.get(index);
            heads.add(new LineHead(row.key(), SbpReportBuilder.KIND_ROW, labels(row), row.miss()));
            if (subRows && owner.rows.size() > 1) {
                RowKey next = index + 1 < rowList.size() ? rowList.get(index + 1) : null;
                Part first = row.parts().getFirst();
                if (next == null || !next.parts().getFirst().key().equals(first.key())) {
                    List<String> subLabels = new ArrayList<>();
                    for (int at = 0; at < row.parts().size(); at++) {
                        subLabels.add(at == 0 ? owner.texts.fill("total_of", Map.of("name", first.label())) : "");
                    }
                    heads.add(new LineHead(
                            first.key() + SbpReportBuilder.SEP + SbpReportBuilder.SUB,
                            SbpReportBuilder.KIND_SUB,
                            subLabels,
                            false));
                }
            }
        }
        return heads;
    }

    /** The columns of the table: every column with the subtotal after its group, the total last. */
    List<Col> columns(List<RowKey> colList) {
        boolean subCols = !Boolean.FALSE.equals(owner.spec.subCols());
        List<Col> colsOut = new ArrayList<>();
        for (int index = 0; index < colList.size(); index++) {
            RowKey col = colList.get(index);
            List<String> colLabels = labels(col);
            colsOut.add(new Col(col.key(), String.join(" · ", colLabels), colLabels, false));
            if (subCols && owner.cols.size() > 1) {
                RowKey next = index + 1 < colList.size() ? colList.get(index + 1) : null;
                Part first = col.parts().getFirst();
                if (next == null || !next.parts().getFirst().key().equals(first.key())) {
                    colsOut.add(new Col(
                            first.key() + SbpReportBuilder.SEP + SbpReportBuilder.SUB,
                            owner.texts.fill("total_of", Map.of("name", first.label())),
                            List.of(first.label()),
                            true));
                }
            }
        }
        colsOut.add(
                new Col(SbpReportBuilder.TOTAL, owner.cols.isEmpty() ? "" : owner.texts.of("total"), List.of(), false));
        return colsOut;
    }

    /** The lines of the table: the value of every cell of every line under every column. */
    List<Line> lines(List<LineHead> heads, List<Col> colsOut, Map<String, Map<String, Acc[]>> counted) {
        List<Line> lines = new ArrayList<>();
        for (LineHead head : heads) {
            Map<String, Acc[]> byCol = counted.get(head.key());
            List<List<@Nullable Double>> cells = new ArrayList<>();
            for (Col col : colsOut) {
                Acc[] accs = byCol == null ? null : byCol.get(col.key());
                List<@Nullable Double> cell = new ArrayList<>();
                for (int vi = 0; vi < owner.values.size(); vi++) {
                    cell.add(accs == null ? null : cellValue(owner.values.get(vi), accs, vi));
                }
                cells.add(cell);
            }
            lines.add(new Line(head.key(), head.kind(), head.labels(), head.miss(), cells));
        }
        return lines;
    }
}
