package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.SbpPref;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * What a report is made of, as a person lays it out: the fields on the shelves "rows", "columns", "values" and
 * "filters", how every cut is signed and ordered, the step of the period and whether subtotals are shown. A cut is
 * named by its key: the number of a reference book, or "book:role" for a role a person added to the book.
 */
public final class SbpReportSpec {

    public static final String T_LEVEL = "level";
    public static final String T_PERIOD = "period";
    public static final String T_MEASURE = "measure";
    public static final String T_RATIO = "ratio";

    public static final String AGG_SUM = "sum";
    public static final String AGG_COUNT = "count";
    public static final String AGG_AVG = "avg";
    public static final String AGG_MAX = "max";
    public static final String AGG_MIN = "min";
    public static final String AGG_UNIQ = "uniq";

    public static final String KIND_MONTH = "month";
    public static final String KIND_QUARTER = "quarter";
    public static final String KIND_YEAR = "year";
    public static final String KIND_YTD = "ytd";

    public static final String LABEL_CODE = "code";
    public static final String LABEL_NAME = "name";
    public static final String SORT_CODE = "code";

    /** How many fields a shelf holds at most. */
    public static final int SHELF_MAX = 20;

    /** How many codes the filters of a report keep at most, all of them together. */
    public static final int FILTER_CODES_MAX = 5000;

    private static final Set<String> AGGS = Set.of(AGG_SUM, AGG_COUNT, AGG_AVG, AGG_MAX, AGG_MIN, AGG_UNIQ);
    private static final Set<String> KINDS = Set.of(KIND_MONTH, KIND_QUARTER, KIND_YEAR, KIND_YTD);
    private static final Set<Integer> DIVS = Set.of(1, 1000, 1_000_000);
    /** The name of a measure: at most as long as the name a person may give a column, the measure it names. */
    private static final int TEXT_MAX = SbpPref.COLUMN_NAME_LEN_MAX;

    /** How long a code of a filter, a sign of a cut and the key of a path are at most. */
    private static final int CODE_MAX = 200;

    /** How many signs a cut has at most. */
    private static final int LABELS_MAX = 8;

    /** How many chosen paths the cuts of a report keep at most, all of them together, and how long the number of a load is. */
    private static final int PATHS_MAX = 500;

    private static final int LOAD_KEY_MAX = 20;

    private SbpReportSpec() {}

    /** A field on "rows" or "columns": a cut ({@code dim}) or the period. */
    public record Field(String t, @Nullable String dim) {}

    /**
     * A value: a measure by its name in the headers ({@code name}, {@code agg}, {@code div}), a count over a cut
     * ({@code dim}, {@code agg} — "uniq" or "count"), or the ratio of two other values by their places ({@code a}
     * divided by {@code b}, {@code pct} — in percent).
     */
    public record Value(
            String t,
            @Nullable String name,
            @Nullable String agg,
            @Nullable Integer div,
            @Nullable String dim,
            @Nullable Integer a,
            @Nullable Integer b,
            @Nullable Boolean pct) {

        public String aggOr(String byDefault) {
            return agg == null ? byDefault : agg;
        }

        public int divOr1() {
            return div == null ? 1 : div;
        }

        public boolean percent() {
            return Boolean.TRUE.equals(pct);
        }
    }

    /** A filter: the codes of a cut that stay ({@code codes}; none — all), or the months "yyyy-mm" from and to. */
    public record Filter(
            String t,
            @Nullable String dim,
            @Nullable List<String> codes,
            @Nullable String from,
            @Nullable String to) {

        public List<String> codesOrNone() {
            return codes == null ? List.of() : codes;
        }

        public String fromOrEmpty() {
            return from == null ? "" : from;
        }

        public String toOrEmpty() {
            return to == null ? "" : to;
        }
    }

