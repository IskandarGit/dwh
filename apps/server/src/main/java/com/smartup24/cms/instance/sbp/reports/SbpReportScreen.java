package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.FieldView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ItemView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ScreenView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Shelves;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.TableView;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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

    static final String STATE_NONE = "none";
    static final String STATE_CONST = "const";
    static final String STATE_COLUMN = "column";
    static final int COLUMNS_LISTED = 3;
    static final int MIN_RANGE = 3;
    static final int MONTH_FROM = 5;
    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    static final String DOT = " · ";
    static final List<String> BOTH_LABELS = List.of(SbpReportSpec.LABEL_CODE, SbpReportSpec.LABEL_NAME);

    final Snapshot data;
    final Spec spec;
    final SbpReportTexts texts;
    final SbpReportBuilder builder;
    final SbpDims dims;
    final SbpLenta lenta;

    private final SbpReportSources sourcesOf;

    final SbpReportShelfItems items;

    SbpReportScreen(Snapshot data, Spec spec, SbpReportTexts texts, SbpReportBuilder builder) {
        this.data = data;
        this.spec = spec;
        this.texts = texts;
        this.builder = builder;
        this.dims = data.dims();
        this.lenta = data.lenta();
        this.sourcesOf = new SbpReportSources(this);
        this.items = new SbpReportShelfItems(this);
    }

    ScreenView view(Result result) {
        return view(result, "");
    }

    ScreenView view(Result result, String token) {
        return new ScreenView(
                token, spec, !data.sources().isEmpty(), fields(), shelves(), table(result), sourcesOf.sources(result));
    }

    static <T> List<T> list(@Nullable List<T> items) {
        return items == null ? List.of() : items;
    }

    // ---- the fields on the left

    private List<FieldView> fields() {
        List<FieldView> fields = new ArrayList<>();
        if (data.sources().isEmpty()) {
            return fields;
        }
        for (String dk : dims.levelDims()) {
            if (dims.book(dk) == null) {
                continue;
            }
            String name = dims.fieldName(dk);
            String book = dims.bookName(dk);
            fields.add(new FieldView(
                    SbpReportSpec.T_LEVEL,
                    dk,
                    name,
                    book.isEmpty() || book.equals(name) ? null : book,
                    false,
                    false,
                    shelvesOfDim(dk)));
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

    private List<String> shelvesOfDim(String dk) {
        return shelves(dk::equals, false);
    }

    List<String> shelvesOfPeriod() {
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
            rows.add(items.axisItem(field));
        }
        List<ItemView> cols = new ArrayList<>();
        for (Field field : list(spec.cols())) {
            cols.add(items.axisItem(field));
        }
        List<ItemView> values = new ArrayList<>();
        for (Value value : list(spec.values())) {
            values.add(items.valueItem(value));
        }
        List<ItemView> filters = new ArrayList<>();
        for (Filter filter : list(spec.filters())) {
            filters.add(items.filterItem(filter));
        }
        return new Shelves(rows, cols, values, filters);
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

}
