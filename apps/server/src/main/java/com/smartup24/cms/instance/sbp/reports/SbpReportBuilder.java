package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Resolved;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Entry;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Acc;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.ExplainPart;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.ExplainRow;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.LineHead;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Part;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.RowKey;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Counts a report: the ribbon of values laid out by the fields of the shelves. Every entry of the ribbon that passes
 * the filters and holds one of the values of the report goes to the cell of its row and its column, and to the
 * totals above them: the grand total, the subtotal of the first cut of the rows, the total of the columns. Totals
 * are counted from the same entries, not from the cells below them. A load that has no way to a cut of the report
 * is not dropped in silence: its numbers stand in the row "not set", and a warning says so.
 */
final class SbpReportBuilder {

    static final String SEP = "\u0001";
    static final String TOTAL = "__total";
    static final String SUB = "__sub";
    static final String KIND_TOTAL = "total";
    static final String KIND_ROW = "row";
    static final String KIND_SUB = "sub";

    /** How many entries of a cell are kept to show what it is made of. */
    static final int MAX_IDS = 300;

    /** The kinds of a value: a number, a count, a ratio in percent, a ratio without percent. */
    static final String KIND_NUMBER = "num";

    static final String KIND_COUNT = "cnt";
    static final String KIND_PERCENT = "pct";
    static final String KIND_RATIO = "ratio";

    static final String ERROR_NO_LOADS = "no_loads";
    static final String ERROR_NO_VALUES = "no_values";
    static final String ERROR_NO_AXES = "no_axes";

    private static final String UNSET_KEY = "__unset";
    private static final String EMPTY_KEY = "__empty";
    private static final String MISSING_KEY = "__missing:";
    private static final String SORT_EMPTY = "￠";
    private static final String SORT_UNSET = "￡";
    private static final String SORT_MISSING = "￰";
    private static final String SORT_NO_PERIOD = "9999";
    private static final String[] QUARTERS = {"I", "II", "III", "IV"};
    private static final int MONTHS_IN_QUARTER = 3;
    static final int YEAR_CHARS = 4;
    static final int MONTH_FROM = 5;
    static final double PERCENT = 100;

    final Snapshot data;
    final Spec spec;
    final SbpReportTexts texts;
    final SbpDims dims;
    final List<Field> rows;
    final List<Field> cols;
    final List<Value> values;
    final List<Filter> filters;
    private final Map<String, Level> levels;
    final String kind;
    final boolean ytd;
    final Map<String, Map<String, Part>> labelCache = new HashMap<>();

    private final SbpReportUses usage;

    private final SbpReportTable table;

    SbpReportBuilder(Snapshot data, Spec spec, SbpReportTexts texts) {
        this.data = data;
        this.spec = spec;
        this.texts = texts;
        this.dims = data.dims();
        this.rows = list(spec.rows());
        this.cols = list(spec.cols());
        this.values = list(spec.values());
        this.filters = list(spec.filters());
        this.levels = spec.levels() == null ? Map.of() : spec.levels();
        String periodKind = spec.periodKind() == null ? SbpReportSpec.KIND_MONTH : spec.periodKind();
        this.ytd = periodKind.equals(SbpReportSpec.KIND_YTD);
        this.kind = ytd ? SbpReportSpec.KIND_MONTH : periodKind;
        this.usage = new SbpReportUses(this);
        this.table = new SbpReportTable(this);
    }

    private static <T> List<T> list(@Nullable List<T> items) {
        return items == null ? List.of() : items;
    }

    /** The cuts the report uses anywhere: on the rows, the columns, in the filters and among the values. */
    Set<String> levelIds() {
        Set<String> ids = new LinkedHashSet<>();
        rows.forEach(field -> addDim(ids, field.t(), field.dim()));
        cols.forEach(field -> addDim(ids, field.t(), field.dim()));
        filters.forEach(filter -> addDim(ids, filter.t(), filter.dim()));
        values.forEach(value -> addDim(ids, value.t(), value.dim()));
        return ids;
    }

    private static void addDim(Set<String> ids, String type, @Nullable String dim) {
        if (SbpReportSpec.T_LEVEL.equals(type) && dim != null) {
            ids.add(dim);
        }
    }

