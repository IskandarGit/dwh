package com.smartup24.cms.instance.sbp.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.reports.SbpReportFixtures.Left;
import com.smartup24.cms.instance.sbp.reports.SbpReportFixtures.Loaded;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadType;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The standard look of a report on every shape the generator can give: the thirteen forms of the prototype of the
 * look, built over small TEST files of their own. What the generator hands out — the rows, the columns with their
 * labels as a list, the kind of every value, the periods — is checked against a count the test makes itself,
 * straight from the records the files are written from.
 */
class SbpReportLookTest {

    private static final long PROGRAM = 4;
    private static final long BANK = 1;
    private static final long BRANCH = 2;
    private static final String TO_BANK = "21";
    private static final String F_PROGRAM = "4";
    private static final String F_BANK = "1";
    private static final String F_BRANCH = "2";
    private static final String F_PERIOD = "period";
    private static final String PLAN = "План";
    private static final String FACT = "Факт";
    private static final int YEAR = 2026;
    private static final int MILLION = 1_000_000;
    private static final String UNSET = "(не указано)";
    private static final String EMPTY = "(пусто)";
    private static final String NO_PERIOD = "(без периода)";
    private static final String TOTAL = "Итого";
    private static final String[] MONTHS = {
        "январь",
        "февраль",
        "март",
        "апрель",
        "май",
        "июнь",
        "июль",
        "август",
        "сентябрь",
        "октябрь",
        "ноябрь",
        "декабрь"
    };
    private static final String[] QUARTERS = {"I", "II", "III", "IV"};
    private static final Map<String, String> PROGRAMS =
            ordered("P1", "TEST программа первая", "P2", "TEST программа вторая");
    private static final Map<String, String> BANKS = ordered("B1", "TEST банк Альфа", "B2", "TEST банк Бета");
    private static final Map<String, String> BRANCHES =
            ordered("F1", "TEST отделение 1", "F2", "TEST отделение 2", "F3", "TEST отделение 3 с длинным названием");
    private static final Map<String, String> BANK_OF = ordered("F1", "B1", "F2", "B2", "F3", "B1");
    static final SbpReportTexts TEXTS = SbpReportFixtures.russian();

    @TempDir
    static Path folder;

    private static SbpBooks books;
    private static boolean ready;
    private static final List<Loaded> MAIN = new ArrayList<>();
    private static final List<Loaded> WITH_EXAMPLE = new ArrayList<>();
    private static final List<Rec> RECORDS = new ArrayList<>();
    private static final List<Rec> EXAMPLE = new ArrayList<>();

    /**
     * A number of a file with what it belongs to.
     *
     * @param branch the code of the branch; null — the file has no column of branches; empty — the cell is empty
     * @param month from 1; 0 — the row has no date
     */
    private record Rec(String program, @Nullable String branch, int month, String measure, double value) {}

    /** A value of a form, written the way the prototype writes it. */
    private record V(
            String t,
            @Nullable String name,
            String agg,
            int div,
            @Nullable String dim,
            int a,
            int b,
            boolean pct) {

        static V m(String name) {
            return new V("measure", name, "sum", 1, null, 0, 0, false);
        }

        static V m(String name, String agg, int div) {
            return new V("measure", name, agg, div, null, 0, 0, false);
        }

        static V count(String dim, String agg) {
            return new V("level", null, agg, 1, dim, 0, 0, false);
        }

        static V ratio(int a, int b, boolean pct) {
            return new V("ratio", null, "", 1, null, a, b, pct);
        }

        Value value() {
            return switch (t) {
                case "measure" -> new Value(t, name, agg, div, null, null, null, null);
                case "level" -> new Value(t, null, agg, null, dim, null, null, null);
                default -> new Value(t, null, null, null, null, a, b, pct);
            };
        }
    }

    /**
     * A form of the prototype.
     *
     * @param to the last month the filter leaves; 0 — no filter
     * @param codes the program is signed with its code as well, before the name
     * @param nameToo the program is signed with its name
     */
    record Form(
            String id,
            List<String> rows,
            List<String> cols,
            List<V> values,
            String step,
            boolean subRows,
            boolean subCols,
            int to,
            boolean codes,
            boolean nameToo,
            boolean example) {

        List<Rec> records() {
            List<Rec> all = new ArrayList<>(RECORDS);
            if (example) {
                all.addAll(EXAMPLE);
            }
            return all;
        }

        Spec spec() {
            List<String> signs = new ArrayList<>();
            if (codes) {
                signs.add("code");
            }
            if (nameToo) {
                signs.add("name");
            }
            Map<String, Level> levels = Map.of(F_PROGRAM, new Level(signs, null, null, null));
            List<Filter> filters =
                    to == 0 ? List.of() : List.of(new Filter("period", null, null, "", YEAR + "-" + pad(to)));
            return SbpReportSpec.clean(new Spec(
                    fields(rows),
                    fields(cols),
                    values.stream().map(V::value).toList(),
                    filters,
                    levels,
                    step,
                    subRows,
                    subCols));
        }

        private static List<Field> fields(List<String> ids) {
            return ids.stream()
                    .map(id -> id.equals(F_PERIOD) ? new Field("period", null) : new Field("level", id))
                    .toList();
        }
    }

    private static List<V> planFactRatio() {
        return List.of(V.m(PLAN), V.m(FACT, "sum", MILLION), V.ratio(1, 0, true));
    }

