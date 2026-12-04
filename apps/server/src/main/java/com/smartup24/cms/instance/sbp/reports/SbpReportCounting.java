package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Entry;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Acc;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Part;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.RowKey;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Span;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/** One pass over the ribbon. */
final class SbpReportCounting {

    private final SbpReportBuilder owner;

    final Map<String, Map<String, Acc[]>> cells = new HashMap<>();
    final Map<String, RowKey> rowKeys = new LinkedHashMap<>();
    final Map<String, RowKey> colKeys = new LinkedHashMap<>();
    final Span span = new Span();

    private final SbpLenta lenta;
    private final Map<Long, Use> byLoad;
    private final int rowPeriodAt;
    private final int colPeriodAt;
    private final boolean subRows;
    private final boolean subCols;
    private final Map<String, int[]> measureValues = new HashMap<>();

    private @Nullable FileRow lastRow;
    private @Nullable Use lastUse;
    private boolean lastPass;
    private @Nullable Part[] lastRowParts;
    private @Nullable Part[] lastColParts;
    private @Nullable String[] lastValueCodes;

    SbpReportCounting(SbpReportBuilder owner, SbpLenta lenta, Map<Long, Use> byLoad) {
        this.owner = owner;
        this.lenta = lenta;
        this.byLoad = byLoad;
        this.rowPeriodAt = periodAt(owner.rows);
        this.colPeriodAt = periodAt(owner.cols);
        this.subRows = !Boolean.FALSE.equals(owner.spec.subRows());
        this.subCols = !Boolean.FALSE.equals(owner.spec.subCols());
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
            Part part = owner.periodPart(lenta.periodOf(entry), owner.kind);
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
            List<Part> rowParts = parts(owner.rows, levelParts(entry, use, true), entry);
            List<Part> colParts = parts(owner.cols, levelParts(entry, use, false), entry);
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
        Acc[] accs = new Acc[owner.values.size()];
        for (int at = 0; at < accs.length; at++) {
            accs[at] = new Acc();
        }
        return accs;
    }

    private void add(Acc[] accs, int[] vis, Entry entry, Use use, int index) {
        for (int vi : vis) {
            Value value = owner.values.get(vi);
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
        keys.add(SbpReportBuilder.TOTAL);
        if (parts.isEmpty()) {
            return keys;
        }
        String key = SbpReportTable.keyOf(parts, parts.size());
        if (!known.containsKey(key)) {
            known.put(key, new RowKey(key, parts));
        }
        keys.add(key);
        if (subtotals) {
            for (int count = 1; count < parts.size(); count++) {
                keys.add(SbpReportTable.keyOf(parts, count) + SbpReportBuilder.SEP + SbpReportBuilder.SUB);
            }
        }
        return keys;
    }

    /** A running total: an entry of a month goes to every shown month of its year from that month on. */
    private List<List<Part>> expand(List<Part> parts, int periodAt, Set<String> monthKeys) {
        if (!owner.ytd || periodAt < 0 || parts.get(periodAt).key().equals(SbpLenta.NONE_KEY)) {
            return List.of(parts);
        }
        String month = parts.get(periodAt).key();
        String year = month.substring(0, SbpReportBuilder.YEAR_CHARS);
        List<List<Part>> out = new ArrayList<>();
        for (String key : monthKeys) {
            if (key.startsWith(year) && key.compareTo(month) >= 0) {
                List<Part> copy = new ArrayList<>(parts);
                copy.set(periodAt, owner.ytdPart(key));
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
            parts.add(level != null ? level : owner.periodPart(lenta.periodOf(entry), owner.kind));
        }
        return parts;
    }

    /** The cuts of the row of the file an entry is of; they are the same for all the entries of that row. */
    private @Nullable Part[] levelParts(Entry entry, Use use, boolean ofRows) {
        remember(entry, use);
        @Nullable Part[] known = ofRows ? lastRowParts : lastColParts;
        if (known == null) {
            List<Field> fields = ofRows ? owner.rows : owner.cols;
            known = new Part[fields.size()];
            for (int at = 0; at < known.length; at++) {
                Field field = fields.get(at);
                String dim = field.dim();
                if (SbpReportSpec.T_LEVEL.equals(field.t()) && dim != null) {
                    known[at] = owner.levelPart(dim, use, entry);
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
            known = new String[owner.values.size()];
            for (int at = 0; at < known.length; at++) {
                Value value = owner.values.get(at);
                String dim = value.dim();
                Path path = dim == null ? null : use.paths.get(dim);
                Book book = dim == null ? null : owner.dims.book(dim);
                if (SbpReportSpec.T_LEVEL.equals(value.t()) && path != null && book != null) {
                    known[at] =
                            owner.dims.resolve(entry.k, entry.info, path, book).code();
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
        for (Filter filter : owner.filters) {
            if (!SbpReportSpec.T_PERIOD.equals(filter.t())) {
                continue;
            }
            String from = filter.fromOrEmpty();
            String to = filter.toOrEmpty();
            if (from.isEmpty() && to.isEmpty()) {
                continue;
            }
            String key = owner.periodPart(lenta.periodOf(entry), SbpReportSpec.KIND_MONTH)
                    .key();
            if ((!from.isEmpty() && key.compareTo(from) < 0) || (!to.isEmpty() && key.compareTo(to) > 0)) {
                return false;
            }
        }
        return true;
    }

    private boolean levelFiltersPass(Entry entry, Use use) {
        for (Filter filter : owner.filters) {
            String dim = filter.dim();
            List<String> codes = filter.codesOrNone();
            if (!SbpReportSpec.T_LEVEL.equals(filter.t()) || dim == null || codes.isEmpty()) {
                continue;
            }
            Path path = use.paths.get(dim);
            Book book = owner.dims.book(dim);
            if (path == null || book == null) {
                return false;
            }
            String code = owner.dims.resolve(entry.k, entry.info, path, book).code();
            if (code == null || !codes.contains(code)) {
                return false;
            }
        }
        return true;
    }

    /** The values of the report an entry counts in: a measure by its name, a count over a cut the load reaches. */
    private int[] visible(Entry entry, Use use) {
        return measureValues.computeIfAbsent(use.source.id() + SbpReportBuilder.SEP + entry.name, key -> {
            int[] found = new int[owner.values.size()];
            int count = 0;
            for (int at = 0; at < owner.values.size(); at++) {
                Value value = owner.values.get(at);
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