    Result build() {
        SbpLenta lenta = data.lenta();
        if (data.sources().isEmpty()) {
            return Result.failed(ERROR_NO_LOADS);
        }
        if (values.isEmpty()) {
            return Result.failed(ERROR_NO_VALUES);
        }
        if (rows.isEmpty() && cols.isEmpty()) {
            return Result.failed(ERROR_NO_AXES);
        }
        List<Use> uses = usage.uses(lenta);
        usage.greyOtherCuts(uses);
        Map<Long, Use> byLoad = new HashMap<>();
        uses.forEach(use -> byLoad.put(use.source.id(), use));

        SbpReportCounting counting = new SbpReportCounting(this, lenta, byLoad);
        Set<String> monthKeys = ytd ? counting.monthKeys() : Set.of();
        counting.count(monthKeys);
        if (spec.everyRow()) {
            table.addBookRows(counting.rowKeys);
        }

        List<RowKey> rowList = SbpReportTable.sorted(counting.rowKeys);
        List<RowKey> colList = SbpReportTable.sorted(counting.colKeys);
        boolean subRows = !Boolean.FALSE.equals(spec.subRows());
        boolean subCols = !Boolean.FALSE.equals(spec.subCols());

        List<LineHead> heads = new ArrayList<>();
        List<String> totalLabels = new ArrayList<>();
        for (int at = 0; at < rows.size(); at++) {
            totalLabels.add(at == 0 ? texts.of("total") : "");
        }
        heads.add(new LineHead(TOTAL, KIND_TOTAL, totalLabels, false));
        for (int index = 0; index < rowList.size(); index++) {
            RowKey row = rowList.get(index);
            heads.add(new LineHead(row.key(), KIND_ROW, SbpReportTable.labels(row), row.miss()));
            if (subRows && rows.size() > 1) {
                RowKey next = index + 1 < rowList.size() ? rowList.get(index + 1) : null;
                Part first = row.parts().getFirst();
                if (next == null || !next.parts().getFirst().key().equals(first.key())) {
                    List<String> subLabels = new ArrayList<>();
                    for (int at = 0; at < row.parts().size(); at++) {
                        subLabels.add(at == 0 ? texts.fill("total_of", Map.of("name", first.label())) : "");
                    }
                    heads.add(new LineHead(first.key() + SEP + SUB, KIND_SUB, subLabels, false));
                }
            }
        }
        List<Col> colsOut = new ArrayList<>();
        for (int index = 0; index < colList.size(); index++) {
            RowKey col = colList.get(index);
            List<String> colLabels = SbpReportTable.labels(col);
            colsOut.add(new Col(col.key(), String.join(" · ", colLabels), colLabels, false));
            if (subCols && cols.size() > 1) {
                RowKey next = index + 1 < colList.size() ? colList.get(index + 1) : null;
                Part first = col.parts().getFirst();
                if (next == null || !next.parts().getFirst().key().equals(first.key())) {
                    colsOut.add(new Col(
                            first.key() + SEP + SUB,
                            texts.fill("total_of", Map.of("name", first.label())),
                            List.of(first.label()),
                            true));
                }
            }
        }
        colsOut.add(new Col(TOTAL, cols.isEmpty() ? "" : texts.of("total"), List.of(), false));

        List<Line> lines = new ArrayList<>();
        for (LineHead head : heads) {
            Map<String, Acc[]> byCol = counting.cells.get(head.key());
            List<List<@Nullable Double>> cells = new ArrayList<>();
            for (Col col : colsOut) {
                Acc[] accs = byCol == null ? null : byCol.get(col.key());
                List<@Nullable Double> cell = new ArrayList<>();
                for (int vi = 0; vi < values.size(); vi++) {
                    cell.add(accs == null ? null : table.cellValue(values.get(vi), accs, vi));
                }
                cells.add(cell);
            }
            lines.add(new Line(head.key(), head.kind(), head.labels(), head.miss(), cells));
        }

        int used = 0;
        int usedFileRows = 0;
        int loadedFileRows = 0;
        for (Use use : uses) {
            used += use.used;
            usedFileRows += use.usedRows.size();
            loadedFileRows += use.info.rowCount;
        }
        return new Result(
                null,
                uses,
                lines,
                colsOut,
                values.stream().map(this::valueName).toList(),
                values.stream().map(this::shortName).toList(),
                values.stream().map(SbpReportBuilder::kindOf).toList(),
                rows.stream()
                        .map(field -> fieldName(field.t(), field.dim(), null))
                        .toList(),
                counting.span.first(),
                counting.span.last(),
                table.periodLine(counting.span, counting.periodShown()),
                List.of(),
                counting.cells,
                lenta.rows.size(),
                used,
                usedFileRows,
                loadedFileRows,
                usage.warnings(uses));
    }

