package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.reports.SbpDims.Dim;
import com.smartup24.cms.instance.sbp.reports.SbpDims.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.DateCol;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Entry;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Info;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportBuilder.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.DimLine;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.FieldView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Fit;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ItemView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Option;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.PathOption;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.PeriodLine;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ScreenView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Shelves;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.SourceView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.SourcesView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.TableView;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Lays a counted report out for the screen: the fields on the left (one per reference book, the period, the
 * measures by their names in the headers), the chips of the shelves with what the setting of each needs, the table,
 * and under it every load with how it reached the cuts of the report.
 */
final class SbpReportScreen {

    static final String SHELF_ROWS = "rows";
    static final String SHELF_COLS = "cols";
    static final String SHELF_VALUES = "values";
    static final String SHELF_FILTERS = "filters";

    /** How many rows of a book a filter offers at most. */
    static final int FILTER_OPTIONS = 5000;

    private static final String STATE_NONE = "none";
    private static final String STATE_CONST = "const";
    private static final String STATE_COLUMN = "column";
    private static final int COLUMNS_LISTED = 3;
    private static final int MIN_RANGE = 3;
    private static final int MONTH_FROM = 5;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final String DOT = " · ";
    private static final List<String> BOTH_LABELS = List.of(SbpReportSpec.LABEL_CODE, SbpReportSpec.LABEL_NAME);

    private final Snapshot data;
    private final Spec spec;
    private final SbpReportTexts texts;
    private final SbpReportBuilder builder;
    private final SbpDims dims;
    private final SbpLenta lenta;

    SbpReportScreen(Snapshot data, Spec spec, SbpReportTexts texts, SbpReportBuilder builder) {
        this.data = data;
        this.spec = spec;
        this.texts = texts;
        this.builder = builder;
        this.dims = data.dims();
        this.lenta = data.lenta();
    }

    ScreenView view(Result result) {
        return view(result, "");
    }

    ScreenView view(Result result, String token) {
        return new ScreenView(
                token, spec, !data.sources().isEmpty(), fields(), shelves(), table(result), sources(result));
    }

    private static <T> List<T> list(@Nullable List<T> items) {
        return items == null ? List.of() : items;
    }

    // ---- the fields on the left

    private List<FieldView> fields() {
        List<FieldView> fields = new ArrayList<>();
        if (data.sources().isEmpty()) {
            return fields;
        }
        for (String dk : dims.levelDims()) {
            Book book = dims.book(dk);
            if (book == null) {
                continue;
            }
            List<String> others = new ArrayList<>();
            if (dims.rolesEnabled(book)) {
                for (String option : dims.dimOptions(book)) {
                    if (!option.equals(dk)) {
                        others.add(option);
                    }
                }
            }
            fields.add(new FieldView(
                    SbpReportSpec.T_LEVEL,
                    dk,
                    book.name(),
                    others.isEmpty() || SbpDims.anyRole(dk) ? null : optionText(dk),
                    false,
                    false,
                    shelvesOfBook(book.id())));
            for (String other : others) {
                fields.add(new FieldView(
                        SbpReportSpec.T_LEVEL, other, optionText(other), null, true, false, shelvesOfDim(other)));
            }
        }
        fields.add(new FieldView(
                SbpReportSpec.T_PERIOD, null, texts.of("field.period"), null, false, false, shelvesOfPeriod()));
        Set<String> names = new LinkedHashSet<>();
        Set<String> ids = new LinkedHashSet<>();
        for (Info info : lenta.byLoad.values()) {
            names.addAll(info.measures.keySet());
            ids.addAll(info.idNames);
        }
        for (String name : names) {
            List<String> on = new ArrayList<>();
            for (Value value : list(spec.values())) {
                if (SbpReportSpec.T_MEASURE.equals(value.t()) && name.equals(value.name())) {
                    on.add(SHELF_VALUES);
                    break;
                }
            }
            fields.add(new FieldView(SbpReportSpec.T_MEASURE, null, name, null, false, ids.contains(name), on));
        }
        return fields;
    }