    private static Form form(
            String id, List<String> rows, List<String> cols, String step, int to, boolean codes, boolean name) {
        return new Form(id, rows, cols, planFactRatio(), step, true, true, to, codes, name, false);
    }

    /** The thirteen forms of the prototype, one for every thing the generator can do. */
    static List<Form> forms() {
        List<V> aggs = List.of(
                V.m(PLAN),
                V.m(FACT),
                V.m(FACT, "sum", 1000),
                V.m(FACT, "sum", MILLION),
                V.m(FACT, "count", 1),
                V.m(FACT, "avg", MILLION),
                V.m(FACT, "max", MILLION),
                V.m(FACT, "min", MILLION),
                V.count(F_BRANCH, "uniq"),
                V.ratio(3, 0, true),
                V.ratio(3, 0, false));
        List<V> twenty = List.of(
                V.m(PLAN),
                V.m(PLAN, "avg", 1),
                V.m(PLAN, "max", 1),
                V.m(PLAN, "min", 1),
                V.m(PLAN, "count", 1),
                V.m(FACT),
                V.m(FACT, "sum", 1000),
                V.m(FACT, "sum", MILLION),
                V.m(FACT, "avg", MILLION),
                V.m(FACT, "max", MILLION),
                V.m(FACT, "min", MILLION),
                V.m(FACT, "count", 1),
                V.m(FACT, "avg", 1000),
                V.count(F_BRANCH, "uniq"),
                V.count(F_BRANCH, "count"),
                V.count(F_PROGRAM, "uniq"),
                V.ratio(7, 0, true),
                V.ratio(7, 0, false),
                V.ratio(8, 1, true),
                V.ratio(11, 14, true));
        List<String> bank = List.of(F_BANK);
        List<String> bankBranch = List.of(F_BANK, F_BRANCH);
        return List.of(
                form("programs", bankBranch, List.of(F_PROGRAM), "month", 6, true, true),
                form("months", bank, List.of(F_PERIOD), "month", 6, false, true),
                form("flat", bank, List.of(), "month", 6, false, true),
                form("three", List.of(F_PROGRAM, F_BANK, F_BRANCH), List.of(F_PERIOD), "quarter", 0, true, true),
                new Form(
                        "four",
                        List.of(F_PROGRAM, F_BANK, F_BRANCH, F_PERIOD),
                        List.of(),
                        planFactRatio(),
                        "quarter",
                        false,
                        true,
                        0,
                        true,
                        false,
                        false),
                form("twocols", bank, List.of(F_PROGRAM, F_PERIOD), "quarter", 0, true, true),
                new Form(
                        "twocols-off",
                        bankBranch,
                        List.of(F_PERIOD, F_PROGRAM),
                        planFactRatio(),
                        "year",
                        true,
                        false,
                        0,
                        true,
                        false,
                        false),
                form("ytd", List.of(F_PERIOD), List.of(F_PROGRAM), "ytd", 6, true, false),
                new Form("aggs", bank, List.of(), aggs, "month", true, true, 6, false, true, false),
                new Form("twenty", bank, List.of(), twenty, "month", true, true, 6, false, true, false),
                new Form(
                        "miss",
                        bankBranch,
                        List.of(F_PERIOD),
                        planFactRatio(),
                        "quarter",
                        true,
                        true,
                        0,
                        false,
                        true,
                        true),
                form("big", List.of(F_BANK, F_BRANCH, F_PERIOD), List.of(F_PROGRAM), "month", 0, true, false),
                form("wide", bank, List.of(F_PROGRAM, F_PERIOD), "month", 0, true, true));
    }

    @BeforeAll
    static void files() throws Exception {
        prepare(folder);
    }

    /**
     * Writes the TEST files of the forms into a folder and loads them. The test of the formats builds the same
     * forms: the files are written once for both, by whichever of the two runs first.
     */
    static synchronized void prepare(Path dir) throws Exception {
        if (ready) {
            return;
        }
        folder = dir;
        books = new SbpBooks(List.of(
                book(BANK, "Банк (TEST)", List.of(), BANKS, Map.of()),
                book(
                        BRANCH,
                        "Отделение (TEST)",
                        List.of(new BookCol(TO_BANK, "Банк", Kind.REF, BANK)),
                        BRANCHES,
                        BANK_OF),
                book(PROGRAM, "Программа (TEST)", List.of(), PROGRAMS, Map.of())));
        int seed = 0;
        for (String program : PROGRAMS.keySet()) {
            for (String branch : BRANCHES.keySet()) {
                for (int month = 1; month <= MONTHS.length; month++) {
                    seed++;
                    RECORDS.add(new Rec(program, branch, month, PLAN, 20 + seed % 17));
                    // The fact stops in June and has a gap, so the later quarters and one cell stay empty.
                    if (month <= 6 && seed % 11 != 0) {
                        RECORDS.add(new Rec(program, branch, month, FACT, 9_250_000d + seed * 1_234_567d));
                    }
                }
            }
        }
        RECORDS.add(new Rec("P1", "F1", 2, FACT, 0));
        EXAMPLE.add(new Rec("P1", null, 3, FACT, 6_400_000));
        EXAMPLE.add(new Rec("P1", null, 4, FACT, 3_100_000));
        EXAMPLE.add(new Rec("P2", "", 2, FACT, 2_750_000));
        EXAMPLE.add(new Rec("P1", "F2", 0, FACT, 1_900_000));

        Loaded plan = planLoad();
        Loaded fact = factLoad(11, "TEST факт.xlsx", RECORDS, true, true, true);
        Loaded noBranch = factLoad(12, "TEST факт без отделений.xlsx", EXAMPLE.subList(0, 2), false, false, true);
        Loaded gaps = factLoad(13, "TEST факт с пропусками.xlsx", EXAMPLE.subList(2, 3), true, false, true);
        Loaded noDate = factLoad(14, "TEST факт без даты.xlsx", EXAMPLE.subList(3, 4), true, true, false);
        MAIN.addAll(List.of(fact, plan));
        WITH_EXAMPLE.addAll(List.of(noDate, gaps, noBranch, fact, plan));
        ready = true;
    }