    /**
     * How a cut is shown: what its rows are signed with ("code", "name" or the key of a link column of the book),
     * the order ("code" — by code, else by the sign), whether rows signed alike are one row, and the path chosen
     * for a load that has several ({@code paths}: the number of the load — the key of the path).
     */
    public record Level(
            @Nullable List<String> labels,
            @Nullable String sort,
            @Nullable Boolean byLabel,
            @Nullable Map<String, String> paths) {

        public List<String> labelsOrName() {
            return labels == null || labels.isEmpty() ? List.of(LABEL_NAME) : labels;
        }

        public boolean merged() {
            return Boolean.TRUE.equals(byLabel);
        }

        public boolean byCode() {
            return SORT_CODE.equals(sort);
        }
    }

    /**
     * A report as a person laid it out.
     *
     * @param allRows the rows show every row of the reference book of the rows, also the rows no file holds
     */
    public record Spec(
            @Nullable List<Field> rows,
            @Nullable List<Field> cols,
            @Nullable List<Value> values,
            @Nullable List<Filter> filters,
            @Nullable Map<String, Level> levels,
            @Nullable String periodKind,
            @Nullable Boolean subRows,
            @Nullable Boolean subCols,
            @Nullable Boolean allRows) {

        /** A report that shows only the rows the files hold. */
        public Spec(
                @Nullable List<Field> rows,
                @Nullable List<Field> cols,
                @Nullable List<Value> values,
                @Nullable List<Filter> filters,
                @Nullable Map<String, Level> levels,
                @Nullable String periodKind,
                @Nullable Boolean subRows,
                @Nullable Boolean subCols) {
            this(rows, cols, values, filters, levels, periodKind, subRows, subCols, false);
        }

        public static Spec empty() {
            return new Spec(List.of(), List.of(), List.of(), List.of(), Map.of(), KIND_MONTH, true, true, false);
        }

        public boolean everyRow() {
            return Boolean.TRUE.equals(allRows);
        }
    }

    /** The same report with nothing missing and nothing out of place, so the count never meets a gap. */
    public static Spec clean(@Nullable Spec spec) {
        if (spec == null) {
            return Spec.empty();
        }
        List<Field> rows = fields(spec.rows());
        List<Field> cols = fields(spec.cols());
        List<Value> values = values(spec.values());
        List<Filter> filters = filters(spec.filters());
        Map<String, Level> levels = new LinkedHashMap<>();
        if (spec.levels() != null) {
            int[] pathsLeft = {PATHS_MAX};
            spec.levels().forEach((dim, level) -> {
                if (dimOk(dim) && level != null && levels.size() < SHELF_MAX * 4) {
                    levels.put(dim, level(level, pathsLeft));
                }
            });
        }
        String kind = spec.periodKind() != null && KINDS.contains(spec.periodKind()) ? spec.periodKind() : KIND_MONTH;
        return new Spec(
                rows,
                cols,
                values,
                filters,
                levels,
                kind,
                !Boolean.FALSE.equals(spec.subRows()),
                !Boolean.FALSE.equals(spec.subCols()),
                spec.everyRow());
    }

    /**
     * How a cut is shown, with nothing longer or more numerous than a screen can send.
     *
     * @param pathsLeft how many more paths the report may keep: one count for all its cuts
     */
    private static Level level(Level level, int[] pathsLeft) {
        List<String> labels = new ArrayList<>();
        if (level.labels() != null) {
            for (String label : level.labels()) {
                boolean fits = label != null && !label.isEmpty() && label.length() <= CODE_MAX;
                if (fits && !labels.contains(label) && labels.size() < LABELS_MAX) {
                    labels.add(label);
                }
            }
        }
        Map<String, String> paths = new LinkedHashMap<>();
        if (level.paths() != null) {
            level.paths().forEach((load, path) -> {
                boolean fits =
                        load != null && path != null && load.length() <= LOAD_KEY_MAX && path.length() <= CODE_MAX;
                if (fits && pathsLeft[0] > 0) {
                    paths.put(load, path);
                    pathsLeft[0]--;
                }
            });
        }
        return new Level(labels, SORT_CODE.equals(level.sort()) ? SORT_CODE : null, level.byLabel(), paths);
    }