    /** How a role of a book reads in a list: its name; the main one — its name, or "no role" and the book it goes through. */
    private String optionText(String dk) {
        Dim dim = SbpDims.parse(dk);
        Book book = dims.book(dk);
        if (book == null) {
            return "?";
        }
        if (dim.roleId() == SbpDims.ANY_ROLE) {
            return texts.of("role.any");
        }
        if (dim.roleId() != 0) {
            return dims.roleName(dk);
        }
        if (!book.mainRole().isEmpty()) {
            return book.mainRole();
        }
        String via = dims.mainVia(book, spec);
        return via.isEmpty() ? texts.of("role.none") : texts.fill("role.none_via", Map.of("book", via));
    }

    private List<String> shelvesOfBook(long bookId) {
        return shelves(dim -> SbpDims.parse(dim).bookId() == bookId, false);
    }

    private List<String> shelvesOfDim(String dk) {
        return shelves(dk::equals, false);
    }

    private List<String> shelvesOfPeriod() {
        return shelves(dim -> false, true);
    }

    private List<String> shelves(java.util.function.Predicate<String> ofDim, boolean period) {
        List<String> on = new ArrayList<>();
        if (anyField(list(spec.rows()), ofDim, period)) {
            on.add(SHELF_ROWS);
        }
        if (anyField(list(spec.cols()), ofDim, period)) {
            on.add(SHELF_COLS);
        }
        for (Value value : list(spec.values())) {
            String dim = value.dim();
            if (SbpReportSpec.T_LEVEL.equals(value.t()) && dim != null && ofDim.test(dim)) {
                on.add(SHELF_VALUES);
                break;
            }
        }
        for (Filter filter : list(spec.filters())) {
            String dim = filter.dim();
            boolean hit = SbpReportSpec.T_PERIOD.equals(filter.t()) ? period : dim != null && ofDim.test(dim);
            if (hit) {
                on.add(SHELF_FILTERS);
                break;
            }
        }
        return on;
    }

    private static boolean anyField(List<Field> fields, java.util.function.Predicate<String> ofDim, boolean period) {
        for (Field field : fields) {
            String dim = field.dim();
            if (SbpReportSpec.T_PERIOD.equals(field.t()) ? period : dim != null && ofDim.test(dim)) {
                return true;
            }
        }
        return false;
    }

    // ---- the shelves

    private Shelves shelves() {
        List<ItemView> rows = new ArrayList<>();
        for (Field field : list(spec.rows())) {
            rows.add(axisItem(field));
        }
        List<ItemView> cols = new ArrayList<>();
        for (Field field : list(spec.cols())) {
            cols.add(axisItem(field));
        }
        List<ItemView> values = new ArrayList<>();
        for (Value value : list(spec.values())) {
            values.add(valueItem(value));
        }
        List<ItemView> filters = new ArrayList<>();
        for (Filter filter : list(spec.filters())) {
            filters.add(filterItem(filter));
        }
        return new Shelves(rows, cols, values, filters);
    }

    private ItemView axisItem(Field field) {
        String label = builder.fieldName(field.t(), field.dim(), null);
        String dim = field.dim();
        if (SbpReportSpec.T_PERIOD.equals(field.t()) || dim == null) {
            String kind = spec.periodKind() == null ? SbpReportSpec.KIND_MONTH : spec.periodKind();
            return new ItemView(label, texts.of("kind." + kind), List.of(), List.of(), List.of(), List.of(), false, false, List.of());
        }
        Book book = dims.book(dim);
        List<Option> labels = new ArrayList<>();
        if (book != null) {
            labels.add(new Option(SbpReportSpec.LABEL_CODE, texts.of("label.code")));
            labels.add(new Option(SbpReportSpec.LABEL_NAME, texts.of("label.name")));
            for (BookCol col : SbpDims.labelColumns(book)) {
                labels.add(new Option(col.key(), col.name()));
            }
        }
        return new ItemView(label, levelHint(dim, book), roles(dim, book), noPath(dim), labels, List.of(), false, false, List.of());
    }

