package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpDims.Hop;
import com.smartup24.cms.instance.sbp.reports.SbpDims.Path;
import com.smartup24.cms.instance.sbp.reports.SbpDims.Resolved;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Entry;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Info;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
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
    private static final int YEAR_CHARS = 4;
    private static final int MONTH_FROM = 5;
    private static final double PERCENT = 100;

    /** What a value of a cell is counted from. */
    static final class Acc {
        double sum;
        int cnt;
        double min = Double.NaN;
        double max = Double.NaN;
        @Nullable Set<String> set;

        /** A count of rows: the row of a file counted last. */
        @Nullable FileRow row;

        int[] ids = new int[4];
        int kept;
        int n;

        void keep(int index) {
            if (kept >= MAX_IDS) {
                return;
            }
            if (kept == ids.length) {
                ids = Arrays.copyOf(ids, Math.min(MAX_IDS, ids.length * 2));
            }
            ids[kept++] = index;
        }

        Set<String> set() {
            Set<String> known = set;
            if (known == null) {
                known = new HashSet<>();
                set = known;
            }
            return known;
        }
    }

    /** A cut of a row or of a column of the table: how it is told apart, signed and ordered. */
    record Part(String key, String label, String sort, boolean miss) {}

    /**
     * A row of the table.
     *
     * @param kind "total" — the grand total, "row", "sub" — the subtotal of the first cut
     * @param miss a row of what is not set, empty, not in the book or has no period
     * @param cells by the columns of the table, by the values of the report; null — nothing to show
     */
    record Line(String key, String kind, List<String> labels, boolean miss, List<List<@Nullable Double>> cells) {}

    /**
     * A column of the table.
     *
     * @param label the labels of its cuts, through a dot
     * @param labels the labels of its cuts, one for a cut: the total of the first cut has the label of that cut alone,
     *     the total of the columns has none
     * @param sub the total of the first cut of the columns
     */
    record Col(String key, String label, List<String> labels, boolean sub) {}

    /** How a load took part in the report. */
    static final class Use {
        final Source source;
        final Info info;
        final Map<String, Path> paths = new HashMap<>();
        final List<String> reasons = new ArrayList<>();
        final Set<Integer> usedRows = new HashSet<>();
        final Set<Integer> unsetRows = new HashSet<>();
        final Set<Integer> lostRows = new HashSet<>();
        List<String> noPathDims = List.of();
        List<String> noPathFilters = List.of();
        boolean grey;
        int used;
        int skipped;

        Use(Source source, Info info) {
            this.source = source;
            this.info = info;
        }
    }

    /**
     * A counted report.
     *
     * @param error why there is no table: one of the {@code ERROR_*}; null — there is one
     * @param values the names of the values, in full
     * @param shortValues the names of the values as the head of the table shows them
     * @param kinds the kind of every value: one of the {@code KIND_*}
     * @param rowHeads the names of the fields of the rows, one for a field
     * @param firstPeriod the earliest period of the counted entries: "2026-01", else "2026-Q1", else "2026" — by the
     *     finest step the entries have; null — no entry has a period
     * @param lastPeriod the latest one, written the same way
     * @param periodLine the two in words, and that the report is a running total; empty — nothing to say
     * @param pathLines for every cut a file of the report has more than one way to: the cut and the way taken, in
     *     words; they stand under the name of the report, for the same field counts other rows by another way
     * @param cells what every cell is counted from: by the key of the row, by the key of the column
     */
    record Result(
            @Nullable String error,
            List<Use> sources,
            List<Line> lines,
            List<Col> cols,
            List<String> values,
            List<String> shortValues,
            List<String> kinds,
            List<String> rowHeads,
            @Nullable String firstPeriod,
            @Nullable String lastPeriod,
            String periodLine,
            List<String> pathLines,
            Map<String, Map<String, Acc[]>> cells,
            int lentaRows,
            int used,
            int usedFileRows,
            int loadedFileRows,
            List<String> warnings) {

        boolean ok() {
            return error == null;
        }

        static Result failed(String error) {
            List<String> none = List.of();
            return new Result(
                    error, List.of(), List.of(), List.of(), none, none, none, none, null, null, "", none, Map.of(), 0, 0, 0,
                    0, none);
        }
    }

    /** An entry of the ribbon a value of a cell is counted from. */
    record ExplainRow(String file, String sheet, int rowNo, String col, @Nullable Double value, @Nullable String text) {}

    /** What a value of a cell is made of: {@code n} entries, the first of them listed. */
    record ExplainPart(String name, int n, List<ExplainRow> rows) {}

    private final Snapshot data;
    private final Spec spec;
    private final SbpReportTexts texts;
    private final SbpDims dims;
    private final List<Field> rows;
    private final List<Field> cols;
    private final List<Value> values;
    private final List<Filter> filters;
    private final Map<String, Level> levels;
    private final String kind;
    private final boolean ytd;
    private final Map<String, Map<String, Part>> labelCache = new HashMap<>();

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
        List<Use> uses = uses(lenta);
        greyOtherCuts(uses);
        Map<Long, Use> byLoad = new HashMap<>();
        uses.forEach(use -> byLoad.put(use.source.id(), use));

        Counting counting = new Counting(lenta, byLoad);
        Set<String> monthKeys = ytd ? counting.monthKeys() : Set.of();
        counting.count(monthKeys);
        if (spec.everyRow()) {
            addBookRows(counting.rowKeys);
        }

        List<RowKey> rowList = sorted(counting.rowKeys);
        List<RowKey> colList = sorted(counting.colKeys);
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
            heads.add(new LineHead(row.key, KIND_ROW, labels(row), row.miss()));
            if (subRows && rows.size() > 1) {
                RowKey next = index + 1 < rowList.size() ? rowList.get(index + 1) : null;
                Part first = row.parts.getFirst();
                if (next == null || !next.parts.getFirst().key().equals(first.key())) {
                    List<String> subLabels = new ArrayList<>();
                    for (int at = 0; at < row.parts.size(); at++) {
                        subLabels.add(at == 0 ? texts.fill("total_of", Map.of("name", first.label())) : "");
                    }
                    heads.add(new LineHead(first.key() + SEP + SUB, KIND_SUB, subLabels, false));
                }
            }
        }
        List<Col> colsOut = new ArrayList<>();
        for (int index = 0; index < colList.size(); index++) {
            RowKey col = colList.get(index);
            List<String> colLabels = labels(col);
            colsOut.add(new Col(col.key, String.join(" · ", colLabels), colLabels, false));
            if (subCols && cols.size() > 1) {
                RowKey next = index + 1 < colList.size() ? colList.get(index + 1) : null;
                Part first = col.parts.getFirst();
                if (next == null || !next.parts.getFirst().key().equals(first.key())) {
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
                    cell.add(accs == null ? null : cellValue(values.get(vi), accs, vi));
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
                rows.stream().map(field -> fieldName(field.t(), field.dim(), null)).toList(),
                counting.span.first(),
                counting.span.last(),
                periodLine(counting.span, counting.periodShown()),
                pathLines(uses),
                counting.cells,
                lenta.rows.size(),
                used,
                usedFileRows,
                loadedFileRows,
                warnings(uses));
    }

    /**
     * The rows of the book of the rows that no file holds: a report asked for every row of the book shows them too,
     * with empty cells — a branch that issued nothing is seen as well as the others. With several cuts on the rows
     * the rows of one book are listed: of the one whose rows tell the row of every other cut by the links of the
     * books (a branch tells its bank), each with the rows it belongs to; the cut nearest to the end of the rows is
     * tried first. A report with the period on its rows, or with cuts no book ties together, gets no rows added.
     */
    private void addBookRows(Map<String, RowKey> known) {
        List<String> dks = new ArrayList<>();
        for (Field field : rows) {
            String dim = field.dim();
            if (!SbpReportSpec.T_LEVEL.equals(field.t()) || dim == null || dims.book(dim) == null) {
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
    private boolean addRowsOf(List<String> dks, int base, Map<String, RowKey> known) {
        Book book = Objects.requireNonNull(dims.book(dks.get(base)));
        List<Book> targets = new ArrayList<>();
        List<List<Hop>> ways = new ArrayList<>();
        for (String dk : dks) {
            Book target = Objects.requireNonNull(dims.book(dk));
            List<Hop> way = dims.way(book, target.id());
            if (way == null) {
                return false;
            }
            targets.add(target);
            ways.add(way);
        }
        List<Book> filterBooks = new ArrayList<>();
        List<List<Hop>> filterWays = new ArrayList<>();
        List<Set<String>> filterCodes = new ArrayList<>();
        for (Filter filter : filters) {
            String dim = filter.dim();
            Book target = SbpReportSpec.T_LEVEL.equals(filter.t()) && dim != null ? dims.book(dim) : null;
            if (target == null || filter.codesOrNone().isEmpty()) {
                continue;
            }
            List<Hop> way = dims.way(book, target.id());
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
                String code = dims.follow(row.code(), filterWays.get(at), filterBooks.get(at));
                stays = code != null && filterCodes.get(at).contains(code);
            }
            List<Part> parts = new ArrayList<>();
            for (int at = 0; at < dks.size() && stays; at++) {
                String dk = dks.get(at);
                Book target = targets.get(at);
                String code = dims.follow(row.code(), ways.get(at), target);
                stays = code != null;
                if (code != null) {
                    parts.add(labelCache
                            .computeIfAbsent(dk, key -> new HashMap<>())
                            .computeIfAbsent(code, key -> signed(dk, target, code)));
                }
            }
            if (stays) {
                String key = keyOf(parts, parts.size());
                known.putIfAbsent(key, new RowKey(key, List.copyOf(parts)));
            }
        }
        return true;
    }

    /** What a value of a cell is made of; null — the report has no such cell. */
    @Nullable List<ExplainPart> explain(Result result, String rowKey, String colKey, int valueIndex) {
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

    /** The name of a cut: the book and, when the role has a name, the role. */
    String dimName(String dk) {
        if (dims.book(dk) == null) {
            return "?";
        }
        String role = dims.roleName(dk);
        return dims.bookName(dk) + (role.isEmpty() ? "" : " · " + role);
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
        return part(value.a(), true) + " / " + part(value.b(), true) + (value.percent() ? ", %" : "");
    }

    /** The name of a value as the head of the table shows it: a ratio names its parts without how they count. */
    String shortName(Value value) {
        if (!SbpReportSpec.T_RATIO.equals(value.t())) {
            return valueName(value);
        }
        return part(value.a(), false) + " / " + part(value.b(), false) + (value.percent() ? ", %" : "");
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

    /**
     * The periods of the counted entries, from the earliest to the latest, by the finest step they have: months when
     * any entry names a month (an entry of a whole quarter or year neither narrows nor widens them), else quarters,
     * else years.
     */
    static final class Span {
        private static final int GRAINS = 3;
        private final @Nullable String[] first = new String[GRAINS];
        private final @Nullable String[] last = new String[GRAINS];

        void take(@Nullable Period period) {
            if (period == null) {
                return;
            }
            int grain = period.m() > 0 ? 0 : period.q() > 0 ? 1 : 2;
            String key = period.key();
            String low = first[grain];
            String high = last[grain];
            if (low == null || key.compareTo(low) < 0) {
                first[grain] = key;
            }
            if (high == null || key.compareTo(high) > 0) {
                last[grain] = key;
            }
        }

        @Nullable String first() {
            return finest(first);
        }

        @Nullable String last() {
            return finest(last);
        }

        private static @Nullable String finest(@Nullable String[] keys) {
            for (String key : keys) {
                if (key != null) {
                    return key;
                }
            }
            return null;
        }
    }

    /** The line under the name of a report: "January–June 2026", and that the report is a running total. */
    private String periodLine(Span span, boolean periodShown) {
        String first = span.first();
        String last = span.last();
        String range = first == null || last == null ? "" : rangeText(first, last);
        if (!ytd || !periodShown) {
            return range;
        }
        String running = texts.of("kind.ytd");
        return range.isEmpty() ? running : range + " · " + running;
    }

    private String rangeText(String first, String last) {
        String firstYear = first.substring(0, YEAR_CHARS);
        String lastYear = last.substring(0, YEAR_CHARS);
        if (first.length() == YEAR_CHARS) {
            return first.equals(last) ? first : first + "–" + last;
        }
        if (first.charAt(MONTH_FROM) == 'Q') {
            String from = quarterLabel("period.quarter", first.charAt(MONTH_FROM + 1) - '0', Integer.parseInt(firstYear));
            String to = quarterLabel("period.quarter", last.charAt(MONTH_FROM + 1) - '0', Integer.parseInt(lastYear));
            return first.equals(last) ? from : from + " – " + to;
        }
        int fromMonth = Integer.parseInt(first.substring(MONTH_FROM));
        int toMonth = Integer.parseInt(last.substring(MONTH_FROM));
        if (first.equals(last)) {
            return texts.month(fromMonth) + " " + firstYear;
        }
        if (firstYear.equals(lastYear)) {
            return texts.month(fromMonth) + "–" + texts.monthInside(toMonth) + " " + firstYear;
        }
        return texts.month(fromMonth) + " " + firstYear + " – " + texts.monthInside(toMonth) + " " + lastYear;
    }

    private String part(@Nullable Integer at, boolean full) {
        if (at == null || at < 0 || at >= values.size()) {
            return "?";
        }
        Value value = values.get(at);
        if (full || SbpReportSpec.T_RATIO.equals(value.t())) {
            return valueName(value);
        }
        return fieldName(value.t(), value.dim(), value.name());
    }

    private @Nullable Double cellValue(Value value, Acc[] accs, int vi) {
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
            double number =
                    switch (agg) {
                        case SbpReportSpec.AGG_AVG -> acc.sum / acc.cnt;
                        case SbpReportSpec.AGG_MAX -> acc.max;
                        case SbpReportSpec.AGG_MIN -> acc.min;
                        default -> acc.sum;
                    };
            return Double.isNaN(number) ? null : number / value.divOr1();
        }
        if (SbpReportSpec.T_LEVEL.equals(value.t())) {
            Acc acc = accs[vi];
            if (SbpReportSpec.AGG_COUNT.equals(value.agg())) {
                return (double) acc.cnt;
            }
            return (double) (acc.set == null ? 0 : acc.set.size());
        }
        Integer a = value.a();
        Integer b = value.b();
        if (a == null || b == null || a < 0 || b < 0 || a >= values.size() || b >= values.size()) {
            return null;
        }
        Value top = values.get(a);
        Value bottom = values.get(b);
        if (SbpReportSpec.T_RATIO.equals(top.t()) || SbpReportSpec.T_RATIO.equals(bottom.t())) {
            return null;
        }
        Double x = cellValue(top, accs, a);
        Double y = cellValue(bottom, accs, b);
        if (x == null || y == null || y == 0) {
            return null;
        }
        return x / y * (value.percent() ? PERCENT : 1);
    }

    private List<Use> uses(SbpLenta lenta) {
        Set<String> levelIds = levelIds();
        List<Use> uses = new ArrayList<>();
        for (Source source : data.sources()) {
            Info info = lenta.byLoad.get(source.id());
            if (info == null) {
                continue;
            }
            Use use = new Use(source, info);
            for (String dk : levelIds) {
                Path path = dims.chosenPath(source, dk, spec);
                if (path != null && dims.book(dk) != null) {
                    use.paths.put(dk, path);
                }
            }
            List<String> noPathDims = new ArrayList<>();
            for (Field field : rows) {
                addNoPath(noPathDims, use, field.t(), field.dim());
            }
            for (Field field : cols) {
                addNoPath(noPathDims, use, field.t(), field.dim());
            }
            List<String> noPathFilters = new ArrayList<>();
            for (Filter filter : filters) {
                if (!filter.codesOrNone().isEmpty()) {
                    addNoPath(noPathFilters, use, filter.t(), filter.dim());
                }
            }
            use.noPathDims = noPathDims;
            use.noPathFilters = noPathFilters;
            uses.add(use);
        }
        return uses;
    }

    private static void addNoPath(List<String> out, Use use, String type, @Nullable String dim) {
        if (SbpReportSpec.T_LEVEL.equals(type) && dim != null && !use.paths.containsKey(dim)) {
            out.add(dim);
        }
    }

    /**
     * One sheet loaded by several of its cuts is one plan told twice: the cut with the most columns for the cuts of
     * the report goes to the report (at a tie the first cut), the other cuts of the sheet do not, or the total would
     * double.
     */
    private void greyOtherCuts(List<Use> uses) {
        Map<String, List<Use>> sheets = new LinkedHashMap<>();
        for (Use use : uses) {
            if (use.source.cut() != 0) {
                sheets.computeIfAbsent(use.source.load().fileName() + SEP + use.source.sheet(), key -> new ArrayList<>())
                        .add(use);
            }
        }
        for (List<Use> sheet : sheets.values()) {
            Set<Integer> cuts = new TreeSet<>();
            sheet.forEach(use -> cuts.add(use.source.cut()));
            if (cuts.size() < 2) {
                continue;
            }
            int keep = 0;
            int best = -1;
            for (int cut : cuts) {
                int score = cutScore(sheet, cut);
                if (score > best) {
                    best = score;
                    keep = cut;
                }
            }
            for (Use use : sheet) {
                if (use.source.cut() != keep) {
                    use.grey = true;
                    String why = best > colScore(use) ? texts.of("grey.has_columns") : "";
                    use.reasons.add(texts.fill("grey.reason", Map.of("cut", keep, "why", why)));
                }
            }
        }
    }

    private static int cutScore(List<Use> sheet, int cut) {
        int best = 0;
        for (Use use : sheet) {
            if (use.source.cut() == cut) {
                best = Math.max(best, colScore(use));
            }
        }
        return best;
    }

    private static int colScore(Use use) {
        int score = 0;
        for (Path path : use.paths.values()) {
            score += path.whole() ? 0 : 1;
        }
        return score;
    }

    /**
     * The lines under the name of a report that say by which way a cut is reached: one for every cut some file of
     * the report has more than one way to. By another way the same field counts other rows, and the head of the
     * table does not tell which way is taken. Files that go the same way are said once, with their number when the
     * files of the report go different ways.
     */
    private List<String> pathLines(List<Use> uses) {
        List<String> out = new ArrayList<>();
        for (String dk : levelIds()) {
            Book book = dims.book(dk);
            Map<String, Integer> files = new LinkedHashMap<>();
            for (Use use : uses) {
                Path path = use.paths.get(dk);
                if (path != null && use.used > 0 && dims.pathsFor(use.source, dk).size() > 1) {
                    files.merge(pathWords(path, book), 1, Integer::sum);
                }
            }
            if (files.isEmpty()) {
                continue;
            }
            List<String> ways = new ArrayList<>();
            files.forEach((way, count) -> ways.add(
                    files.size() == 1 ? way : texts.fill("head.path_files", Map.of("path", way, "n", count))));
            out.add(texts.fill("head.path", Map.of("dim", dimName(dk), "paths", String.join("; ", ways))));
        }
        return out;
    }

    /** A way in words without the letters of its column: files of one form go one way from different columns. */
    private String pathWords(Path path, @Nullable Book book) {
        String code = path.constCode();
        if (code != null) {
            List<String> both = List.of(SbpReportSpec.LABEL_CODE, SbpReportSpec.LABEL_NAME);
            return texts.fill("path.whole", Map.of("row", book == null ? code : dims.labelOf(book, code, both)));
        }
        String label = path.label();
        int name = label.indexOf('«');
        return texts.fill("path.column", Map.of("col", name < 0 ? label : label.substring(name)));
    }

    private List<String> warnings(List<Use> uses) {
        List<String> out = new ArrayList<>();
        for (Use use : uses) {
            if (!use.lostRows.isEmpty()) {
                out.add(texts.fill(
                        "warn.lost",
                        Map.of("file", fileName(use.source), "dims", dimNames(use.noPathFilters), "n", use.lostRows.size())));
            } else if (!use.unsetRows.isEmpty()) {
                out.add(texts.fill(
                        "warn.unset",
                        Map.of("file", fileName(use.source), "dims", dimNames(use.noPathDims), "n", use.unsetRows.size())));
            }
        }
        return out;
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

    private String dimNames(List<String> dks) {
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
        int q = period.q() > 0 ? period.q() : period.m() > 0 ? (period.m() + MONTHS_IN_QUARTER - 1) / MONTHS_IN_QUARTER : 0;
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
                            y + "-" + SbpLenta.pad2(q * MONTHS_IN_QUARTER) + "q",
                            false)
                    : new Part(String.valueOf(y), texts.fill("period.no_month", Map.of("y", y)), y + "-00", false);
        }
        String key = y + "-" + SbpLenta.pad2(period.m());
        return new Part(key, texts.month(period.m()) + " " + y, key, false);
    }

    private String quarterLabel(String key, int quarter, int year) {
        return texts.fill(key, Map.of("q", QUARTERS[quarter - 1], "y", year));
    }

    /** The sign of a running total: "January–March 2026". */
    private Part ytdPart(String monthKey) {
        String year = monthKey.substring(0, YEAR_CHARS);
        int month = Integer.parseInt(monthKey.substring(MONTH_FROM));
        String first = texts.month(1);
        String label = month == 1
                ? first + " " + year
                : first + "–" + texts.monthInside(month) + " " + year;
        return new Part(monthKey, label, monthKey, false);
    }

    private Part levelPart(String dk, Use use, Entry entry) {
        Path path = use.paths.get(dk);
        Book book = dims.book(dk);
        if (path == null || book == null) {
            return new Part(UNSET_KEY, texts.of("part.unset"), SORT_UNSET, true);
        }
        Resolved resolved = dims.resolve(entry.k, entry.info, path, book, entry.info.fallbacks.get(dk));
        if (resolved.empty()) {
            return new Part(EMPTY_KEY, texts.of("part.empty"), SORT_EMPTY, true);
        }
        String missing = resolved.missing();
        if (missing != null) {
            return new Part(
                    MISSING_KEY + missing, texts.fill("part.missing", Map.of("code", missing)), SORT_MISSING + missing, true);
        }
        String code = resolved.code() == null ? "" : resolved.code();
        return labelCache
                .computeIfAbsent(dk, key -> new HashMap<>())
                .computeIfAbsent(code, key -> signed(dk, book, code));
    }

    private Part signed(String dk, Book book, String code) {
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

    private static List<String> labels(RowKey row) {
        List<String> labels = new ArrayList<>();
        row.parts.forEach(part -> labels.add(part.label()));
        return labels;
    }

    private static List<RowKey> sorted(Map<String, RowKey> keys) {
        List<RowKey> list = new ArrayList<>(keys.values());
        list.sort((one, other) -> {
            for (int at = 0; at < one.parts.size(); at++) {
                int order = one.parts.get(at).sort().compareTo(other.parts.get(at).sort());
                if (order == 0) {
                    // Two rows signed alike are still two rows: each keeps its own rows under it.
                    order = one.parts.get(at).key().compareTo(other.parts.get(at).key());
                }
                if (order != 0) {
                    return order;
                }
            }
            return 0;
        });
        return list;
    }

    private static String keyOf(List<Part> parts, int count) {
        if (count == 1) {
            return parts.getFirst().key();
        }
        StringBuilder key = new StringBuilder();
        for (int at = 0; at < count; at++) {
            if (at > 0) {
                key.append(SEP);
            }
            key.append(parts.get(at).key());
        }
        return key.toString();
    }

    /** A row or a column of the table while the entries go by. */
    private record RowKey(String key, List<Part> parts) {

        boolean miss() {
            for (Part part : parts) {
                if (part.miss()) {
                    return true;
                }
            }
            return false;
        }
    }

    private record LineHead(String key, String kind, List<String> labels, boolean miss) {}

    /** One pass over the ribbon. */
    private final class Counting {

        final Map<String, Map<String, Acc[]>> cells = new HashMap<>();
        final Map<String, RowKey> rowKeys = new LinkedHashMap<>();
        final Map<String, RowKey> colKeys = new LinkedHashMap<>();
        final Span span = new Span();

        private final SbpLenta lenta;
        private final Map<Long, Use> byLoad;
        private final int rowPeriodAt = periodAt(rows);
        private final int colPeriodAt = periodAt(cols);
        private final boolean subRows = !Boolean.FALSE.equals(spec.subRows());
        private final boolean subCols = !Boolean.FALSE.equals(spec.subCols());
        private final Map<String, int[]> measureValues = new HashMap<>();

        private @Nullable FileRow lastRow;
        private @Nullable Use lastUse;
        private boolean lastPass;
        private @Nullable Part[] lastRowParts;
        private @Nullable Part[] lastColParts;
        private @Nullable String[] lastValueCodes;

        Counting(SbpLenta lenta, Map<Long, Use> byLoad) {
            this.lenta = lenta;
            this.byLoad = byLoad;
        }

        /** The period lies on the rows or on the columns of the report. */
        boolean periodShown() {
            return rowPeriodAt >= 0 || colPeriodAt >= 0;
        }

        private int periodAt(List<Field> fields) {
            for (int at = 0; at < fields.size(); at++) {
                if (SbpReportSpec.T_PERIOD.equals(fields.get(at).t())) {
                    return at;
                }
            }
            return -1;
        }

        /** The months the report shows: a running total fills each of them from the months before it. */
        Set<String> monthKeys() {
            Set<String> keys = new TreeSet<>();
            if (rowPeriodAt < 0 && colPeriodAt < 0) {
                return keys;
            }
            for (Entry entry : lenta.rows) {
                Use use = byLoad.get(entry.info.load.id());
                if (use == null || use.grey || visible(entry, use).length == 0 || !passes(entry, use)) {
                    continue;
                }
                Part part = periodPart(lenta.periodOf(entry), kind);
                if (!part.key().equals(SbpLenta.NONE_KEY)) {
                    keys.add(part.key());
                }
            }
            return keys;
        }

        void count(Set<String> monthKeys) {
            List<Entry> entries = lenta.rows;
            for (int index = 0; index < entries.size(); index++) {
                Entry entry = entries.get(index);
                Use use = byLoad.get(entry.info.load.id());
                if (use == null || use.grey) {
                    continue;
                }
                int[] vis = visible(entry, use);
                if (!passes(entry, use)) {
                    use.skipped++;
                    if (vis.length > 0 && !use.noPathFilters.isEmpty()) {
                        use.lostRows.add(entry.k.n);
                    }
                    continue;
                }
                if (vis.length == 0) {
                    continue;
                }
                if (!use.noPathDims.isEmpty()) {
                    use.unsetRows.add(entry.k.n);
                }
                List<Part> rowParts = parts(rows, levelParts(entry, use, true), entry);
                List<Part> colParts = parts(cols, levelParts(entry, use, false), entry);
                use.used++;
                use.usedRows.add(entry.k.n);
                span.take(lenta.periodOf(entry));
                // With a running total an entry goes to several months, and still counts once in every total
                // that stands above the months: the keys are gathered without repeats.
                Set<String> rks = new LinkedHashSet<>();
                for (List<Part> rparts : expand(rowParts, rowPeriodAt, monthKeys)) {
                    rks.addAll(keys(rowKeys, rparts, subRows));
                }
                Set<String> cks = new LinkedHashSet<>();
                for (List<Part> cparts : expand(colParts, colPeriodAt, monthKeys)) {
                    cks.addAll(keys(colKeys, cparts, subCols));
                }
                for (String rk : rks) {
                    Map<String, Acc[]> byCol = cells.computeIfAbsent(rk, key -> new HashMap<>());
                    for (String ck : cks) {
                        add(byCol.computeIfAbsent(ck, key -> newAccs()), vis, entry, use, index);
                    }
                }
            }
        }

        private Acc[] newAccs() {
            Acc[] accs = new Acc[values.size()];
            for (int at = 0; at < accs.length; at++) {
                accs[at] = new Acc();
            }
            return accs;
        }

        private void add(Acc[] accs, int[] vis, Entry entry, Use use, int index) {
            for (int vi : vis) {
                Value value = values.get(vi);
                Acc acc = accs[vi];
                if (SbpReportSpec.T_MEASURE.equals(value.t())) {
                    acc.cnt++;
                    if (entry.idv != null) {
                        acc.set().add(entry.idv);
                    } else {
                        acc.sum += entry.value;
                        acc.min = Double.isNaN(acc.min) ? entry.value : Math.min(acc.min, entry.value);
                        acc.max = Double.isNaN(acc.max) ? entry.value : Math.max(acc.max, entry.value);
                    }
                } else if (SbpReportSpec.AGG_COUNT.equals(value.agg())) {
                    // The rows of data: a row of a file counts once in a cell, however many of its numbers go
                    // there. The numbers of one row stand together in the ribbon (see SbpLenta.rows), so the row
                    // counted last tells a new row from the same one. What the cell is made of lists the row once
                    // as well. A row with no number at all is not in the ribbon and is in no report.
                    if (acc.row == entry.k) {
                        continue;
                    }
                    acc.row = entry.k;
                    acc.cnt++;
                } else {
                    acc.cnt++;
                    String code = valueCode(entry, use, vi);
                    if (code != null) {
                        acc.set().add(code);
                    }
                }
                acc.n++;
                acc.keep(index);
            }
        }

        /** The key of the row (or of the column) of an entry, with the keys of the totals above it. */
        private List<String> keys(Map<String, RowKey> known, List<Part> parts, boolean subtotals) {
            List<String> keys = new ArrayList<>();
            keys.add(TOTAL);
            if (parts.isEmpty()) {
                return keys;
            }
            String key = keyOf(parts, parts.size());
            if (!known.containsKey(key)) {
                known.put(key, new RowKey(key, parts));
            }
            keys.add(key);
            if (subtotals) {
                for (int count = 1; count < parts.size(); count++) {
                    keys.add(keyOf(parts, count) + SEP + SUB);
                }
            }
            return keys;
        }

        /** A running total: an entry of a month goes to every shown month of its year from that month on. */
        private List<List<Part>> expand(List<Part> parts, int periodAt, Set<String> monthKeys) {
            if (!ytd || periodAt < 0 || parts.get(periodAt).key().equals(SbpLenta.NONE_KEY)) {
                return List.of(parts);
            }
            String month = parts.get(periodAt).key();
            String year = month.substring(0, YEAR_CHARS);
            List<List<Part>> out = new ArrayList<>();
            for (String key : monthKeys) {
                if (key.startsWith(year) && key.compareTo(month) >= 0) {
                    List<Part> copy = new ArrayList<>(parts);
                    copy.set(periodAt, ytdPart(key));
                    out.add(copy);
                }
            }
            return out;
        }

        private List<Part> parts(List<Field> fields, @Nullable Part[] levelParts, Entry entry) {
            if (fields.isEmpty()) {
                return List.of();
            }
            List<Part> parts = new ArrayList<>(fields.size());
            for (int at = 0; at < fields.size(); at++) {
                Part level = levelParts[at];
                parts.add(level != null ? level : periodPart(lenta.periodOf(entry), kind));
            }
            return parts;
        }

        /** The cuts of the row of the file an entry is of; they are the same for all the entries of that row. */
        private @Nullable Part[] levelParts(Entry entry, Use use, boolean ofRows) {
            remember(entry, use);
            @Nullable Part[] known = ofRows ? lastRowParts : lastColParts;
            if (known == null) {
                List<Field> fields = ofRows ? rows : cols;
                known = new Part[fields.size()];
                for (int at = 0; at < known.length; at++) {
                    Field field = fields.get(at);
                    String dim = field.dim();
                    if (SbpReportSpec.T_LEVEL.equals(field.t()) && dim != null) {
                        known[at] = levelPart(dim, use, entry);
                    }
                }
                if (ofRows) {
                    lastRowParts = known;
                } else {
                    lastColParts = known;
                }
            }
            return known;
        }

        private @Nullable String valueCode(Entry entry, Use use, int vi) {
            remember(entry, use);
            @Nullable String[] known = lastValueCodes;
            if (known == null) {
                known = new String[values.size()];
                for (int at = 0; at < known.length; at++) {
                    Value value = values.get(at);
                    String dim = value.dim();
                    Path path = dim == null ? null : use.paths.get(dim);
                    Book book = dim == null ? null : dims.book(dim);
                    if (SbpReportSpec.T_LEVEL.equals(value.t()) && path != null && book != null) {
                        known[at] = dims.resolve(entry.k, entry.info, path, book, entry.info.fallbacks.get(dim))
                                .code();
                    }
                }
                lastValueCodes = known;
            }
            return known[vi];
        }

        private void remember(Entry entry, Use use) {
            if (lastRow != entry.k || lastUse != use) {
                lastRow = entry.k;
                lastUse = use;
                lastRowParts = null;
                lastColParts = null;
                lastValueCodes = null;
                lastPass = levelFiltersPass(entry, use);
            }
        }

        private boolean passes(Entry entry, Use use) {
            remember(entry, use);
            if (!lastPass) {
                return false;
            }
            for (Filter filter : filters) {
                if (!SbpReportSpec.T_PERIOD.equals(filter.t())) {
                    continue;
                }
                String from = filter.fromOrEmpty();
                String to = filter.toOrEmpty();
                if (from.isEmpty() && to.isEmpty()) {
                    continue;
                }
                String key = periodPart(lenta.periodOf(entry), SbpReportSpec.KIND_MONTH).key();
                if ((!from.isEmpty() && key.compareTo(from) < 0) || (!to.isEmpty() && key.compareTo(to) > 0)) {
                    return false;
                }
            }
            return true;
        }

        private boolean levelFiltersPass(Entry entry, Use use) {
            for (Filter filter : filters) {
                String dim = filter.dim();
                List<String> codes = filter.codesOrNone();
                if (!SbpReportSpec.T_LEVEL.equals(filter.t()) || dim == null || codes.isEmpty()) {
                    continue;
                }
                Path path = use.paths.get(dim);
                Book book = dims.book(dim);
                if (path == null || book == null) {
                    return false;
                }
                String code = dims.resolve(entry.k, entry.info, path, book, entry.info.fallbacks.get(dim))
                        .code();
                if (code == null || !codes.contains(code)) {
                    return false;
                }
            }
            return true;
        }

        /** The values of the report an entry counts in: a measure by its name, a count over a cut the load reaches. */
        private int[] visible(Entry entry, Use use) {
            return measureValues.computeIfAbsent(use.source.id() + SEP + entry.name, key -> {
                int[] found = new int[values.size()];
                int count = 0;
                for (int at = 0; at < values.size(); at++) {
                    Value value = values.get(at);
                    boolean applies = SbpReportSpec.T_MEASURE.equals(value.t())
                            ? entry.name.equals(value.name())
                            : SbpReportSpec.T_LEVEL.equals(value.t()) && use.paths.containsKey(value.dim());
                    if (applies) {
                        found[count++] = at;
                    }
                }
                return Arrays.copyOf(found, count);
            });
        }
    }
}