    private static List<Field> fields(@Nullable List<Field> fields) {
        List<Field> out = new ArrayList<>();
        if (fields == null) {
            return out;
        }
        for (Field field : fields) {
            if (field == null || out.size() >= SHELF_MAX) {
                continue;
            }
            if (T_PERIOD.equals(field.t())) {
                out.add(new Field(T_PERIOD, null));
            } else if (T_LEVEL.equals(field.t()) && dimOk(field.dim())) {
                out.add(new Field(T_LEVEL, field.dim()));
            }
        }
        return out;
    }

    private static List<Value> values(@Nullable List<Value> values) {
        List<Value> out = new ArrayList<>();
        if (values == null) {
            return out;
        }
        for (Value value : values) {
            if (value == null || out.size() >= SHELF_MAX) {
                continue;
            }
            if (T_MEASURE.equals(value.t())
                    && value.name() != null
                    && !value.name().isEmpty()) {
                String agg = value.agg() != null && AGGS.contains(value.agg()) ? value.agg() : AGG_SUM;
                int div = value.div() != null && DIVS.contains(value.div()) ? value.div() : 1;
                out.add(new Value(T_MEASURE, cut(value.name()), agg, div, null, null, null, null));
            } else if (T_LEVEL.equals(value.t()) && dimOk(value.dim())) {
                String agg = AGG_COUNT.equals(value.agg()) ? AGG_COUNT : AGG_UNIQ;
                out.add(new Value(T_LEVEL, null, agg, null, value.dim(), null, null, null));
            } else if (T_RATIO.equals(value.t()) && value.a() != null && value.b() != null) {
                out.add(new Value(T_RATIO, null, null, null, null, value.a(), value.b(), value.percent()));
            }
        }
        return ratiosFixed(out);
    }

    /** A ratio stays only while both its parts are there and neither of them is a ratio. */
    static List<Value> ratiosFixed(List<Value> values) {
        List<Value> out = new ArrayList<>();
        for (Value value : values) {
            if (!T_RATIO.equals(value.t()) || (part(values, value.a()) && part(values, value.b()))) {
                out.add(value);
            }
        }
        return out.size() == values.size() ? out : List.copyOf(out);
    }

    private static boolean part(List<Value> values, @Nullable Integer at) {
        return at != null
                && at >= 0
                && at < values.size()
                && !T_RATIO.equals(values.get(at).t());
    }

    private static List<Filter> filters(@Nullable List<Filter> filters) {
        List<Filter> out = new ArrayList<>();
        if (filters == null) {
            return out;
        }
        int codesLeft = FILTER_CODES_MAX;
        for (Filter filter : filters) {
            if (filter == null || out.size() >= SHELF_MAX) {
                continue;
            }
            if (T_PERIOD.equals(filter.t())) {
                out.add(new Filter(T_PERIOD, null, null, cut(filter.fromOrEmpty()), cut(filter.toOrEmpty())));
            } else if (T_LEVEL.equals(filter.t()) && dimOk(filter.dim())) {
                List<String> codes = new ArrayList<>();
                for (String code : filter.codesOrNone()) {
                    if (code != null && code.length() <= CODE_MAX && codesLeft > 0) {
                        codes.add(code);
                        codesLeft--;
                    }
                }
                out.add(new Filter(T_LEVEL, filter.dim(), List.copyOf(codes), null, null));
            }
        }
        return out;
    }

    private static boolean dimOk(@Nullable String dim) {
        return dim != null && SbpDims.DIM.matcher(dim).matches();
    }

    private static String cut(String text) {
        String stripped = text.strip();
        return stripped.length() > TEXT_MAX ? stripped.substring(0, TEXT_MAX) : stripped;
    }
}