    /** What a value of a cell is made of; null — the report has no such cell. */
    @Nullable
    List<ExplainPart> explain(Result result, String rowKey, String colKey, int valueIndex) {
        if (!result.ok() || valueIndex < 0 || valueIndex >= values.size()) {
            return null;
        }
        Map<String, Acc[]> byCol = result.cells().get(rowKey);
        Acc[] accs = byCol == null ? null : byCol.get(colKey);
        if (accs == null) {
            return null;
        }
        Value value = values.get(valueIndex);
        List<Integer> parts = new ArrayList<>();
        if (SbpReportSpec.T_RATIO.equals(value.t())) {
            addPart(parts, value.a());
            addPart(parts, value.b());
        } else {
            parts.add(valueIndex);
        }
        List<Entry> entries = data.lenta().rows;
        List<ExplainPart> out = new ArrayList<>();
        for (int part : parts) {
            Acc acc = accs[part];
            List<ExplainRow> listed = new ArrayList<>();
            for (int at = 0; at < acc.kept; at++) {
                Entry entry = entries.get(acc.ids[at]);
                Source source = entry.info.load;
                listed.add(new ExplainRow(
                        source.load().fileName(),
                        source.sheet(),
                        entry.k.n,
                        entry.letter + " " + entry.name,
                        entry.idv == null ? Double.valueOf(entry.value) : null,
                        entry.idv));
            }
            out.add(new ExplainPart(result.values().get(part), acc.n, listed));
        }
        return out;
    }

    private void addPart(List<Integer> parts, @Nullable Integer at) {
        if (at != null && at >= 0 && at < values.size()) {
            parts.add(at);
        }
    }

    /** The name of a field as a person gave it; "?" — its book or its name is no more. */
    String dimName(String dk) {
        return dims.book(dk) == null ? "?" : dims.fieldName(dk);
    }

    String fieldName(String type, @Nullable String dim, @Nullable String name) {
        if (SbpReportSpec.T_PERIOD.equals(type)) {
            return texts.of("field.period");
        }
        if (SbpReportSpec.T_MEASURE.equals(type)) {
            return name == null ? "" : name;
        }
        return dim == null ? "?" : dimName(dim);
    }

    String valueName(Value value) {
        if (SbpReportSpec.T_MEASURE.equals(value.t())) {
            String agg = value.aggOr(SbpReportSpec.AGG_SUM);
            return value.name()
                    + (agg.equals(SbpReportSpec.AGG_SUM) ? "" : ", " + texts.of("agg." + agg))
                    + (value.divOr1() > 1 ? ", " + texts.of("unit.x" + value.divOr1()) : "");
        }
        if (SbpReportSpec.T_LEVEL.equals(value.t())) {
            String prefix = SbpReportSpec.AGG_COUNT.equals(value.agg()) ? "value.rows" : "value.uniq";
            return texts.fill(prefix, Map.of("name", fieldName(value.t(), value.dim(), null)));
        }
        return table.part(value.a(), true) + " / " + table.part(value.b(), true) + (value.percent() ? ", %" : "");
    }

    /** The name of a value as the head of the table shows it: a ratio names its parts without how they count. */
    String shortName(Value value) {
        if (!SbpReportSpec.T_RATIO.equals(value.t())) {
            return valueName(value);
        }
        return table.part(value.a(), false) + " / " + table.part(value.b(), false) + (value.percent() ? ", %" : "");
    }

    /** The key of a cut names what is not set, empty, not in the book or has no period. */
    static boolean missKey(String key) {
        return key.equals(UNSET_KEY)
                || key.equals(EMPTY_KEY)
                || key.equals(SbpLenta.NONE_KEY)
                || key.startsWith(MISSING_KEY);
    }

    /**
     * The kind of a value: a ratio is a percent or a plain ratio; a count over a cut, a count of rows and a count of
     * different values are counts; every other value is a number.
     */
    static String kindOf(Value value) {
        if (SbpReportSpec.T_RATIO.equals(value.t())) {
            return value.percent() ? KIND_PERCENT : KIND_RATIO;
        }
        boolean counted = SbpReportSpec.AGG_COUNT.equals(value.agg()) || SbpReportSpec.AGG_UNIQ.equals(value.agg());
        return SbpReportSpec.T_LEVEL.equals(value.t()) || counted ? KIND_COUNT : KIND_NUMBER;
    }