    private static Book book(
            long id, String name, List<BookCol> cols, Map<String, String> rows, Map<String, String> link) {
        List<BookRow> list = new ArrayList<>();
        rows.forEach((code, title) -> list.add(
                new BookRow(code, title, link.containsKey(code) ? Map.of(TO_BANK, link.get(code)) : Map.of())));
        return new Book(id, name, 10, "", false, cols, list, List.of());
    }

    /** The plan: a row for a program and a branch, the months in the header. */
    private static Loaded planLoad() throws Exception {
        String name = "TEST план " + YEAR + ".xlsx";
        Path file = folder.resolve(name);
        Map<String, double[]> byRow = new LinkedHashMap<>();
        for (Rec rec : RECORDS) {
            if (rec.measure().equals(PLAN)) {
                byRow.computeIfAbsent(rec.program() + "|" + rec.branch(), key -> new double[MONTHS.length])[
                                rec.month() - 1] =
                        rec.value();
            }
        }
        write(file, "План", sheet -> {
            sheet.value(0, 0, "Программа");
            sheet.value(0, 1, "Отделение");
            sheet.range(0, 0, 1, 0).merge();
            sheet.range(0, 1, 1, 1).merge();
            for (int month = 0; month < MONTHS.length; month++) {
                sheet.value(0, 2 + month, MONTHS[month]);
                sheet.value(1, 2 + month, PLAN);
            }
            int at = 2;
            for (Map.Entry<String, double[]> row : byRow.entrySet()) {
                String[] key = row.getKey().split("\\|");
                sheet.value(at, 0, key[0]);
                sheet.value(at, 1, key[1]);
                for (int month = 0; month < MONTHS.length; month++) {
                    sheet.value(at, 2 + month, row.getValue()[month]);
                }
                at++;
            }
        });
        Header header = new Header(0, 1, 0);
        Map<String, Left> left = new HashMap<>();
        left.put("A", Left.link(PROGRAM, SbpColumns.BY_CODE, true));
        left.put("B", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(new Link(List.of(TO_BANK), BANK, 0)));
        for (int month = 0; month < MONTHS.length; month++) {
            left.put(String.valueOf((char) ('C' + month)), Left.of(SbpColumns.ROLE_NUM));
        }
        return SbpReportFixtures.load(
                10,
                name,
                "План",
                header,
                SbpReportFixtures.read(file, "План", header, left, books),
                Instant.parse("2026-07-01T10:00:00Z"),
                10,
                null,
                List.of(),
                books);
    }

