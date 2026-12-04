package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Entry;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ItemView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Option;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/** The chips of the shelves of a report: a field on the rows or the columns, a value, a filter, each with what its setting needs. */
final class SbpReportShelfItems {

    private final SbpReportScreen owner;

    SbpReportShelfItems(SbpReportScreen owner) {
        this.owner = owner;
    }

    ItemView axisItem(Field field) {
        String label = owner.builder.fieldName(field.t(), field.dim(), null);
        String dim = field.dim();
        if (SbpReportSpec.T_PERIOD.equals(field.t()) || dim == null) {
            String kind = owner.spec.periodKind() == null ? SbpReportSpec.KIND_MONTH : owner.spec.periodKind();
            return new ItemView(
                    label,
                    owner.texts.of("kind." + kind),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    false,
                    false,
                    List.of());
        }
        Book book = owner.dims.book(dim);
        List<Option> labels = new ArrayList<>();
        if (book != null) {
            labels.add(new Option(SbpReportSpec.LABEL_CODE, owner.texts.of("label.code")));
            labels.add(new Option(SbpReportSpec.LABEL_NAME, owner.texts.of("label.name")));
            for (BookCol col : SbpDims.labelColumns(book)) {
                labels.add(new Option(col.key(), col.name()));
            }
        }
        return new ItemView(
                label, levelHint(dim, book), List.of(), noPath(dim), labels, List.of(), false, false, List.of());
    }

    String levelHint(String dim, @Nullable Book book) {
        Level level = owner.spec.levels() == null ? null : owner.spec.levels().get(dim);
        if (level == null || book == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (level.merged()) {
            parts.add(owner.texts.of("hint.merged"));
        }
        List<String> labels = level.labelsOrName();
        if (!(labels.size() == 1 && labels.getFirst().equals(SbpReportSpec.LABEL_NAME))) {
            List<String> names = new ArrayList<>();
            for (String label : labels) {
                names.add(labelName(book, label));
            }
            parts.add(owner.texts.fill("hint.label", Map.of("names", String.join(SbpReportScreen.DOT, names))));
        }
        return String.join(SbpReportScreen.DOT, parts);
    }

    String labelName(Book book, String label) {
        if (label.equals(SbpReportSpec.LABEL_CODE)) {
            return owner.texts.of("label.code");
        }
        if (label.equals(SbpReportSpec.LABEL_NAME)) {
            return owner.texts.of("label.name");
        }
        for (BookCol col : book.cols()) {
            if (col.key().equals(label)) {
                return col.name();
            }
        }
        return "?";
    }

    /** The files that hold a value of the report and have no way to the cut. */
    List<String> noPath(String dim) {
        List<String> files = new ArrayList<>();
        List<Value> values = SbpReportScreen.list(owner.spec.values());
        for (Source source : owner.data.sources()) {
            Info info = owner.lenta.byLoad.get(source.id());
            boolean mine = values.isEmpty();
            for (Value value : values) {
                mine |= !SbpReportSpec.T_MEASURE.equals(value.t())
                        || (info != null && info.measures.containsKey(value.name()));
            }
            if (mine && owner.dims.chosenPath(source, dim) == null) {
                files.add(source.load().fileName()
                        + (source.sheet().isEmpty() ? "" : SbpReportScreen.DOT + source.sheet()));
            }
        }
        return files;
    }

    ItemView valueItem(Value value) {
        String label = owner.builder.shortName(value);
        if (SbpReportSpec.T_MEASURE.equals(value.t())) {
            boolean id = false;
            List<String> files = new ArrayList<>();
            for (Info info : owner.lenta.byLoad.values()) {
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
            return new ItemView(label, "", List.of(), noPath(dim), List.of(), List.of(), false, false, List.of());
        }
        return new ItemView(label, "", List.of(), List.of(), List.of(), List.of(), false, false, List.of());
    }

    String lettersText(List<String> letters) {
        if (letters.size() > SbpReportScreen.COLUMNS_LISTED) {
            return owner.texts.fill(
                    "columns.range",
                    Map.of("first", letters.getFirst(), "last", letters.getLast(), "n", letters.size()));
        }
        return String.join(", ", letters);
    }

    ItemView filterItem(Filter filter) {
        String label = owner.builder.fieldName(filter.t(), filter.dim(), null);
        String dim = filter.dim();
        if (SbpReportSpec.T_PERIOD.equals(filter.t()) || dim == null) {
            String from = filter.fromOrEmpty();
            String to = filter.toOrEmpty();
            String hint = from.isEmpty() && to.isEmpty()
                    ? owner.texts.of("hint.all")
                    : (from.isEmpty() ? "…" : from) + " — " + (to.isEmpty() ? "…" : to);
            return new ItemView(label, hint, List.of(), List.of(), List.of(), List.of(), false, false, List.of());
        }
        int chosen = filter.codesOrNone().size();
        String hint = chosen == 0 ? owner.texts.of("hint.all") : owner.texts.fill("hint.codes", Map.of("n", chosen));
        Book book = owner.dims.book(dim);
        List<Option> codes = new ArrayList<>();
        boolean cut = false;
        if (book != null) {
            Set<String> present = presentCodes(dim, book);
            for (String code : filter.codesOrNone()) {
                present.add(code);
            }
            for (String code : present) {
                if (codes.size() >= SbpReportScreen.FILTER_OPTIONS) {
                    cut = true;
                    break;
                }
                codes.add(new Option(code, owner.dims.labelOf(book, code, SbpReportScreen.BOTH_LABELS)));
            }
        }
        return new ItemView(label, hint, List.of(), noPath(dim), List.of(), codes, cut, false, List.of());
    }

    /** The rows of the book of a cut the loads hold, by code. */
    Set<String> presentCodes(String dim, Book book) {
        Set<String> present = new TreeSet<>();
        for (Source source : owner.data.sources()) {
            Path path = owner.dims.chosenPath(source, dim);
            Info info = owner.lenta.byLoad.get(source.id());
            if (path == null || info == null) {
                continue;
            }
            FileRow last = null;
            for (Entry entry : info.live()) {
                if (entry.k == last) {
                    continue;
                }
                last = entry.k;
                String code = owner.dims.resolve(entry.k, info, path, book).code();
                if (code != null) {
                    present.add(code);
                }
            }
        }
        return present;
    }
}