    /** The file of a load with its sheet and, when the sheet has cuts, its cut. */
    String fileName(Source source) {
        String name = source.load().fileName();
        if (!source.sheet().isEmpty()) {
            name += texts.fill("file.sheet", Map.of("sheet", source.sheet()));
        }
        if (source.cut() != 0) {
            name += texts.fill("file.cut", Map.of("cut", source.cut()));
        }
        return name;
    }

    String dimNames(List<String> dks) {
        List<String> names = new ArrayList<>();
        dks.forEach(dk -> names.add(dimName(dk)));
        return String.join("», «", names);
    }

    /** The key, the sign and the order of a period by the step of the report. */
    Part periodPart(@Nullable Period period, String step) {
        if (period == null) {
            return new Part(SbpLenta.NONE_KEY, texts.of("period.none"), SORT_NO_PERIOD, true);
        }
        int y = period.y();
        int q = period.q() > 0
                ? period.q()
                : period.m() > 0 ? (period.m() + MONTHS_IN_QUARTER - 1) / MONTHS_IN_QUARTER : 0;
        if (step.equals(SbpReportSpec.KIND_YEAR)) {
            return new Part(String.valueOf(y), String.valueOf(y), y + "-00", false);
        }
        if (step.equals(SbpReportSpec.KIND_QUARTER)) {
            return q > 0
                    ? new Part(y + "-Q" + q, quarterLabel("period.quarter", q, y), y + "-" + q, false)
                    : new Part(String.valueOf(y), texts.fill("period.no_quarter", Map.of("y", y)), y + "-0", false);
        }
        if (period.m() == 0) {
            return q > 0
                    ? new Part(
                            y + "-Q" + q,
                            quarterLabel("period.quarter_no_month", q, y),
                            y + "-" + SbpPeriods.pad2(q * MONTHS_IN_QUARTER) + "q",
                            false)
                    : new Part(String.valueOf(y), texts.fill("period.no_month", Map.of("y", y)), y + "-00", false);
        }
        String key = y + "-" + SbpPeriods.pad2(period.m());
        return new Part(key, texts.month(period.m()) + " " + y, key, false);
    }

    String quarterLabel(String key, int quarter, int year) {
        return texts.fill(key, Map.of("q", QUARTERS[quarter - 1], "y", year));
    }

    /** The sign of a running total: "January–March 2026". */
    Part ytdPart(String monthKey) {
        String year = monthKey.substring(0, YEAR_CHARS);
        int month = Integer.parseInt(monthKey.substring(MONTH_FROM));
        String first = texts.month(1);
        String label = month == 1 ? first + " " + year : first + "–" + texts.monthInside(month) + " " + year;
        return new Part(monthKey, label, monthKey, false);
    }

    Part levelPart(String dk, Use use, Entry entry) {
        Path path = use.paths.get(dk);
        Book book = dims.book(dk);
        if (path == null || book == null) {
            return new Part(UNSET_KEY, texts.of("part.unset"), SORT_UNSET, true);
        }
        Resolved resolved = dims.resolve(entry.k, entry.info, path, book);
        if (resolved.empty()) {
            return new Part(EMPTY_KEY, texts.of("part.empty"), SORT_EMPTY, true);
        }
        String missing = resolved.missing();
        if (missing != null) {
            return new Part(
                    MISSING_KEY + missing,
                    texts.fill("part.missing", Map.of("code", missing)),
                    SORT_MISSING + missing,
                    true);
        }
        String code = resolved.code() == null ? "" : resolved.code();
        return labelCache
                .computeIfAbsent(dk, key -> new HashMap<>())
                .computeIfAbsent(code, key -> signed(dk, book, code));
    }

    Part signed(String dk, Book book, String code) {
        Level level = levels.get(dk);
        List<String> labels = level == null ? List.of(SbpReportSpec.LABEL_NAME) : level.labelsOrName();
        boolean merged = level != null && level.merged();
        boolean byCode = level != null && level.byCode() && !merged;
        String label = dims.labelOf(book, code, labels);
        return new Part(
                merged ? SbpReportBridge.normName(label) : code,
                label,
                (byCode ? code : label).toLowerCase(Locale.ROOT),
                false);
    }
}
