package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.DateCol;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.DimLine;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.Option;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.PeriodLine;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.SourceView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.SourcesView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/** The card of where the data of a report came from: every load with the way it reached each field and with its period. */
final class SbpReportSources {

    private final SbpReportScreen owner;

    SbpReportSources(SbpReportScreen owner) {
        this.owner = owner;
    }

    SourcesView sources(Result result) {
        Set<String> levelIds = owner.builder.levelIds();
        boolean periodUsed =
                owner.shelvesOfPeriod().stream().anyMatch(shelf -> !shelf.equals(SbpReportScreen.SHELF_VALUES));
        Set<String> measures = measures();
        Instant newest = null;
        List<SourceView> views = new ArrayList<>();
        for (Source source : owner.data.sources()) {
            Info info = owner.lenta.byLoad.get(source.id());
            if (info == null) {
                continue;
            }
            Instant when = SbpLenta.when(source);
            newest = newest == null || when.isAfter(newest) ? when : newest;
            Use use = useOf(result, source);
            List<DimLine> lines = new ArrayList<>();
            for (String dk : levelIds) {
                lines.add(dimLine(source, info, dk));
            }
            List<String> held = held(info, measures);
            String totalState =
                    !info.hasTotal ? "none" : info.totalCols == 0 ? "empty" : info.totalBad > 0 ? "bad" : "ok";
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

    /** The measures the values of the report are counted from. */
    private Set<String> measures() {
        Set<String> measures = new LinkedHashSet<>();
        for (Value value : SbpReportScreen.list(owner.spec.values())) {
            String name = value.name();
            if (SbpReportSpec.T_MEASURE.equals(value.t()) && name != null) {
                measures.add(name);
            }
        }
        return measures;
    }

    /** How the report used a load; null — the load took no part in it. */
    private static @Nullable Use useOf(Result result, Source source) {
        Use use = null;
        for (Use candidate : result.sources()) {
            if (candidate.source.id() == source.id()) {
                use = candidate;
            }
        }
        return use;
    }

    /** The columns of a load that hold the measures of the report, in words. */
    private List<String> held(Info info, Set<String> measures) {
        List<String> held = new ArrayList<>();
        for (String name : measures) {
            List<String> letters = info.measureCols.get(name);
            if (letters != null) {
                String key = letters.size() == 1 ? "source.measure_one" : "source.measure_many";
                held.add(owner.texts.fill(key, Map.of("name", name, "cols", owner.items.lettersText(letters))));
            }
        }
        return held;
    }

    /**
     * How a load reaches a field, in words and for reading only: what is tied is set at the file, not here. A file
     * with several ways says them in the order a row tries them.
     */
    DimLine dimLine(Source source, Info info, String dk) {
        Book book = owner.dims.book(dk);
        List<Path> paths = owner.dims.pathsFor(source, dk);
        String name = owner.builder.dimName(dk);
        long bookId = SbpDimKeys.text(dk) ? 0 : SbpDimKeys.parse(dk).bookId();
        boolean named = !SbpDimKeys.text(dk) && SbpDimKeys.parse(dk).roleId() != 0;
        if (paths.isEmpty()) {
            return new DimLine(
                    dk,
                    name,
                    named,
                    SbpReportScreen.STATE_NONE,
                    List.of(),
                    null,
                    null,
                    bookId,
                    null,
                    null,
                    null,
                    false,
                    List.of(),
                    null);
        }
        List<String> said = new ArrayList<>();
        for (Path path : paths) {
            said.add(pathText(path, book, info));
        }
        String text = said.size() == 1
                ? said.getFirst()
                : owner.texts.fill(
                        "path.first",
                        Map.of(
                                "first",
                                said.getFirst(),
                                "rest",
                                String.join(owner.texts.of("path.then"), said.subList(1, said.size()))));
        Path first = paths.getFirst();
        String constCode = first.whole() ? first.constCode() : null;
        String constLabel = constCode == null || book == null
                ? constCode
                : owner.dims.labelOf(book, constCode, SbpReportScreen.BOTH_LABELS);
        return new DimLine(
                dk,
                name,
                named,
                first.whole() ? SbpReportScreen.STATE_CONST : SbpReportScreen.STATE_COLUMN,
                List.of(),
                first.key(),
                text,
                bookId,
                constCode,
                constLabel,
                null,
                false,
                List.of(),
                null);
    }

    /** A way in words: the whole file and its row, or the column, its links and the spare column of an empty cell. */
    String pathText(Path path, @Nullable Book book, Info info) {
        String code = path.constCode();
        if (code != null) {
            return owner.texts.fill(
                    "path.whole",
                    Map.of("row", book == null ? code : owner.dims.labelOf(book, code, SbpReportScreen.BOTH_LABELS)));
        }
        String way = owner.texts.fill("path.column", Map.of("col", path.label()));
        String spare = path.text() ? null : info.fallbacks.get(path.letter());
        Integer at = spare == null ? null : info.columnAt.get(spare);
        if (spare == null || at == null) {
            return way;
        }
        return owner.texts.fill(
                "path.spare",
                Map.of("path", way, "col", spare + " «" + info.columns.get(at).name() + "»"));
    }

    PeriodLine periodLine(Info info) {
        List<Option> options = new ArrayList<>();
        if (info.hasHeaderPeriod) {
            options.add(new Option(SbpCheck.PERIOD_HEADER, owner.texts.of("period.source.header")));
        }
        for (DateCol col : info.dateCols) {
            options.add(new Option(
                    col.letter(),
                    owner.texts.fill("period.source.column", Map.of("letters", col.letter(), "name", col.name()))));
        }
        options.add(new Option(SbpCheck.PERIOD_LOAD, owner.texts.of("period.source.load")));
        String selected = info.periodSource();
        if (options.stream().noneMatch(option -> option.value().equals(selected))) {
            options.add(new Option(selected, selected));
        }
        return new PeriodLine(options, selected, periodsText(info.periods.keySet(), info.periods));
    }

    /** The periods of a file in words: "January – October 2026" for months in a row of one year, else a list. */
    String periodsText(Set<String> keys, Map<String, @Nullable Period> periods) {
        List<String> sorted = new ArrayList<>(new TreeSet<>(keys));
        boolean none = sorted.remove(SbpLenta.NONE_KEY);
        String text = "";
        if (!sorted.isEmpty()) {
            boolean months = sorted.stream().allMatch(key -> key.matches("\\d{4}-\\d{2}"));
            String year =
                    sorted.getFirst().substring(0, Math.min(4, sorted.getFirst().length()));
            boolean sameYear = sorted.stream().allMatch(key -> key.startsWith(year));
            boolean inARow = months;
            for (int at = 1; inARow && at < sorted.size(); at++) {
                inARow = Integer.parseInt(sorted.get(at).substring(SbpReportScreen.MONTH_FROM))
                        == Integer.parseInt(sorted.get(at - 1).substring(SbpReportScreen.MONTH_FROM)) + 1;
            }
            if (sorted.size() >= SbpReportScreen.MIN_RANGE && months && sameYear && inARow) {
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
            text += (text.isEmpty() ? "" : ", ") + owner.texts.of("period.no_period");
        }
        return text;
    }

    String periodLabel(@Nullable Period period) {
        if (period == null) {
            return owner.texts.of("period.no_period");
        }
        String step = period.m() > 0
                ? SbpReportSpec.KIND_MONTH
                : period.q() > 0 ? SbpReportSpec.KIND_QUARTER : SbpReportSpec.KIND_YEAR;
        return owner.builder.periodPart(period, step).label();
    }

    String shadowText(Info info) {
        List<String> files = new ArrayList<>();
        for (Long id : info.shadowedBy) {
            Info by = owner.lenta.byLoad.get(id);
            if (by != null) {
                files.add(owner.texts.fill(
                        "shadow.file",
                        Map.of(
                                "file",
                                by.load.load().fileName(),
                                "when",
                                SbpReportScreen.WHEN.format(
                                        SbpLenta.when(by.load).atZone(owner.lenta.zone)))));
            }
        }
        boolean whole = info.snapshot || info.shadowedKeys.size() == info.periods.size();
        String what = whole ? owner.texts.of("shadow.whole") : periodsText(info.shadowedKeys, info.periods);
        return owner.texts.fill("shadow.text", Map.of("what", what, "files", String.join("; ", files)));
    }
}
