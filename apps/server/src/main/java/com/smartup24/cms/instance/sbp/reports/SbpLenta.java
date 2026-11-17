package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.By;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Refused;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The ribbon of values every report is counted from: each number of each loaded row of each load is one entry —
 * the load, the row of the file, the keys of the row (the rows of the reference books its link columns point at),
 * the period named by the header, the name of the measure (the lowest floor of the header) and the number itself.
 * A column of document numbers gives an entry per row with the number as a text: reports count the different ones.
 * The rows of totals, the rows of the other cuts and the rows the check refuses are not in the ribbon: the very
 * rules the counts of a load go by. Files of one form shadow each other by periods: the newer one takes the place
 * of the older one in the months both have.
 */
final class SbpLenta {

    /** The period source "the day the rows were loaded": such a load is a snapshot and shadows older ones whole. */
    static final String NONE_KEY = "__none";

    private static final Pattern YEAR = Pattern.compile("(^|\\D)(20\\d\\d)(?!\\d)");
    private static final Pattern QUARTER = SbpReportBridge.pattern("quarter", true);
    private static final List<Pattern> MONTHS = months();
    private static final Pattern OF_WHICH = ofWhich();
    private static final Pattern DAY = Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{4})");
    private static final Pattern DAY_TEXT = Pattern.compile("^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern MONTH_TEXT = Pattern.compile("^(\\d{4})-(\\d{2})");
    private static final Map<String, Integer> ROMAN = Map.of("i", 1, "ii", 2, "iii", 3, "iv", 4);
    private static final Map<String, String> WORDS = words();
    private static final double EXCEL_EPOCH_DAY = 25569;
    private static final double LAST_EXCEL_DAY = 2958466;
    private static final double MILLIS_IN_DAY = 86_400_000d;
    private static final double ROUND = 1e6;
    private static final int MONTHS_IN_YEAR = 12;

    /** A month ({@code m} from 1), else a quarter ({@code q} from 1), else the year alone. */
    record Period(int y, int m, int q) {

        /** The key the periods of one form are compared by. */
        String key() {
            if (m > 0) {
                return y + "-" + pad2(m);
            }
            return q > 0 ? y + "-Q" + q : String.valueOf(y);
        }
    }

    /** What a link column of a row points at: nothing (an empty cell), a row of the book, or a value not in it. */
    static final class Key {
        final @Nullable Long refId;
        final String dk;
        final boolean empty;
        final boolean found;
        final @Nullable String code;

        Key(@Nullable Long refId, String dk, boolean empty, boolean found, @Nullable String code) {
            this.refId = refId;
            this.dk = dk;
            this.empty = empty;
            this.found = found;
            this.code = code;
        }
    }

    /** What the entries of one row of a file share. */
    static final class FileRow {
        final int n;
        final Key[] keys;
        final @Nullable Period[] dates;
        final @Nullable String[] raw;

        FileRow(int n, Key[] keys, @Nullable Period[] dates, @Nullable String[] raw) {
            this.n = n;
            this.keys = keys;
            this.dates = dates;
            this.raw = raw;
        }
    }

    /** One number of the ribbon. */
    static final class Entry {
        final Info info;
        final FileRow k;
        final @Nullable Period period;
        final String name;
        final String letter;
        final double value;
        final @Nullable String idv;
        boolean shadow;

        Entry(
                Info info,
                FileRow k,
                @Nullable Period period,
                String name,
                String letter,
                double value,
                @Nullable String idv) {
            this.info = info;
            this.k = k;
            this.period = period;
            this.name = name;
            this.letter = letter;
            this.value = value;
            this.idv = idv;
        }
    }

    /** A date column of a load. */
    record DateCol(String letter, String name) {}

    /** What the ribbon knows of one load. */
    static final class Info {
        final Source load;
        final int year;
        final List<Column> columns;
        final Map<String, Integer> columnAt = new HashMap<>();
        final Map<String, Integer> keyAt = new HashMap<>();
        final Map<String, Integer> dateAt = new HashMap<>();
        final List<DateCol> dateCols = new ArrayList<>();
        final Map<String, Integer> measures = new LinkedHashMap<>();
        final Map<String, List<String>> measureCols = new LinkedHashMap<>();
        final Set<String> idNames = new HashSet<>();
        final Map<String, String> fallbacks = new HashMap<>();
        final List<Entry> entries = new ArrayList<>();
        boolean hasHeaderPeriod;
        int rows;
        int rowCount;
        Map<String, @Nullable Period> periods = new LinkedHashMap<>();
        int shadowed;
        int rejected;
        boolean hasTotal;
        int totalCols;
        int totalBad;
        final Set<String> shadowedKeys = new LinkedHashSet<>();
        final Set<Long> shadowedBy = new LinkedHashSet<>();
        boolean snapshot;

        Info(Source load, int year, List<Column> columns) {
            this.load = load;
            this.year = year;
            this.columns = columns;
        }

        /** Where the period of the rows comes from: as the load keeps it, else as the program chooses. */
        String periodSource() {
            String kept = load.load().periodSource();
            if (kept != null) {
                return kept;
            }
            if (hasHeaderPeriod) {
                return SbpCheck.PERIOD_HEADER;
            }
            return dateCols.isEmpty() ? SbpCheck.PERIOD_LOAD : dateCols.getFirst().letter();
        }

        /** The entries of the load that are in the reports: not shadowed by a newer file. */
        List<Entry> live() {
            return shadowed == 0 ? entries : entries.stream().filter(entry -> !entry.shadow).toList();
        }
    }

    /**
     * The numbers of the ribbon, load after load, row after row of a file. The numbers of one row of a file stand
     * together, with no number of another row between them: the count of the rows of data in a cell of a report
     * ({@code SbpReportBuilder}) tells a new row from the same one by the row counted last. A change of this order
     * has to change that count too.
     */
    final List<Entry> rows;

    final Map<Long, Info> byLoad;
    final ZoneId zone;

    private SbpLenta(List<Entry> rows, Map<Long, Info> byLoad, ZoneId zone) {
        this.rows = rows;
        this.byLoad = byLoad;
        this.zone = zone;
    }

    /**
     * Builds the ribbon.
     *
     * @param sources the loaded loads, the newest first
     * @param rowsOf the rows of each load as they are kept, by the number of the load
     * @param zone the time zone the day of loading is told in
     */
    static SbpLenta build(List<Source> sources, Map<Long, List<Row>> rowsOf, SbpBooks books, ZoneId zone) {
        List<Entry> all = new ArrayList<>();
        Map<Long, Info> byLoad = new LinkedHashMap<>();
        Map<String, String> canon = new HashMap<>();
        for (Source source : sources) {
            Info info = new Info(source, yearOf(source, zone), source.columns());
            fill(info, rowsOf.getOrDefault(source.id(), List.of()), books, canon);
            all.addAll(info.entries);
            byLoad.put(source.load().id(), info);
        }
        shadowOlderPeriods(sources, byLoad, zone);
        List<Entry> live = new ArrayList<>(all.size());
        for (Entry entry : all) {
            if (!entry.shadow) {
                live.add(entry);
            }
        }
        return new SbpLenta(live, byLoad, zone);
    }

    /** The period of an entry by the source of the period of its load. */
    @Nullable Period periodOf(Entry entry) {
        return periodOf(entry, entry.info.periodSource(), zone);
    }

    private static @Nullable Period periodOf(Entry entry, String source, ZoneId zone) {
        if (source.equals(SbpCheck.PERIOD_HEADER)) {
            return entry.period;
        }
        if (source.equals(SbpCheck.PERIOD_LOAD)) {
            ZonedDateTime when = when(entry.info.load).atZone(zone);
            return new Period(when.getYear(), when.getMonthValue(), 0);
        }
        Integer at = entry.info.dateAt.get(source);
        return at == null ? null : entry.k.dates[at];
    }

    static Instant when(Source source) {
        Instant loadedAt = source.load().loadedAt();
        return loadedAt == null ? source.load().modifiedAt() : loadedAt;
    }

    /** A link column of a load with its book. */
    private record RefCol(Column column, int at, @Nullable Book book, String dk) {}

    /** A number column of a load: the period its header names and the name of its measure. */
    private record NumCol(Column column, int at, @Nullable Period period, String name) {}

    private static void fill(Info info, List<Row> data, SbpBooks books, Map<String, String> canon) {
        List<Column> columns = info.columns;
        List<RefCol> refCols = new ArrayList<>();
        List<Integer> dateCols = new ArrayList<>();
        List<NumCol> numCols = new ArrayList<>();
        List<NumCol> idCols = new ArrayList<>();
        for (int at = 0; at < columns.size(); at++) {
            Column column = columns.get(at);
            info.columnAt.put(column.letters(), at);
            String role = column.role();
            if (column.link()) {
                Target target = Target.of(role);
                Book book = target == null ? null : books.book(target.bookId());
                String dk = target == null ? "" : SbpDims.key(target.bookId(), target.roleId());
                info.keyAt.put(column.letters(), refCols.size());
                refCols.add(new RefCol(column, at, book, dk));
                if (!column.fb().isEmpty()) {
                    info.fallbacks.put(dk, column.fb());
                }
            } else if (role.equals(SbpColumns.ROLE_DATE)) {
                info.dateAt.put(column.letters(), dateCols.size());
                dateCols.add(at);
                info.dateCols.add(new DateCol(column.letters(), column.name()));
            } else if (role.equals(SbpColumns.ROLE_NUM)) {
                String name = canonName(canon, measureName(column.name(), role));
                numCols.add(new NumCol(column, at, headerPeriod(column.name(), info.year), name));
            } else if (role.equals(SbpColumns.ROLE_ID)) {
                idCols.add(new NumCol(column, at, null, canonName(canon, measureName(column.name(), role))));
            }
        }
        for (NumCol col : numCols) {
            info.hasHeaderPeriod |= col.period() != null;
            info.measureCols.computeIfAbsent(col.name(), name -> new ArrayList<>()).add(col.column().letters());
        }
        for (NumCol col : idCols) {
            info.measureCols.computeIfAbsent(col.name(), name -> new ArrayList<>()).add(col.column().letters());
            info.idNames.add(col.name());
        }

        Source source = info.load;
        int cut = source.load().cut() == null ? 0 : source.load().cut();
        Set<Integer> refused = new HashSet<>();
        Result check = SbpCheck.check(columns, data, cut, source.load().periodSource(), books);
        for (Refused row : check.refused()) {
            refused.add(row.row().rowNo());
        }
        info.rejected = refused.size();
        TotalCheck total = check.totalCheck();
        info.hasTotal = total != null;
        info.totalCols = total == null ? 0 : total.cols().size();
        info.totalBad = total == null ? 0 : total.bad();
        for (Row row : data) {
            if ((cut != 0 && row.cut() != cut) || row.total() || refused.contains(row.rowNo())) {
                continue;
            }
            info.rowCount++;
            @Nullable Cell[] cells = SbpReportBridge.cells(row);
            FileRow k = fileRow(row.rowNo(), cells, columns, refCols, dateCols, info.year, books);
            for (NumCol col : numCols) {
                Cell cell = cells[col.at()];
                if (cell == null || !SbpReportBridge.isNum(cell)) {
                    continue;
                }
                double value = round(SbpReportBridge.toNum(cell) * col.column().unit());
                add(info, new Entry(info, k, col.period(), col.name(), col.column().letters(), value, null));
            }
            for (NumCol col : idCols) {
                Cell cell = cells[col.at()];
                if (cell != null) {
                    add(info, new Entry(info, k, null, col.name(), col.column().letters(), 1, cell.text()));
                }
            }
        }
    }

    private static void add(Info info, Entry entry) {
        info.entries.add(entry);
        info.rows++;
        info.measures.merge(entry.name, 1, Integer::sum);
    }

    private static FileRow fileRow(
            int rowNo,
            @Nullable Cell[] cells,
            List<Column> columns,
            List<RefCol> refCols,
            List<Integer> dateCols,
            int year,
            SbpBooks books) {
        Key[] keys = new Key[refCols.size()];
        for (int index = 0; index < keys.length; index++) {
            RefCol col = refCols.get(index);
            Book book = col.book();
            Long refId = book == null ? null : book.id();
            Cell cell = cells[col.at()];
            if (cell == null) {
                keys[index] = new Key(refId, col.dk(), true, false, null);
                continue;
            }
            By by = SbpColumns.BY_NAME.equals(col.column().by()) ? By.NAME : By.CODE;
            Hit hit = book == null
                    ? null
                    : SbpReportBridge.lookup(books, book, cell.text(), by, col.column().kind());
            keys[index] = hit == null
                    ? new Key(refId, col.dk(), false, false, cell.text())
                    : new Key(refId, col.dk(), false, true, hit.code());
        }
        @Nullable Period[] dates = new Period[dateCols.size()];
        for (int index = 0; index < dates.length; index++) {
            Cell cell = cells[dateCols.get(index)];
            dates[index] = cell == null ? null : toPeriod(cell, year);
        }
        @Nullable String[] raw = new String[columns.size()];
        for (int at = 0; at < raw.length; at++) {
            String role = columns.get(at).role();
            Cell cell = cells[at];
            if (cell != null && !role.equals(SbpColumns.ROLE_NUM) && !role.equals(SbpColumns.ROLE_DATE)) {
                raw[at] = cell.text();
            }
        }
        return new FileRow(rowNo, keys, dates, raw);
    }

    /**
     * Files of one form: the newer one shadows the older one by periods. An entry of an older file is not in the
     * reports when a newer file of the same form has entries of the same period (a month, a quarter, a year or "no
     * period"). A file whose period is the day of loading is a snapshot: it shadows the older files of the form
     * whole. Files of different forms do not touch each other.
     */
    private static void shadowOlderPeriods(List<Source> sources, Map<Long, Info> byLoad, ZoneId zone) {
        Map<Long, List<Source>> forms = new LinkedHashMap<>();
        for (Source source : sources) {
            Long formNo = source.load().formNo();
            forms.computeIfAbsent(formNo == null ? source.load().id() : formNo, form -> new ArrayList<>())
                    .add(source);
        }
        for (List<Source> form : forms.values()) {
            form.sort((one, other) -> {
                int byTime = when(other).compareTo(when(one));
                return byTime != 0 ? byTime : Long.compare(other.load().id(), one.load().id());
            });
            Map<String, Source> coveredBy = new HashMap<>();
            Source snapshotBy = null;
            for (Source source : form) {
                Info info = byLoad.get(source.load().id());
                if (info == null) {
                    continue;
                }
                String periodSource = info.periodSource();
                Map<String, @Nullable Period> own = new LinkedHashMap<>();
                for (Entry entry : info.entries) {
                    Period period = periodOf(entry, periodSource, zone);
                    String key = period == null ? NONE_KEY : period.key();
                    if (!own.containsKey(key)) {
                        own.put(key, period);
                    }
                    Source by = snapshotBy != null ? snapshotBy : coveredBy.get(key);
                    if (by != null) {
                        entry.shadow = true;
                        info.shadowed++;
                        info.shadowedKeys.add(key);
                        info.shadowedBy.add(by.load().id());
                    }
                }
                info.periods = own;
                info.snapshot = periodSource.equals(SbpCheck.PERIOD_LOAD);
                for (String key : own.keySet()) {
                    coveredBy.putIfAbsent(key, source);
                }
                if (info.snapshot && snapshotBy == null) {
                    snapshotBy = source;
                }
            }
        }
    }

    /** The year of a plan: from the name of the file, else from the cells above the header, else of the loading. */
    private static int yearOf(Source source, ZoneId zone) {
        Integer named = yearOf(source.load().fileName());
        if (named != null) {
            return named;
        }
        List<Above> above = source.load().above();
        if (above != null) {
            named = yearOf(above.stream().map(Above::text).collect(Collectors.joining(" ")));
            if (named != null) {
                return named;
            }
        }
        return when(source).atZone(zone).getYear();
    }

    static @Nullable Integer yearOf(String text) {
        Matcher year = YEAR.matcher(text);
        return year.find() ? Integer.valueOf(year.group(2)) : null;
    }

    /** The month a floor names, from 1; null — none, or two at once ("January–June"). */
    static @Nullable Integer monthOf(String floor) {
        Integer found = null;
        for (int month = 0; month < MONTHS.size(); month++) {
            if (MONTHS.get(month).matcher(floor).find()) {
                if (found != null) {
                    return null;
                }
                found = month + 1;
            }
        }
        return found;
    }

    static @Nullable Integer quarterOf(String floor) {
        Matcher quarter = QUARTER.matcher(floor);
        if (!quarter.find()) {
            return null;
        }
        String sign = SbpReportBridge.lower(quarter.group(2));
        Integer roman = ROMAN.get(sign);
        if (roman != null) {
            return roman;
        }
        int number = Integer.parseInt(sign);
        return number == 0 ? null : number;
    }

    /**
     * The period a column is of by the floors of its header: a month or a quarter; the year — from the header, else
     * the year of the load. Two different months in one header name no period.
     */
    static @Nullable Period headerPeriod(String columnName, int year) {
        Integer named = null;
        Integer month = null;
        Integer quarter = null;
        for (String floor : SbpReportBridge.floors(columnName)) {
            String text = SbpReportBridge.lower(floor);
            Integer floorYear = yearOf(text);
            if (floorYear != null) {
                named = floorYear;
            }
            Integer floorMonth = monthOf(text);
            Integer floorQuarter = quarterOf(text);
            if (floorMonth != null) {
                if (month != null && !month.equals(floorMonth)) {
                    return null;
                }
                month = floorMonth;
            } else if (floorQuarter != null) {
                quarter = floorQuarter;
            }
        }
        if (month == null && quarter == null) {
            return null;
        }
        int of = named == null ? year : named;
        return month != null ? new Period(of, month, 0) : new Period(of, 0, quarter);
    }

    private static boolean periodFloor(String floor) {
        String text = SbpReportBridge.lower(floor);
        if (quarterOf(text) != null) {
            return true;
        }
        for (Pattern month : MONTHS) {
            if (month.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    /** The name of a measure: the lowest floor of the header that is neither a period nor "of which". */
    static String measureName(String columnName, String role) {
        List<String> floors = new ArrayList<>();
        for (String floor : SbpReportBridge.floors(columnName)) {
            String trimmed = SbpReportBridge.trim(floor);
            if (!trimmed.isEmpty()) {
                floors.add(trimmed);
            }
        }
        for (int at = floors.size() - 1; at >= 0; at--) {
            String floor = floors.get(at);
            if (periodFloor(floor) || OF_WHICH.matcher(SbpReportBridge.lower(floor)).find()) {
                continue;
            }
            return floor;
        }
        return WORDS.getOrDefault("measure." + role, role);
    }

    /** "Number of loans" and "number of loans" of two files are one measure: the first spelling met names it. */
    private static String canonName(Map<String, String> canon, String name) {
        String key = SbpReportBridge.trim(SbpReportBridge.lower(name).replaceAll("\\s+", " "));
        return canon.computeIfAbsent(key, missing -> name);
    }

    /** The month of a value of a date column: a date, a day number of Excel, a text date, a month number. */
    static @Nullable Period toPeriod(Cell cell, int year) {
        String text = cell.text();
        if (cell.number()) {
            Matcher day = DAY.matcher(text);
            if (day.matches()) {
                return month(Integer.parseInt(day.group(3)), Integer.parseInt(day.group(2)));
            }
            double number = Double.parseDouble(text);
            if (number == Math.rint(number) && number >= 1 && number <= MONTHS_IN_YEAR) {
                return new Period(year, (int) number, 0);
            }
            if (number > MONTHS_IN_YEAR && number < LAST_EXCEL_DAY) {
                long millis = Math.round((number - EXCEL_EPOCH_DAY) * MILLIS_IN_DAY);
                ZonedDateTime date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC);
                return new Period(date.getYear(), date.getMonthValue(), 0);
            }
            return null;
        }
        String stripped = text.strip();
        Matcher day = DAY_TEXT.matcher(stripped);
        if (day.find()) {
            return month(Integer.parseInt(day.group(3)), Integer.parseInt(day.group(2)));
        }
        Matcher month = MONTH_TEXT.matcher(stripped);
        return month.find() ? month(Integer.parseInt(month.group(1)), Integer.parseInt(month.group(2))) : null;
    }

    private static @Nullable Period month(int year, int month) {
        return month >= 1 && month <= MONTHS_IN_YEAR ? new Period(year, month, 0) : null;
    }

    /** Numbers of the ribbon keep six decimals: the tails of binary fractions of Excel are cut, fair parts stay. */
    private static double round(double value) {
        return Math.round(value * ROUND) / ROUND;
    }

    static String pad2(int number) {
        return number < 10 ? "0" + number : String.valueOf(number);
    }

    private static List<Pattern> months() {
        List<Pattern> months = new ArrayList<>();
        for (int month = 1; month <= MONTHS_IN_YEAR; month++) {
            months.add(SbpReportBridge.pattern("month." + month, false));
        }
        return List.copyOf(months);
    }

    private static Pattern ofWhich() {
        String words = SbpReportBridge.resourceLines("/sbp/of-which-words.txt").stream()
                .map(word -> Pattern.quote(SbpReportBridge.lower(word)))
                .collect(Collectors.joining("|"));
        return Pattern.compile("^(" + words + ")(?!\\p{L})");
    }

    /** The words of {@code report-words.txt}: a line is {@code key=value}. */
    private static Map<String, String> words() {
        Map<String, String> words = new HashMap<>();
        for (String line : SbpReportBridge.resourceLines("/sbp/report-words.txt")) {
            int split = line.indexOf('=');
            if (split < 1) {
                throw new IllegalStateException("A line of report-words.txt is not <key>=<value>: " + line);
            }
            words.put(line.substring(0, split), line.substring(split + 1));
        }
        return Map.copyOf(words);
    }
}