    /** The fact: a row for a number, with its date; a file may have no column of branches or no column of dates. */
    private static Loaded factLoad(
            long id, String name, List<Rec> records, boolean withBranch, boolean branchRequired, boolean withDate)
            throws Exception {
        Path file = folder.resolve(name);
        int shift = withBranch ? 1 : 0;
        int number = 1 + shift + (withDate ? 1 : 0);
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Программа");
            if (withBranch) {
                sheet.value(0, 1, "Отделение");
            }
            if (withDate) {
                sheet.value(0, 1 + shift, "Сана");
            }
            sheet.value(0, number, FACT);
            int at = 1;
            for (Rec rec : records) {
                if (!rec.measure().equals(FACT)) {
                    continue;
                }
                sheet.value(at, 0, rec.program());
                String branch = rec.branch();
                if (withBranch && branch != null && !branch.isEmpty()) {
                    sheet.value(at, 1, branch);
                }
                if (withDate) {
                    sheet.value(at, 1 + shift, LocalDate.of(YEAR, rec.month(), 15));
                    sheet.style(at, 1 + shift).format("dd.MM.yyyy").set();
                }
                sheet.value(at, number, rec.value());
                at++;
            }
        });
        Header header = new Header(0, 0, 0);
        Map<String, Left> left = new HashMap<>();
        left.put("A", Left.link(PROGRAM, SbpColumns.BY_CODE, true));
        if (withBranch) {
            left.put(
                    "B",
                    Left.link(BRANCH, SbpColumns.BY_CODE, branchRequired).tied(new Link(List.of(TO_BANK), BANK, 0)));
        }
        String date = String.valueOf((char) ('B' + shift));
        if (withDate) {
            left.put(date, Left.of(SbpColumns.ROLE_DATE));
        }
        left.put(String.valueOf((char) ('A' + number)), Left.of(SbpColumns.ROLE_NUM));
        return SbpReportFixtures.load(
                id,
                name,
                "Факт",
                header,
                SbpReportFixtures.read(file, "Факт", header, left, books),
                Instant.parse("2026-07-02T10:00:00Z"),
                id,
                withDate ? date : SbpCheck.PERIOD_HEADER,
                List.of(),
                books);
    }

    @Test
    @DisplayName("13 форм прототипа: строки, колонки и каждое число таблицы равны своему счёту по записям файлов")
    void everyFormCountsAsTheTestDoes() {
        for (Form form : forms()) {
            Result result = build(form);
            assertThat(result.error()).as(form.id()).isNull();
            Own own = new Own(form);

            Set<List<String>> rowLabels = new LinkedHashSet<>();
            for (Line line : result.lines()) {
                if (line.kind().equals("row")) {
                    assertThat(rowLabels.add(line.labels()))
                            .as(form.id() + ": a row twice " + line.labels())
                            .isTrue();
                }
            }
            assertThat(rowLabels).as(form.id() + ": the rows").containsExactlyInAnyOrderElementsOf(own.rowTuples());
            Set<List<String>> colLabels = new LinkedHashSet<>();
            for (Col col : result.cols()) {
                if (!col.sub() && !col.key().equals(SbpReportBuilder.TOTAL)) {
                    colLabels.add(col.labels());
                    assertThat(col.label()).as(form.id()).isEqualTo(String.join(" · ", col.labels()));
                }
            }
            assertThat(colLabels).as(form.id() + ": the columns").containsExactlyInAnyOrderElementsOf(own.colTuples());
            assertThat(result.lines().getFirst().kind())
                    .as(form.id() + ": the total stands first")
                    .isEqualTo("total");
            assertThat(result.cols().getLast().key()).as(form.id()).isEqualTo(SbpReportBuilder.TOTAL);
            assertThat(result.cols().getLast().labels()).as(form.id()).isEmpty();

            int checked = 0;
            for (Line line : result.lines()) {
                for (int col = 0; col < result.cols().size(); col++) {
                    for (int vi = 0; vi < form.values().size(); vi++) {
                        Double shown = line.cells().get(col).get(vi);
                        Double counted = own.cell(line, result.cols().get(col), vi);
                        String where = form.id() + " " + line.labels() + " × "
                                + result.cols().get(col).label() + " #" + vi;
                        if (counted == null) {
                            assertThat(shown).as(where).isNull();
                        } else {
                            assertThat(shown)
                                    .as(where)
                                    .isNotNull()
                                    .isCloseTo(counted, within(Math.abs(counted) * 1e-12 + 1e-9));
                        }
                        checked++;
                    }
                }
            }
            assertThat(checked).as(form.id()).isGreaterThan(0);
        }
    }

    @Test
    @DisplayName(
            "13 форм: подытоги строк и колонок только по первому полю и только когда включены; подписи колонки — списком")
    void subtotalsAndLabelsOfEveryForm() {
        for (Form form : forms()) {
            Result result = build(form);
            Own own = new Own(form);
            boolean rowSubs = form.subRows() && form.rows().size() > 1;
            Set<String> firstRows = new LinkedHashSet<>();
            own.rowTuples().forEach(tuple -> firstRows.add(TOTAL + ": " + tuple.getFirst()));
            List<String> subs = result.lines().stream()
                    .filter(line -> line.kind().equals("sub"))
                    .map(line -> line.labels().getFirst())
                    .toList();
            assertThat(subs)
                    .as(form.id() + ": the subtotals of the rows")
                    .containsExactlyInAnyOrderElementsOf(rowSubs ? firstRows : Set.of());

            boolean colSubs = form.subCols() && form.cols().size() > 1;
            Set<List<String>> firstCols = new LinkedHashSet<>();
            own.colTuples().forEach(tuple -> firstCols.add(List.of(tuple.getFirst())));
            List<List<String>> subCols =
                    result.cols().stream().filter(Col::sub).map(Col::labels).toList();
            assertThat(subCols)
                    .as(form.id() + ": the subtotals of the columns")
                    .containsExactlyInAnyOrderElementsOf(colSubs ? firstCols : Set.of());
            for (Col col : result.cols()) {
                int cuts = col.key().equals(SbpReportBuilder.TOTAL)
                        ? 0
                        : col.sub() ? 1 : form.cols().size();
                assertThat(col.labels()).as(form.id() + ": a label for a cut").hasSize(cuts);
            }
        }
    }

    @Test
    @DisplayName(
            "13 форм: названия полей строк списком, вид каждого показателя, первый и последний период, строка под названием")
    void headsKindsAndPeriodsOfEveryForm() {
        Map<String, String> names = Map.of(
                F_PROGRAM, "Программа (TEST)", F_BANK, "Банк (TEST)", F_BRANCH, "Отделение (TEST)", F_PERIOD, "Период");
        for (Form form : forms()) {
            Result result = build(form);
            assertThat(result.rowHeads())
                    .as(form.id())
                    .containsExactlyElementsOf(
                            form.rows().stream().map(names::get).toList());
            List<String> kinds = form.values().stream()
                    .map(value -> value.t().equals("ratio")
                            ? (value.pct() ? "pct" : "ratio")
                            : value.t().equals("level") || value.agg().equals("count") ? "cnt" : "num")
                    .toList();
            assertThat(result.kinds()).as(form.id()).containsExactlyElementsOf(kinds);

            int last = form.to() == 0 ? MONTHS.length : form.to();
            assertThat(result.firstPeriod()).as(form.id()).isEqualTo(YEAR + "-01");
            assertThat(result.lastPeriod()).as(form.id()).isEqualTo(YEAR + "-" + pad(last));
            String line = "Январь–" + MONTHS[last - 1] + " " + YEAR
                    + (form.step().equals("ytd") ? " · нарастающим итогом" : "");
            assertThat(result.periodLine()).as(form.id()).isEqualTo(line);
        }
    }

    @Test
    @DisplayName("период по самому мелкому шагу записей: один месяц, кварталы, годы; без периода — строки нет")
    void periodLineByTheFinestStep() {
        Form months = forms().get(1);
        Spec june = SbpReportSpec.clean(new Spec(
                months.spec().rows(),
                months.spec().cols(),
                months.spec().values(),
                List.of(new Filter("period", null, null, YEAR + "-06", YEAR + "-06")),
                Map.of(),
                "month",
                true,
                true));
        Result one = new SbpReportBuilder(SbpReportFixtures.snapshot(books, MAIN), june, TEXTS).build();
        assertThat(one.periodLine()).isEqualTo("Июнь " + YEAR);
        assertThat(one.firstPeriod()).isEqualTo(one.lastPeriod());

        assertThat(SbpReportBuilder.kindOf(new Value("measure", "Шартнома", "uniq", 1, null, null, null, null)))
                .as("a count of different values is a count")
                .isEqualTo("cnt");
        SbpReportParts.Span span = new SbpReportParts.Span();
        assertThat(span.first()).isNull();
        span.take(new SbpLenta.Period(2026, 0, 0));
        span.take(new SbpLenta.Period(2025, 0, 0));
        assertThat(List.of(String.valueOf(span.first()), String.valueOf(span.last())))
                .containsExactly("2025", "2026");
        span.take(new SbpLenta.Period(2026, 0, 3));
        assertThat(span.first()).as("a quarter is finer than a year").isEqualTo("2026-Q3");
        span.take(new SbpLenta.Period(2026, 5, 0));
        span.take(new SbpLenta.Period(2026, 2, 0));
        assertThat(List.of(String.valueOf(span.first()), String.valueOf(span.last())))
                .as("a month is finer than a quarter")
                .containsExactly("2026-02", "2026-05");
    }

    @Test
    @DisplayName(
            "вид: итог первым, группа над своими строками, колонка названий на каждый уровень, одинаковое название подряд один раз")
    void rowsOfTheLook() {
        SbpReportLook programs = look("programs");
        assertThat(programs.labelCols())
                .as("two cuts with subtotals: the group stands above, one column")
                .isEqualTo(1);
        assertThat(programs.rows().stream().map(Row::kind).toList())
                .containsExactly("grand", "group", "nested", "nested", "group", "nested");
        assertThat(programs.rows().get(1).labels()).containsExactly("TEST банк Альфа");
        assertThat(programs.rows().get(2).labels()).containsExactly("TEST отделение 1");

        SbpReportLook three = look("three");
        assertThat(three.labelCols()).isEqualTo(2);
        List<Row> nested =
                three.rows().stream().filter(row -> row.kind().equals("nested")).toList();
        assertThat(nested.get(0).shown()).containsExactly("TEST банк Альфа", "TEST отделение 1");
        assertThat(nested.get(1).shown())
                .as("the bank is written once")
                .containsExactly("", "TEST отделение 3 с длинным названием");
        assertThat(nested.get(1).labels()).containsExactly("TEST банк Альфа", "TEST отделение 3 с длинным названием");

        SbpReportLook four = look("four");
        assertThat(four.labelCols()).as("no subtotals: a column for every cut").isEqualTo(4);
        assertThat(four.rows().get(1).shown())
                .containsExactly("P1", "TEST банк Альфа", "TEST отделение 1", "I квартал 2026");
        assertThat(four.rows().get(2).shown()).containsExactly("", "", "", "II квартал 2026");
        assertThat(four.rows().stream().map(Row::kind).distinct().toList()).containsExactly("grand", "plain");

        SbpReportLook miss = look("miss");
        List<String> marked = miss.rows().stream()
                .filter(Row::miss)
                .map(row -> row.kind() + " " + row.labels().getFirst())
                .toList();
        assertThat(marked)
                .as("an empty cell of the branch leaves its bank empty too; a file with no column — not set")
                .containsExactly("group " + EMPTY, "nested " + EMPTY, "group " + UNSET, "nested " + UNSET);
        assertThat(miss.cols().stream().map(Col::label).toList())
                .as("a file with no dates")
                .contains(NO_PERIOD);
    }

    @Test
    @DisplayName(
            "вид: шапка по уровням — без разрезов одна строка, два разреза — первый объединяет свои колонки и подытог")
    void headOfTheLook() {
        SbpReportLook flat = look("flat");
        assertThat(flat.headRows()).isEqualTo(1);
        assertThat(flat.head().stream().map(HeadCell::text).toList())
                .containsExactly("Банк (TEST)", PLAN, FACT + ", в миллионах", "Факт / План, %");

        SbpReportLook months = look("months");
        assertThat(months.headRows()).isEqualTo(2);
        HeadCell label = months.head().getFirst();
        assertThat(label.rowSpan()).as("the head of the labels takes both rows").isEqualTo(2);
        HeadCell january = months.head().get(1);
        assertThat(List.of(january.text(), String.valueOf(january.colSpan()))).containsExactly("Январь 2026", "3");
        assertThat(january.upper()).isFalse();

        SbpReportLook two = look("twocols");
        assertThat(two.headRows()).isEqualTo(3);
        List<HeadCell> top = two.head().stream()
                .filter(cell -> cell.type() == HeadType.GROUP && cell.row() == 0)
                .toList();
        assertThat(top.stream().map(HeadCell::text).toList())
                .containsExactly("P1 · TEST программа первая", "P2 · TEST программа вторая", TOTAL);
        // Four quarters and the subtotal of the program, three values each.
        assertThat(top.get(0).colSpan()).isEqualTo(15);
        assertThat(top.get(0).upper()).as("the first cut has a cut under it").isTrue();
        assertThat(top.get(2).rowSpan())
                .as("the total takes the rows of both cuts")
                .isEqualTo(2);
        List<HeadCell> second = two.head().stream()
                .filter(cell -> cell.type() == HeadType.GROUP && cell.row() == 1)
                .toList();
        assertThat(second.stream().map(HeadCell::text).limit(5).toList())
                .containsExactly("I квартал 2026", "II квартал 2026", "III квартал 2026", "IV квартал 2026", TOTAL);
        assertThat(two.newGroup(5)).as("the second program starts a group").isTrue();
        assertThat(two.newGroup(1)).isFalse();
        assertThat(two.newGroup(10))
                .as("the total of the columns starts one too")
                .isTrue();

        SbpReportLook off = look("twocols-off");
        assertThat(off.cols().stream().noneMatch(Col::sub)).isTrue();
        assertThat(off.head().stream()
                        .filter(cell -> cell.type() == HeadType.GROUP)
                        .map(HeadCell::text)
                        .toList())
                .containsExactly("2026", TOTAL, "P1", "P2");
    }

    @Test
    @DisplayName(
            "вид: количества целые, процент — один знак, отношение — два, число — без знаков, если все числа целые")
    void decimalsOfTheLook() {
        SbpReportLook aggs = look("aggs");
        List<Integer> decimals = new ArrayList<>();
        for (int vi = 0; vi < aggs.valueCount(); vi++) {
            decimals.add(aggs.decimals(vi));
        }
        assertThat(decimals).containsExactly(0, 0, 2, 2, 0, 2, 2, 2, 0, 1, 2);
        assertThat(SbpReportSizes.numberText(49.525, "num", 2))
                .as("a half goes up, as Excel shows it")
                .isEqualTo("49.53");
        assertThat(SbpReportSizes.numberText(-49.525, "num", 2)).isEqualTo("-49.53");
        assertThat(SbpReportSizes.numberText(1234567.4, "num", 0)).isEqualTo("1 234 567");
        assertThat(SbpReportSizes.numberText(97.25, "pct", 1)).isEqualTo("97.3 %");
        assertThat(SbpReportSizes.numberText(null, "num", 2)).isEmpty();

        SbpReportLook twenty = look("twenty");
        int[] widths = twenty.sizes().columnWidths();
        assertThat(widths).hasSize(21);
        for (int vi = 0; vi < twenty.valueCount(); vi++) {
            double longest = 0;
            for (Row row : twenty.rows()) {
                String text =
                        SbpReportSizes.numberText(row.cells().getFirst().get(vi), twenty.kind(vi), twenty.decimals(vi));
                longest = Math.max(longest, SbpReportSizes.textWidth(text, true));
            }
            assertThat((double) widths[1 + vi])
                    .as("no number of a column is cut")
                    .isGreaterThan(longest);
        }
    }

    @Test
    @DisplayName(
            "Excel в стандартном виде: название и период, шапка с объединениями, закрепление, формат по виду показателя, числа как есть")
    void excelOfEveryForm() throws Exception {
        String out = System.getProperty("sbp.look.out");
        for (Form form : forms()) {
            Result result = build(form);
            SbpReportLook look = SbpSavedReportViews.look(result, form.spec(), TEXTS);
            Path file = (out == null ? folder : Files.createDirectories(Path.of(out)))
                    .resolve("TEST-" + form.id() + ".xlsx");
            Files.write(file, SbpReportExcel.write(result, look, "TEST " + form.id(), "Свод"));
            String sheet = entry(file, "xl/worksheets/sheet1.xml");
            String styles = entry(file, "xl/styles.xml");
            int headTop = 2;
            int bodyTop = headTop + look.headRows();
            assertThat(shared(file, sheet))
                    .as(form.id() + ": the name and the line of periods")
                    .contains("TEST " + form.id())
                    .contains(result.periodLine());
            assertThat(sheet)
                    .as(form.id() + ": the head, the total and the labels stay in place")
                    .contains("xSplit=\"" + look.sizes().frozenLabels() + "\"")
                    .contains("ySplit=\"" + (bodyTop + 1) + "\"");
            assertThat(sheet).as(form.id()).contains("showGridLines=\"false\"");
            assertThat(sheet)
                    .as(form.id() + ": the name runs over the table")
                    .contains("<mergeCell ref=\"A1:" + letters(look.width() - 1) + "1\"/>");
            for (HeadCell cell : look.head()) {
                if (cell.colSpan() > 1 || cell.rowSpan() > 1) {
                    String ref = letters(cell.col()) + (headTop + cell.row() + 1) + ":"
                            + letters(cell.col() + cell.colSpan() - 1) + (headTop + cell.row() + cell.rowSpan());
                    assertThat(sheet)
                            .as(form.id() + ": the head cell " + cell.text())
                            .contains("<mergeCell ref=\"" + ref + "\"/>");
                }
            }
            assertThat(styles).as(form.id()).contains("#,##0;[Red]-#,##0").contains("0.0%");
            assertThat(Pattern.compile("<col [^>]*customWidth")
                            .matcher(sheet)
                            .results()
                            .count())
                    .as(form.id() + ": every column has its width")
                    .isEqualTo(look.width());

            // Every number is written whole, to the fifteen digits Excel keeps; a percent as a share.
            Map<String, Double> numbers = numbers(sheet);
            int checked = 0;
            for (int at = 0; at < look.rows().size(); at++) {
                Row row = look.rows().get(at);
                int col = look.labelCols();
                for (List<@Nullable Double> cell : row.cells()) {
                    for (int vi = 0; vi < look.valueCount(); vi++, col++) {
                        Double value = cell.get(vi);
                        Double written = numbers.get(letters(col) + (bodyTop + at + 1));
                        if (value == null) {
                            assertThat(written).as(form.id()).isNull();
                        } else {
                            double wanted = look.kind(vi).equals("pct") ? value / 100 : value;
                            assertThat(written)
                                    .as(form.id())
                                    .isNotNull()
                                    .isCloseTo(wanted, within(Math.abs(wanted) * 1e-14));
                            checked++;
                        }
                    }
                }
            }
            assertThat(checked).as(form.id()).isGreaterThan(0);
        }
    }

    // ---- the count of the test itself

    /** Counts a form straight from the records: what belongs to a row and a column is found by their labels. */
    private static final class Own {
        private final Form form;
        private final List<Rec> seen = new ArrayList<>();
        private final int lastShownMonth;

        Own(Form form) {
            this.form = form;
            boolean counts = form.values().stream().anyMatch(value -> value.t().equals("level"));
            Set<String> measures = new HashSet<>();
            form.values().forEach(value -> measures.add(value.name()));
            int last = 0;
            for (Rec rec : form.records()) {
                boolean inPeriod = form.to() == 0 || (rec.month() > 0 && rec.month() <= form.to());
                if (inPeriod && (counts || measures.contains(rec.measure()))) {
                    seen.add(rec);
                    last = Math.max(last, rec.month());
                }
            }
            this.lastShownMonth = last;
        }

        Set<List<String>> rowTuples() {
            return tuples(form.rows());
        }

        Set<List<String>> colTuples() {
            return tuples(form.cols());
        }

        private Set<List<String>> tuples(List<String> fields) {
            Set<List<String>> all = new LinkedHashSet<>();
            if (fields.isEmpty()) {
                return all;
            }
            for (Rec rec : seen) {
                List<List<String>> grown = List.of(List.of());
                for (String field : fields) {
                    List<List<String>> next = new ArrayList<>();
                    for (List<String> head : grown) {
                        for (String label : labels(field, rec)) {
                            List<String> longer = new ArrayList<>(head);
                            longer.add(label);
                            next.add(longer);
                        }
                    }
                    grown = next;
                }
                all.addAll(grown);
            }
            return all;
        }

        /** The labels of a field a record stands under: one, or with a running total every month from its own on. */
        private Set<String> labels(String field, Rec rec) {
            if (field.equals(F_PROGRAM)) {
                List<String> parts = new ArrayList<>();
                if (form.codes()) {
                    parts.add(rec.program());
                }
                if (form.nameToo()) {
                    parts.add(PROGRAMS.get(rec.program()));
                }
                return Set.of(String.join(" · ", parts));
            }
            String branch = rec.branch();
            if (field.equals(F_BRANCH) || field.equals(F_BANK)) {
                if (branch == null) {
                    return Set.of(UNSET);
                }
                if (branch.isEmpty()) {
                    return Set.of(EMPTY);
                }
                return Set.of(field.equals(F_BRANCH) ? BRANCHES.get(branch) : BANKS.get(BANK_OF.get(branch)));
            }
            int month = rec.month();
            if (month == 0) {
                return Set.of(NO_PERIOD);
            }
            return switch (form.step()) {
                case "year" -> Set.of(String.valueOf(YEAR));
                case "quarter" -> Set.of(QUARTERS[(month - 1) / 3] + " квартал " + YEAR);
                case "ytd" -> {
                    Set<String> running = new LinkedHashSet<>();
                    for (int upTo = month; upTo <= lastShownMonth; upTo++) {
                        running.add(upTo == 1 ? "Январь " + YEAR : "Январь–" + MONTHS[upTo - 1] + " " + YEAR);
                    }
                    yield running;
                }
                default -> Set.of(capital(MONTHS[month - 1]) + " " + YEAR);
            };
        }

        @Nullable
        Double cell(Line line, Col col, int vi) {
            List<Rec> inside = new ArrayList<>();
            for (Rec rec : seen) {
                if (inRow(line, rec) && inCol(col, rec)) {
                    inside.add(rec);
                }
            }
            return inside.isEmpty() ? null : value(form.values().get(vi), inside);
        }

        private boolean inRow(Line line, Rec rec) {
            if (line.kind().equals("total")) {
                return true;
            }
            if (line.kind().equals("sub")) {
                String first = line.labels().getFirst().substring((TOTAL + ": ").length());
                return labels(form.rows().getFirst(), rec).contains(first);
            }
            return under(form.rows(), line.labels(), rec);
        }

        private boolean inCol(Col col, Rec rec) {
            if (col.key().equals(SbpReportBuilder.TOTAL)) {
                return true;
            }
            return under(form.cols().subList(0, col.labels().size()), col.labels(), rec);
        }

        private boolean under(List<String> fields, List<String> wanted, Rec rec) {
            for (int at = 0; at < fields.size(); at++) {
                if (!labels(fields.get(at), rec).contains(wanted.get(at))) {
                    return false;
                }
            }
            return true;
        }

        private @Nullable Double value(V value, List<Rec> inside) {
            if (value.t().equals("ratio")) {
                Double top = value(form.values().get(value.a()), inside);
                Double bottom = value(form.values().get(value.b()), inside);
                return top == null || bottom == null || bottom == 0 ? null : top / bottom * (value.pct() ? 100 : 1);
            }
            if (value.t().equals("level")) {
                if (value.agg().equals("count")) {
                    // The rows of files, not their numbers: a row of the plan holds the numbers of all its months
                    // (a program and a branch), a row of the fact holds one number.
                    Set<String> planRows = new HashSet<>();
                    int factRows = 0;
                    for (Rec rec : inside) {
                        if (rec.measure().equals(PLAN)) {
                            planRows.add(rec.program() + "|" + rec.branch());
                        } else {
                            factRows++;
                        }
                    }
                    return (double) (planRows.size() + factRows);
                }
                Set<String> different = new HashSet<>();
                for (Rec rec : inside) {
                    String code = value.dim().equals(F_PROGRAM) ? rec.program() : rec.branch();
                    if (code != null && !code.isEmpty()) {
                        different.add(code);
                    }
                }
                return (double) different.size();
            }
            List<Double> numbers = inside.stream()
                    .filter(rec -> rec.measure().equals(value.name()))
                    .map(Rec::value)
                    .toList();
            if (numbers.isEmpty()) {
                return null;
            }
            double sum = 0;
            double max = Double.NEGATIVE_INFINITY;
            double min = Double.POSITIVE_INFINITY;
            for (double number : numbers) {
                sum += number;
                max = Math.max(max, number);
                min = Math.min(min, number);
            }
            return switch (value.agg()) {
                case "count" -> (double) numbers.size();
                case "avg" -> sum / numbers.size() / value.div();
                case "max" -> max / value.div();
                case "min" -> min / value.div();
                default -> sum / value.div();
            };
        }
    }

    // ---- helpers

    static Result build(Form form) {
        List<Loaded> loads = form.example() ? WITH_EXAMPLE : MAIN;
        return new SbpReportBuilder(SbpReportFixtures.snapshot(books, loads), form.spec(), TEXTS).build();
    }

    private static SbpReportLook look(String id) {
        Form form =
                forms().stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
        return SbpSavedReportViews.look(build(form), form.spec(), TEXTS);
    }

    private static String pad(int month) {
        return (month < 10 ? "0" : "") + month;
    }

    private static String capital(String word) {
        return word.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + word.substring(1);
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int at = 0; at < pairs.length; at += 2) {
            map.put(pairs[at], pairs[at + 1]);
        }
        return map;
    }

    /** The letters of a column of a sheet, from 0: A, B … Z, AA. */
    static String letters(int col) {
        StringBuilder out = new StringBuilder();
        for (int at = col + 1; at > 0; at = (at - 1) / 26) {
            out.insert(0, (char) ('A' + (at - 1) % 26));
        }
        return out.toString();
    }

    private static String entry(Path file, String name) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            return entry == null ? "" : new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The texts of a sheet: written in place or kept in the table of shared strings. */
    private static String shared(Path file, String sheet) throws Exception {
        // The library writes a letter that is not Latin by its number.
        Matcher letter = Pattern.compile("&#x([0-9a-fA-F]+);").matcher(sheet + entry(file, "xl/sharedStrings.xml"));
        return letter.replaceAll(
                found -> Matcher.quoteReplacement(Character.toString(Integer.parseInt(found.group(1), 16))));
    }

    /** The numbers of a sheet by their cells. */
    private static Map<String, Double> numbers(String sheet) {
        Map<String, Double> numbers = new HashMap<>();
        Matcher cell = Pattern.compile("<c r=\"([A-Z]+\\d+)\"[^>]* t=\"n\"><v>([^<]+)</v></c>")
                .matcher(sheet);
        while (cell.find()) {
            numbers.put(cell.group(1), Double.parseDouble(cell.group(2)));
        }
        return numbers;
    }

    private interface Fill {
        void fill(Worksheet sheet);
    }

    private static void write(Path file, String sheetName, Fill fill) throws Exception {
        try (OutputStream out = Files.newOutputStream(file)) {
            Workbook book = new Workbook(out, "sbp-test", "1.0");
            fill.fill(book.newWorksheet(sheetName));
            book.finish();
        }
    }
}
