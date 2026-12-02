package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Dim;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Turns a saved report from one reference book to another: two books that list the same things became one, and
 * every cut, filter and sign of the report that named the book taken away names the book that stays.
 */
public final class SbpReportRepoint {

    /**
     * @param fromBook the book that is taken away
     * @param toBook the book that stays
     * @param roles an added role that became another role, by its number; a role not here keeps its number
     * @param codes the code of a row of the book taken away — the code of its row in the book that stays; null — the
     *     book had no such row
     * @param labels the key of a column of the book taken away — the key of the same column of the book that stays
     * @param goneHops the keys of the link columns between the two books: a path no longer goes through them
     */
    public record Change(
            long fromBook,
            long toBook,
            Map<Long, Long> roles,
            UnaryOperator<@Nullable String> codes,
            Map<String, String> labels,
            Set<String> goneHops) {}

    private SbpReportRepoint() {}

    /** The same report after the change; the very same object — the report names neither the book nor its roles. */
    public static Spec apply(Spec spec, Change change) {
        Spec clean = SbpReportSpec.clean(spec);
        boolean[] touched = {false};
        List<Field> rows = fields(clean.rows(), change, touched);
        List<Field> cols = fields(clean.cols(), change, touched);
        List<Value> values = new ArrayList<>();
        for (Value value : orEmpty(clean.values())) {
            String dim = value.dim();
            String moved = dim == null ? null : dim(dim, change);
            touched[0] |= dim != null && !dim.equals(moved);
            values.add(new Value(
                    value.t(), value.name(), value.agg(), value.div(), moved, value.a(), value.b(), value.pct()));
        }
        List<Filter> filters = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Filter filter : orEmpty(clean.filters())) {
            String dim = filter.dim();
            if (dim == null) {
                filters.add(filter);
                continue;
            }
            String moved = dim(dim, change);
            boolean ofBook = SbpDimKeys.parse(dim).bookId() == change.fromBook();
            touched[0] |= !dim.equals(moved);
            if (seen.contains(moved)) {
                continue;
            }
            seen.add(moved);
            List<String> codes = new ArrayList<>();
            for (String code : filter.codesOrNone()) {
                String after = ofBook ? change.codes().apply(code) : code;
                if (after != null && !codes.contains(after)) {
                    codes.add(after);
                }
            }
            filters.add(new Filter(filter.t(), moved, codes, filter.from(), filter.to()));
        }
        Map<String, Level> levels = new LinkedHashMap<>();
        if (clean.levels() != null) {
            clean.levels().forEach((dim, level) -> {
                String moved = dim(dim, change);
                boolean ofBook = SbpDimKeys.parse(dim).bookId() == change.fromBook();
                touched[0] |= !dim.equals(moved);
                levels.putIfAbsent(moved, ofBook ? level(level, change) : level);
            });
        }
        if (!touched[0]) {
            return spec;
        }
        return SbpReportSpec.clean(new Spec(
                rows,
                cols,
                SbpReportSpec.ratiosFixed(values),
                filters,
                levels,
                clean.periodKind(),
                clean.subRows(),
                clean.subCols(),
                clean.allRows()));
    }

    /** A field keeps its place; a cut that after the change is on the shelf twice stays there once. */
    private static List<Field> fields(@Nullable List<Field> fields, Change change, boolean[] touched) {
        List<Field> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Field field : orEmpty(fields)) {
            String dim = field.dim();
            if (dim == null) {
                out.add(field);
                continue;
            }
            String moved = dim(dim, change);
            touched[0] |= !dim.equals(moved);
            if (!seen.contains(moved)) {
                seen.add(moved);
                out.add(new Field(field.t(), moved));
            }
        }
        return out;
    }

    private static String dim(String dk, Change change) {
        if (SbpDimKeys.text(dk)) {
            return dk;
        }
        Dim dim = SbpDimKeys.parse(dk);
        long book = dim.bookId() == change.fromBook() ? change.toBook() : dim.bookId();
        long role = change.roles().getOrDefault(dim.roleId(), dim.roleId());
        return SbpDimKeys.key(book, role);
    }

    /** The signs by columns of the book go to its columns in the book that stays; the chosen paths lose the gone links. */
    private static Level level(Level level, Change change) {
        List<String> labels = new ArrayList<>();
        for (String label : level.labelsOrName()) {
            boolean builtIn = label.equals(SbpReportSpec.LABEL_CODE) || label.equals(SbpReportSpec.LABEL_NAME);
            String moved = builtIn ? label : change.labels().get(label);
            if (moved != null && !labels.contains(moved)) {
                labels.add(moved);
            }
        }
        Map<String, String> paths = new LinkedHashMap<>();
        if (level.paths() != null) {
            level.paths().forEach((load, path) -> {
                List<String> parts = new ArrayList<>();
                for (String part : path.split(">")) {
                    if (!change.goneHops().contains(part)) {
                        parts.add(change.labels().getOrDefault(part, part));
                    }
                }
                paths.put(load, String.join(">", parts));
            });
        }
        return new Level(labels, level.sort(), level.byLabel(), paths);
    }

    private static <T> List<T> orEmpty(@Nullable List<T> items) {
        return items == null ? List.of() : items;
    }
}