    private String levelHint(String dim, @Nullable Book book) {
        Level level = spec.levels() == null ? null : spec.levels().get(dim);
        if (level == null || book == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (level.merged()) {
            parts.add(texts.of("hint.merged"));
        }
        List<String> labels = level.labelsOrName();
        if (!(labels.size() == 1 && labels.getFirst().equals(SbpReportSpec.LABEL_NAME))) {
            List<String> names = new ArrayList<>();
            for (String label : labels) {
                names.add(labelName(book, label));
            }
            parts.add(texts.fill("hint.label", Map.of("names", String.join(DOT, names))));
        }
        return String.join(DOT, parts);
    }

    private String labelName(Book book, String label) {
        if (label.equals(SbpReportSpec.LABEL_CODE)) {
            return texts.of("label.code");
        }
        if (label.equals(SbpReportSpec.LABEL_NAME)) {
            return texts.of("label.name");
        }
        for (BookCol col : book.cols()) {
            if (col.key().equals(label)) {
                return col.name();
            }
        }
        return "?";
    }

    /** The roles the book of a cut may be taken in, when there are several. */
    private List<Option> roles(String dim, @Nullable Book book) {
        if (book == null) {
            return List.of();
        }
        List<String> options = dims.dimOptions(book);
        if (options.size() < 2) {
            return List.of();
        }
        List<Option> roles = new ArrayList<>();
        boolean listed = false;
        for (String option : options) {
            roles.add(new Option(option, optionText(option)));
            listed |= option.equals(dim);
        }
        if (!listed) {
            roles.add(new Option(dim, optionText(dim)));
        }
        return roles;
    }

    /** The files that hold a value of the report and have no way to the cut. */
    private List<String> noPath(String dim) {
        List<String> files = new ArrayList<>();
        List<Value> values = list(spec.values());
        for (Source source : data.sources()) {
            Info info = lenta.byLoad.get(source.id());
            boolean mine = values.isEmpty();
            for (Value value : values) {
                mine |= !SbpReportSpec.T_MEASURE.equals(value.t())
                        || (info != null && info.measures.containsKey(value.name()));
            }
            if (mine && dims.chosenPath(source, dim, spec) == null) {
                files.add(source.load().fileName() + (source.sheet().isEmpty() ? "" : DOT + source.sheet()));
            }
        }
        return files;
    }

    private ItemView valueItem(Value value) {
        String label = builder.shortName(value);
        if (SbpReportSpec.T_MEASURE.equals(value.t())) {
            boolean id = false;
            List<String> files = new ArrayList<>();
            for (Info info : lenta.byLoad.values()) {
                id |= info.idNames.contains(value.name());
                List<String> letters = info.measureCols.get(value.name());
                if (letters != null) {
                    files.add(info.load.load().fileName() + " — " + lettersText(letters));
                }
            }
            return new ItemView(label, "", List.of(), List.of(), List.of(), List.of(), false, id, files);
        }
        String dim = value.dim();
        if (SbpReportSpec.T_LEVEL.equals(value.t()) && dim != null) {
            return new ItemView(label, "", roles(dim, dims.book(dim)), noPath(dim), List.of(), List.of(), false, false, List.of());
        }
        return new ItemView(label, "", List.of(), List.of(), List.of(), List.of(), false, false, List.of());
    }

    private String lettersText(List<String> letters) {
        if (letters.size() > COLUMNS_LISTED) {
            return texts.fill(
                    "columns.range",
                    Map.of("first", letters.getFirst(), "last", letters.getLast(), "n", letters.size()));
        }
        return String.join(", ", letters);
    }

    private ItemView filterItem(Filter filter) {
        String label = builder.fieldName(filter.t(), filter.dim(), null);
        String dim = filter.dim();
        if (SbpReportSpec.T_PERIOD.equals(filter.t()) || dim == null) {
            String from = filter.fromOrEmpty();
            String to = filter.toOrEmpty();
            String hint = from.isEmpty() && to.isEmpty()
                    ? texts.of("hint.all")
                    : (from.isEmpty() ? "…" : from) + " — " + (to.isEmpty() ? "…" : to);
            return new ItemView(label, hint, List.of(), List.of(), List.of(), List.of(), false, false, List.of());
        }
        int chosen = filter.codesOrNone().size();
        String hint = chosen == 0 ? texts.of("hint.all") : texts.fill("hint.codes", Map.of("n", chosen));
        Book book = dims.book(dim);
        List<Option> codes = new ArrayList<>();
        boolean cut = false;
        if (book != null) {
            Set<String> present = presentCodes(dim, book);
            for (String code : filter.codesOrNone()) {
                present.add(code);
            }
            for (String code : present) {
                if (codes.size() >= FILTER_OPTIONS) {
                    cut = true;
                    break;
                }
                codes.add(new Option(code, dims.labelOf(book, code, BOTH_LABELS)));
            }
        }
        return new ItemView(label, hint, roles(dim, book), noPath(dim), List.of(), codes, cut, false, List.of());
    }

    /** The rows of the book of a cut the loads hold, by code. */
    private Set<String> presentCodes(String dim, Book book) {
        Set<String> present = new TreeSet<>();
        for (Source source : data.sources()) {
            Path path = dims.chosenPath(source, dim, spec);
            Info info = lenta.byLoad.get(source.id());
            if (path == null || info == null) {
                continue;
            }
            String fallback = info.fallbacks.get(dim);
            FileRow last = null;
            for (Entry entry : info.live()) {
                if (entry.k == last) {
                    continue;
                }
                last = entry.k;
                String code = dims.resolve(entry.k, info, path, book, fallback).code();
                if (code != null) {
                    present.add(code);
                }
            }
        }
        return present;
    }

    // ---- the table

    private TableView table(Result result) {
        List<String> head = new ArrayList<>();
        for (Field field : list(spec.rows())) {
            head.add(builder.fieldName(field.t(), field.dim(), null));
        }
        return new TableView(
                result.error(),
                String.join(DOT, head),
                head,
                result.lines(),
                result.cols(),
                result.values(),
                result.shortValues(),
                SbpReportFormat.valueKeys(spec.values()),
                result.kinds(),
                result.firstPeriod(),
                result.lastPeriod(),
                result.periodLine(),
                result.pathLines(),
                result.warnings(),
                result.usedFileRows(),
                result.loadedFileRows());
    }

    // ---- where the data is from

    private SourcesView sources(Result result) {
        Set<String> levelIds = builder.levelIds();
        boolean periodUsed = shelvesOfPeriod().stream().anyMatch(shelf -> !shelf.equals(SHELF_VALUES));
        Set<String> measures = new LinkedHashSet<>();
        for (Value value : list(spec.values())) {
            String name = value.name();
            if (SbpReportSpec.T_MEASURE.equals(value.t()) && name != null) {
                measures.add(name);
            }
        }
        Instant newest = null;
        List<SourceView> views = new ArrayList<>();
        for (Source source : data.sources()) {
            Info info = lenta.byLoad.get(source.id());
            if (info == null) {
                continue;
            }
            Instant when = SbpLenta.when(source);
            newest = newest == null || when.isAfter(newest) ? when : newest;
            Use use = null;
            for (Use candidate : result.sources()) {
                if (candidate.source.id() == source.id()) {
                    use = candidate;
                }
            }
            List<DimLine> lines = new ArrayList<>();
            for (String dk : levelIds) {
                lines.add(dimLine(source, info, dk));
            }
            List<String> held = new ArrayList<>();
            for (String name : measures) {
                List<String> letters = info.measureCols.get(name);
                if (letters != null) {
                    String key = letters.size() == 1 ? "source.measure_one" : "source.measure_many";
                    held.add(texts.fill(key, Map.of("name", name, "cols", lettersText(letters))));
                }
            }
            String totalState = !info.hasTotal ? "none" : info.totalCols == 0 ? "empty" : info.totalBad > 0 ? "bad" : "ok";
            views.add(new SourceView(
                    source.id(),
                    source.load().revision(),
                    source.load().fileName(),
                    source.sheet(),
                    source.cut(),
                    use != null,
                    use != null && use.grey,
                    use == null ? List.of() : use.reasons,
                    use == null ? 0 : use.used,
                    use == null ? 0 : use.skipped,
                    info.rows,
                    lines,
                    periodUsed ? periodLine(info) : null,
                    info.shadowed == 0 ? null : shadowText(info),
                    held,
                    totalState,
                    info.totalCols,
                    info.totalBad,
                    info.rejected));
        }
        return new SourcesView(views.size(), newest, views);
    }

    private DimLine dimLine(Source source, Info info, String dk) {
        Dim dim = SbpDims.parse(dk);
        Book book = dims.book(dk);
        List<Path> paths = dims.pathsFor(source, dk);
        Path current = dims.chosenPath(source, dk, spec);
        boolean anyColumn = paths.stream().anyMatch(path -> !path.whole());
        String name = builder.dimName(dk);
        String constCode = current != null && current.whole() ? current.constCode() : null;
        String constLabel = constCode == null || book == null ? constCode : dims.labelOf(book, constCode, BOTH_LABELS);
        String wholeKey = SbpDims.wholeKey(dk);
        List<String> auto = constCode == null ? null : source.auto().get(wholeKey);
        boolean declined = source.declined().contains(wholeKey);
        if (!anyColumn) {
            List<Fit> fits = new ArrayList<>();
            List<Candidate> fit = source.candidates().get(dim.bookId());
            if (constCode == null && !declined && dim.roleId() <= 0 && fit != null && fit.size() > 1) {
                fit.forEach(candidate -> fits.add(new Fit(candidate.code(), candidate.name())));
            }
            return new DimLine(
                    dk,
                    name,
                    dim.roleId() > 0,
                    constCode == null ? STATE_NONE : STATE_CONST,
                    List.of(),
                    current == null ? null : current.key(),
                    null,
                    dim.bookId(),
                    constCode,
                    constLabel,
                    auto,
                    declined,
                    fits,
                    null);
        }
        List<PathOption> options = new ArrayList<>();
        if (paths.size() > 1) {
            for (Path path : paths) {
                options.add(new PathOption(path.key(), pathText(path, book)));
            }
        }
        String fallback = null;
        if (current != null && !current.whole()) {
            String letters = info.fallbacks.get(dk);
            Integer at = letters == null ? null : info.columnAt.get(letters);
            if (letters == null) {
                Integer keyAt = info.columnAt.get(current.letter());
                Column keyColumn = keyAt == null ? null : info.columns.get(keyAt);
                letters = keyColumn == null || keyColumn.fb().isEmpty() ? null : keyColumn.fb();
                at = letters == null ? null : info.columnAt.get(letters);
            }
            if (letters != null && at != null) {
                fallback = letters + " «" + info.columns.get(at).name() + "»";
            }
        }
        return new DimLine(
                dk,
                name,
                dim.roleId() > 0,
                current != null && current.whole() ? STATE_CONST : STATE_COLUMN,
                options,
                current == null ? null : current.key(),
                current == null ? null : pathText(current, book),
                dim.bookId(),
                constCode,
                constLabel,
                auto,
                declined,
                List.of(),
                fallback);
    }

    private String pathText(Path path, @Nullable Book book) {
        String code = path.constCode();
        if (code != null) {
            return texts.fill("path.whole", Map.of("row", book == null ? code : dims.labelOf(book, code, BOTH_LABELS)));
        }
        return texts.fill("path.column", Map.of("col", path.label()));
    }

    private PeriodLine periodLine(Info info) {
        List<Option> options = new ArrayList<>();
        if (info.hasHeaderPeriod) {
            options.add(new Option(SbpCheck.PERIOD_HEADER, texts.of("period.source.header")));
        }
        for (DateCol col : info.dateCols) {
            options.add(new Option(
                    col.letter(), texts.fill("period.source.column", Map.of("letters", col.letter(), "name", col.name()))));
        }
        options.add(new Option(SbpCheck.PERIOD_LOAD, texts.of("period.source.load")));
        String selected = info.periodSource();
        if (options.stream().noneMatch(option -> option.value().equals(selected))) {
            options.add(new Option(selected, selected));
        }
        return new PeriodLine(options, selected, periodsText(info.periods.keySet(), info.periods));
    }

    /** The periods of a file in words: "January – October 2026" for months in a row of one year, else a list. */
    private String periodsText(Set<String> keys, Map<String, @Nullable Period> periods) {
        List<String> sorted = new ArrayList<>(new TreeSet<>(keys));
        boolean none = sorted.remove(SbpLenta.NONE_KEY);
        String text = "";
        if (!sorted.isEmpty()) {
            boolean months = sorted.stream().allMatch(key -> key.matches("\\d{4}-\\d{2}"));
            String year = sorted.getFirst().substring(0, Math.min(4, sorted.getFirst().length()));
            boolean sameYear = sorted.stream().allMatch(key -> key.startsWith(year));
            boolean inARow = months;
            for (int at = 1; inARow && at < sorted.size(); at++) {
                inARow = Integer.parseInt(sorted.get(at).substring(MONTH_FROM))
                        == Integer.parseInt(sorted.get(at - 1).substring(MONTH_FROM)) + 1;
            }
            if (sorted.size() >= MIN_RANGE && months && sameYear && inARow) {
                String first = periodLabel(periods.get(sorted.getFirst()));
                String suffix = " " + year;
                if (first.endsWith(suffix)) {
                    first = first.substring(0, first.length() - suffix.length());
                }
                text = first + " – " + periodLabel(periods.get(sorted.getLast()));
            } else {
                List<String> labels = new ArrayList<>();
                for (String key : sorted) {
                    labels.add(periodLabel(periods.get(key)));
                }
                text = String.join(", ", labels);
            }
        }
        if (none) {
            text += (text.isEmpty() ? "" : ", ") + texts.of("period.no_period");
        }
        return text;
    }

    private String periodLabel(@Nullable Period period) {
        if (period == null) {
            return texts.of("period.no_period");
        }
        String step = period.m() > 0
                ? SbpReportSpec.KIND_MONTH
                : period.q() > 0 ? SbpReportSpec.KIND_QUARTER : SbpReportSpec.KIND_YEAR;
        return builder.periodPart(period, step).label();
    }

    private String shadowText(Info info) {
        List<String> files = new ArrayList<>();
        for (Long id : info.shadowedBy) {
            Info by = lenta.byLoad.get(id);
            if (by != null) {
                files.add(texts.fill(
                        "shadow.file",
                        Map.of(
                                "file",
                                by.load.load().fileName(),
                                "when",
                                WHEN.format(SbpLenta.when(by.load).atZone(lenta.zone)))));
            }
        }
        boolean whole = info.snapshot || info.shadowedKeys.size() == info.periods.size();
        String what = whole ? texts.of("shadow.whole") : periodsText(info.shadowedKeys, info.periods);
        return texts.fill("shadow.text", Map.of("what", what, "files", String.join("; ", files)));
    }
}
