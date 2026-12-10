package com.smartup24.cms.instance.sbp.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportFixtures.Left;
import com.smartup24.cms.instance.sbp.reports.SbpReportFixtures.Loaded;
import com.smartup24.cms.instance.sbp.reports.SbpReportFixtures.Read;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.ExplainPart;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Line;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.DimLine;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.FieldView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.ScreenView;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.SourceView;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The count of reports on small TEST files of its own: a plan by months in the header, a fact by dates with
 * contract numbers and two district columns, and a newer fact file of the same form.
 */
class SbpReportEngineTest {

    private static final long BANK = 1;
    private static final long BRANCH = 2;
    private static final long DISTRICT = 3;
    private static final long ROLE_TO = 31;
    private static final String TO_BANK = "21";
    /** The link a person marks at a column of branches: the bank of the branch, a field named as its book. */
    private static final Link BANK_OF_BRANCH = new Link(List.of(TO_BANK), BANK, 0);

    private static final String DIM_BANK = "1";
    private static final String DIM_BRANCH = "2";
    private static final String DIM_DISTRICT = "3";
    private static final String DIM_DISTRICT_TO = "3:31";
    private static final long PLAN = 10;
    private static final long FACT = 11;
    private static final long FACT_NEW = 12;
    private static final String PLAN_MEASURE = "режа";
    private static final String FACT_MEASURE = "суммаси";
    private static final String CONTRACT = "Шартнома рақами";
    private static final long PLAN_YEAR = 13;
    private static final String PLAN_YEAR_FILE = "TEST план на год.xlsx";
    /** The form of the files whose sum a person renamed. */
    private static final long RENAMED_FORM = 20;

    private static final String RENAMED_SUM = "Сумма выдачи";
    private static final String RENAMED_FACT = "Факт выдачи (TEST)";
    private static final String RENAMED_CONTRACT = "Номер договора (TEST)";
    private static final List<String> MONTH_NAMES = List.of(
            "Январь",
            "Февраль",
            "Март",
            "Апрель",
            "Май",
            "Июнь",
            "Июль",
            "Август",
            "Сентябрь",
            "Октябрь",
            "Ноябрь",
            "Декабрь");

    @TempDir
    static Path folder;

    private static SbpBooks books;
    private static Loaded plan;
    private static Loaded fact;
    private static Loaded factNew;
    private static Loaded planYear;
    private static final SbpReportTexts TEXTS = SbpReportFixtures.russian();

    @BeforeAll
    static void files() throws Exception {
        books = new SbpBooks(List.of(
                new Book(
                        BANK,
                        "Банк (TEST)",
                        10,
                        "",
                        false,
                        List.of(),
                        List.of(
                                new BookRow("B1", "TEST банк Альфа", Map.of()),
                                new BookRow("B2", "TEST банк Бета", Map.of())),
                        List.of()),
                new Book(
                        BRANCH,
                        "Отделение (TEST)",
                        10,
                        "",
                        false,
                        List.of(new BookCol(TO_BANK, "Банк", Kind.REF, BANK)),
                        List.of(
                                new BookRow("F1", "TEST отделение 1", Map.of(TO_BANK, "B1")),
                                new BookRow("F2", "TEST отделение 2", Map.of(TO_BANK, "B2")),
                                new BookRow("F3", "TEST отделение 3", Map.of(TO_BANK, "B1"))),
                        List.of()),
                new Book(
                        DISTRICT,
                        "Округ (TEST)",
                        10,
                        "где выдан",
                        true,
                        List.of(),
                        List.of(
                                new BookRow("R1", "TEST округ Север", Map.of()),
                                new BookRow("R2", "TEST округ Юг", Map.of())),
                        List.of(new BookRole(ROLE_TO, "куда выдан")))));

        Path planFile = folder.resolve("TEST план 2026.xlsx");
        write(planFile, "План", sheet -> {
            sheet.value(0, 0, "Отделение");
            sheet.value(0, 1, "Январь");
            sheet.value(0, 2, "Февраль");
            sheet.value(1, 1, PLAN_MEASURE);
            sheet.value(1, 2, PLAN_MEASURE);
            sheet.range(0, 0, 1, 0).merge();
            row(sheet, 2, "F1", 100, 200);
            row(sheet, 3, "F2", 300, 400);
        });
        plan = planLoad(UnaryOperator.identity());

        Path factFile = folder.resolve("TEST факт.xlsx");
        write(factFile, "Факт", sheet -> {
            factHead(sheet);
            fact(sheet, 1, "F1", LocalDate.of(2026, 1, 15), 50, "K-1", "R1", "R2");
            fact(sheet, 2, "F1", LocalDate.of(2026, 1, 20), 30, "K-2", "R1", "R2");
            fact(sheet, 3, "F2", LocalDate.of(2026, 2, 5), 120, "K-3", null, "R1");
            fact(sheet, 4, "F9", LocalDate.of(2026, 2, 6), 999, "K-9", "R1", "R1");
            fact(sheet, 5, "F2", LocalDate.of(2026, 2, 10), 80, "K-3", "R2", "R1");
        });
        fact = factLoad(FACT, factFile, "TEST факт.xlsx", Instant.parse("2026-03-02T10:00:00Z"));

        Path newFile = folder.resolve("TEST факт (новый).xlsx");
        write(newFile, "Факт", sheet -> {
            factHead(sheet);
            fact(sheet, 1, "F1", LocalDate.of(2026, 2, 3), 500, "K-7", "R1", "R1");
        });
        factNew = factLoad(FACT_NEW, newFile, "TEST факт (новый).xlsx", Instant.parse("2026-03-05T10:00:00Z"));

        Path yearFile = folder.resolve(PLAN_YEAR_FILE);
        write(yearFile, "План", sheet -> {
            sheet.value(0, 0, "Отделение");
            sheet.range(0, 0, 1, 0).merge();
            sheet.value(2, 0, "F1");
            sheet.value(3, 0, "F3");
            for (int month = 1; month <= MONTH_NAMES.size(); month++) {
                sheet.value(0, month, MONTH_NAMES.get(month - 1));
                sheet.value(1, month, PLAN_MEASURE);
                sheet.value(2, month, 10 * month);
                sheet.value(3, month, 20 * month);
            }
        });
        Map<String, Left> yearColumns = new HashMap<>();
        yearColumns.put("A", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(BANK_OF_BRANCH));
        for (int month = 1; month <= MONTH_NAMES.size(); month++) {
            yearColumns.put(String.valueOf((char) ('A' + month)), Left.of(SbpColumns.ROLE_NUM));
        }
        Header planHeader = new Header(0, 1, 0);
        planYear = SbpReportFixtures.load(
                PLAN_YEAR,
                PLAN_YEAR_FILE,
                "План",
                planHeader,
                SbpReportFixtures.read(yearFile, "План", planHeader, yearColumns, books),
                Instant.parse("2026-03-01T12:00:00Z"),
                PLAN_YEAR,
                null,
                List.of(),
                books);
    }

    @Test
    @DisplayName(
            "«строки данных»: строка файла считается за одну, сколько бы чисел в ней ни было — в ячейке, в «Итого» и в промежуточном итоге")
    void rowsOfDataCountRowsOfFilesNotNumbers() {
        // A row of the fact holds two numbers (the sum and the contract), a row of the year plan holds twelve.
        Spec byBranch = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(
                        rowsOf(DIM_BANK),
                        new Value("level", null, "uniq", null, DIM_BANK, null, null, null),
                        new Value("measure", PLAN_MEASURE, "count", 1, null, null, null, null),
                        new Value("measure", CONTRACT, "count", 1, null, null, null, null)),
                List.of());
        Result result = build(List.of(fact, planYear), byBranch);

        assertThat(result.values().getFirst()).isEqualTo("строк: Банк (TEST)");
        assertThat(cells(result, "F1"))
                .as("two rows of the fact and one row of the plan; the count of a measure still counts numbers")
                .containsExactly(3d, 1d, 12d, 2d);
        assertThat(cells(result, "F2")).containsExactly(2d, 1d, null, 2d);
        assertThat(cells(result, "F3")).containsExactly(1d, 1d, 12d, null);
        assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(6d, 2d, 24d, 4d);
        assertThat(result.usedFileRows()).as("the rows of files in the report").isEqualTo(6);

        Result nested = build(
                List.of(fact, planYear),
                spec(List.of(level(DIM_BANK), level(DIM_BRANCH)), List.of(), List.of(rowsOf(DIM_BRANCH)), List.of()));
        assertThat(nested.lines()).extracting("kind").containsExactly("total", "row", "row", "sub", "row", "sub");
        assertThat(nested.lines())
                .extracting(line -> line.cells().getFirst().getFirst())
                .as("the total, F1, F3, the subtotal of the first bank, F2, the subtotal of the second bank")
                .containsExactly(6d, 3d, 1d, 4d, 2d, 2d);

        Result march = build(
                List.of(fact, planYear),
                spec(
                        List.of(level(DIM_BRANCH)),
                        List.of(),
                        List.of(rowsOf(DIM_BANK)),
                        List.of(new Filter("period", null, null, "2026-02", "2026-03"))));
        assertThat(cells(march, "F1"))
                .as("the row of the plan: two of its numbers pass the filter")
                .containsExactly(1d);
        assertThat(cells(march, "F2")).containsExactly(2d);
        assertThat(cells(march, SbpReportBuilder.TOTAL)).containsExactly(4d);
    }

    @Test
    @DisplayName(
            "«строки данных» с периодом в колонках: строка файла считается один раз в каждой ячейке, куда попала, и один раз в «Итого»")
    void rowsOfDataCountOnceInEveryCellOfPeriods() {
        List<Field> rows = List.of(level(DIM_BRANCH));
        List<Field> cols = List.of(period());
        List<Value> values = List.of(rowsOf(DIM_BANK));

        Result months =
                build(List.of(fact, planYear), new Spec(rows, cols, values, List.of(), Map.of(), "month", true, true));
        assertThat(months.cols()).hasSize(13);
        assertThat(months.cols().getLast().key()).isEqualTo(SbpReportBuilder.TOTAL);
        assertThat(cells(months, "F1")).containsExactly(3d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 3d);
        assertThat(cells(months, "F2"))
                .containsExactly(null, 2d, null, null, null, null, null, null, null, null, null, null, 2d);
        assertThat(cells(months, "F3")).containsExactly(1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d);
        assertThat(cells(months, SbpReportBuilder.TOTAL))
                .containsExactly(4d, 4d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 6d);

        Result running =
                build(List.of(fact, planYear), new Spec(rows, cols, values, List.of(), Map.of(), "ytd", true, true));
        assertThat(cells(running, "F1"))
                .as("a running total: the rows of January stand in every month after it, once in each")
                .containsExactly(3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d, 3d);
        assertThat(cells(running, "F2")).containsExactly(null, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d, 2d);
        assertThat(cells(running, "F3")).containsExactly(1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d, 1d);
        assertThat(cells(running, SbpReportBuilder.TOTAL))
                .containsExactly(4d, 6d, 6d, 6d, 6d, 6d, 6d, 6d, 6d, 6d, 6d, 6d, 6d);
    }

    @Test
    @DisplayName(
            "«строки данных», «из чего сложилось»: в списке строки файлов, каждая один раз, и их столько же, сколько в ячейке")
    void rowsOfDataExplainListsRowsOfFiles() {
        Spec spec = spec(List.of(level(DIM_BRANCH)), List.of(), List.of(rowsOf(DIM_BANK)), List.of());
        Snapshot data = SbpReportFixtures.snapshot(books, List.of(fact, planYear));
        SbpReportBuilder builder = new SbpReportBuilder(data, SbpReportSpec.clean(spec), TEXTS);
        Result result = builder.build();

        List<ExplainPart> parts = builder.explain(result, "F1", SbpReportBuilder.TOTAL, 0);
        assertThat(parts).isNotNull();
        assertThat(parts).hasSize(1);
        assertThat(parts.getFirst().n()).isEqualTo(3);
        assertThat(parts.getFirst().rows()).extracting("rowNo").containsExactly(2, 3, 3);
        assertThat(parts.getFirst().rows())
                .extracting("file")
                .containsExactly("TEST факт.xlsx", "TEST факт.xlsx", PLAN_YEAR_FILE);
    }

    @Test
    @DisplayName("план по месяцам из шапки: строки, колонки-месяцы, итог сверху и итог по колонкам")
    void planByMonthsOfHeader() {
        Result result = build(
                List.of(plan),
                spec(List.of(level(DIM_BRANCH)), List.of(period()), List.of(measure(PLAN_MEASURE)), List.of()));

        assertThat(result.error()).isNull();
        assertThat(result.cols()).extracting("label").containsExactly("Январь 2026", "Февраль 2026", "Итого");
        assertThat(result.lines()).extracting("kind").containsExactly("total", "row", "row");
        assertThat(result.lines().get(0).labels()).containsExactly("Итого");
        assertThat(cells(result, "F1")).containsExactly(100d, 200d, 300d);
        assertThat(cells(result, "F2")).containsExactly(300d, 400d, 700d);
        assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(400d, 600d, 1000d);
        assertThat(result.loadedFileRows()).isEqualTo(2);
        assertThat(result.usedFileRows()).isEqualTo(2);
    }

    @Test
    @DisplayName("план и факт из разных файлов в одной строке, отношение факта к плану в процентах")
    void planFactAndRatio() {
        Spec spec = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(
                        measure(PLAN_MEASURE),
                        measure(FACT_MEASURE),
                        new Value("ratio", null, null, null, null, 1, 0, true)),
                List.of());
        Result result = build(List.of(fact, plan), spec);

        assertThat(result.values()).containsExactly("режа", "суммаси", "суммаси / режа, %");
        assertThat(cells(result, "F1")).containsExactly(300d, 80d, 80d / 300 * 100);
        assertThat(cells(result, "F2")).containsExactly(700d, 200d, 200d / 700 * 100);
        assertThat(cells(result, SbpReportBuilder.TOTAL).get(2)).isCloseTo(28d, within(1e-9));
        assertThat(use(result, FACT).used)
                .as("the row with a code the book has not is not in the ribbon")
                .isEqualTo(4);
        assertThat(result.loadedFileRows()).isEqualTo(6);
    }

    @Test
    @DisplayName("номер договора считается разными значениями, а не суммой; «счёт» — строками")
    void contractsAreCountedDistinct() {
        Spec spec = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(
                        new Value("measure", CONTRACT, "uniq", 1, null, null, null, null),
                        new Value("measure", CONTRACT, "count", 1, null, null, null, null)),
                List.of());
        Result result = build(List.of(fact), spec);

        assertThat(cells(result, "F1")).containsExactly(2d, 2d);
        assertThat(cells(result, "F2")).as("one contract in two rows").containsExactly(1d, 2d);
        assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(3d, 4d);
        assertThat(result.values().get(0)).isEqualTo(CONTRACT + ", разных");
    }

    @Test
    @DisplayName("разрез по связи справочников: банк берётся из отделения, названия — из справочника")
    void cutThroughLinkOfBooks() {
        Result result = build(
                List.of(fact, plan),
                spec(
                        List.of(level(DIM_BANK)),
                        List.of(),
                        List.of(measure(PLAN_MEASURE), measure(FACT_MEASURE)),
                        List.of()));

        assertThat(labels(result)).containsExactly("Итого", "TEST банк Альфа", "TEST банк Бета");
        assertThat(cells(result, "B1")).containsExactly(300d, 80d);
        assertThat(cells(result, "B2")).containsExactly(700d, 200d);
        assertThat(use(result, PLAN).paths.get(DIM_BANK).key()).isEqualTo("A>" + TO_BANK);
    }

    @Test
    @DisplayName(
            "файл без колонки разреза не пропадает: его числа в строке «(не указано)», над таблицей предупреждение")
    void loadWithoutColumnGoesToNotSet() {
        Result result = build(
                List.of(fact, plan),
                spec(
                        List.of(level(DIM_DISTRICT)),
                        List.of(),
                        List.of(measure(PLAN_MEASURE), measure(FACT_MEASURE)),
                        List.of()));

        assertThat(labels(result))
                .containsExactly("Итого", "TEST округ Север", "TEST округ Юг", "(пусто)", "(не указано)");
        assertThat(cells(result, "R1")).containsExactly(null, 80d);
        assertThat(cells(result, "__empty")).containsExactly(null, 120d);
        assertThat(cells(result, "__unset")).containsExactly(1000d, null);
        assertThat(result.lines().get(4).miss()).isTrue();
        assertThat(result.warnings()).hasSize(1);
        assertThat(result.warnings().getFirst())
                .contains("TEST план 2026.xlsx")
                .contains("где выдан")
                .contains("(не указано)");
        assertThat(use(result, PLAN).unsetRows).hasSize(2);
    }

    @Test
    @DisplayName(
            "«строк данных» в строке «(не указано)»: у файла без колонки разреза считать нечего — ячейка пустая, а не 0")
    void rowsOfDataAreEmptyWhereNoRowIsCounted() {
        // The plan has no column of districts: its numbers stand in the row "not set", and no row of it is counted
        // over the districts. The fact has one, its rows are counted where they stand.
        Result result = build(
                List.of(fact, plan),
                spec(
                        List.of(level(DIM_DISTRICT)),
                        List.of(),
                        List.of(
                                measure(PLAN_MEASURE),
                                rowsOf(DIM_DISTRICT),
                                new Value("level", null, "uniq", null, DIM_DISTRICT, null, null, null),
                                new Value("ratio", null, null, null, null, 1, 0, false)),
                        List.of()));

        assertThat(labels(result))
                .containsExactly("Итого", "TEST округ Север", "TEST округ Юг", "(пусто)", "(не указано)");
        assertThat(cells(result, "__unset"))
                .as("the sum of the plan stands, the counts over the districts have nothing to count: empty, not 0;"
                        + " the ratio of the rows to the plan is empty with them")
                .containsExactly(1000d, null, null, null);
        assertThat(cells(result, "R1")).containsExactly(null, 2d, 1d, null);
        assertThat(cells(result, "R2")).containsExactly(null, 1d, 1d, null);
        assertThat(cells(result, "__empty"))
                .as("a counted row with an empty district: one row, no district among the different ones")
                .containsExactly(null, 1d, 0d, null);
        assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(1000d, 4d, 2d, 4d / 1000d);
    }

    @Test
    @DisplayName("фильтр по разрезу отбрасывает файл без колонки и говорит об этом; фильтр по периоду оставляет месяцы")
    void filters() {
        Spec byDistrict = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(measure(PLAN_MEASURE), measure(FACT_MEASURE)),
                List.of(new Filter("level", DIM_DISTRICT, List.of("R1"), null, null)));
        Result filtered = build(List.of(fact, plan), byDistrict);
        assertThat(cells(filtered, SbpReportBuilder.TOTAL)).containsExactly(null, 80d);
        assertThat(use(filtered, PLAN).lostRows).hasSize(2);
        assertThat(filtered.warnings().getFirst()).contains("TEST план 2026.xlsx");

        Spec february = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(measure(PLAN_MEASURE), measure(FACT_MEASURE)),
                List.of(new Filter("period", null, null, "2026-02", "2026-02")));
        Result month = build(List.of(fact, plan), february);
        assertThat(cells(month, SbpReportBuilder.TOTAL)).containsExactly(600d, 200d);
        assertThat(use(month, FACT).skipped).isEqualTo(4);
    }

    @Test
    @DisplayName("шаг периода: месяцы, кварталы, годы и нарастающий итог по месяцам")
    void periodSteps() {
        List<Field> rows = List.of(period());
        List<Value> values = List.of(measure(FACT_MEASURE));

        Result months =
                build(List.of(fact), new Spec(rows, List.of(), values, List.of(), Map.of(), "month", true, true));
        assertThat(labels(months)).containsExactly("Итого", "Январь 2026", "Февраль 2026");

        Result quarters =
                build(List.of(fact), new Spec(rows, List.of(), values, List.of(), Map.of(), "quarter", true, true));
        assertThat(labels(quarters)).containsExactly("Итого", "I квартал 2026");
        assertThat(cells(quarters, "2026-Q1")).containsExactly(280d);

        Result years = build(List.of(fact), new Spec(rows, List.of(), values, List.of(), Map.of(), "year", true, true));
        assertThat(labels(years)).containsExactly("Итого", "2026");

        Result running =
                build(List.of(fact), new Spec(rows, List.of(), values, List.of(), Map.of(), "ytd", true, true));
        assertThat(labels(running)).containsExactly("Итого", "Январь 2026", "Январь–февраль 2026");
        assertThat(cells(running, "2026-01")).containsExactly(80d);
        assertThat(cells(running, "2026-02")).containsExactly(280d);
        assertThat(cells(running, SbpReportBuilder.TOTAL))
                .as("the total is the sum of the year, not the sum of the running totals")
                .containsExactly(280d);
    }

    @Test
    @DisplayName("нарастающий итог: в «Итого» и в промежуточный итог строка файла входит один раз")
    void runningTotalCountsOnceInTotals() {
        List<Value> values = List.of(measure(PLAN_MEASURE));
        Result across = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH)), List.of(period()), values, List.of(), Map.of(), "ytd", true, true));
        assertThat(across.cols()).extracting("label").containsExactly("Январь 2026", "Январь–февраль 2026", "Итого");
        assertThat(cells(across, "F1")).containsExactly(100d, 300d, 300d);
        assertThat(cells(across, SbpReportBuilder.TOTAL)).containsExactly(400d, 1000d, 1000d);

        Result down = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH), period()),
                        List.of(),
                        values,
                        List.of(),
                        Map.of(),
                        "ytd",
                        true,
                        true));
        List<Line> subtotals =
                down.lines().stream().filter(line -> line.kind().equals("sub")).toList();
        assertThat(subtotals).hasSize(2);
        assertThat(subtotals.get(0).cells().getFirst())
                .as("the plan of F1 for the year")
                .containsExactly(300d);
        assertThat(subtotals.get(1).cells().getFirst()).containsExactly(700d);
        assertThat(cells(down, SbpReportBuilder.TOTAL)).containsExactly(1000d);
    }

    @Test
    @DisplayName(
            "две строки с одинаковой подписью остаются двумя группами: у каждой свои строки и один промежуточный итог")
    void rowsSignedAlikeStayTogether() throws Exception {
        Path file = folder.resolve("TEST факт (два отделения).xlsx");
        write(file, "Факт", sheet -> {
            factHead(sheet);
            fact(sheet, 1, "F1", LocalDate.of(2026, 1, 10), 10, "K-21", "R1", "R1");
            fact(sheet, 2, "F3", LocalDate.of(2026, 1, 11), 20, "K-22", "R1", "R1");
            fact(sheet, 3, "F1", LocalDate.of(2026, 2, 10), 30, "K-23", "R1", "R1");
            fact(sheet, 4, "F3", LocalDate.of(2026, 2, 11), 40, "K-24", "R1", "R1");
        });
        Loaded two = factLoad(13, file, "TEST факт (два отделения).xlsx", Instant.parse("2026-03-06T10:00:00Z"));
        // Both branches are signed with the name of their bank: the same sign for two rows of the book.
        Level byBank = new Level(List.of(TO_BANK), null, null, null);
        Result result = build(
                List.of(two),
                new Spec(
                        List.of(level(DIM_BRANCH), period()),
                        List.of(),
                        List.of(measure(FACT_MEASURE)),
                        List.of(),
                        Map.of(DIM_BRANCH, byBank),
                        "month",
                        true,
                        true));

        assertThat(result.lines())
                .extracting("kind")
                .containsExactly("total", "row", "row", "sub", "row", "row", "sub");
        assertThat(result.lines()).extracting(line -> line.labels().getFirst()).contains("TEST банк Альфа");
        assertThat(result.lines().get(3).cells().getFirst())
                .as("the subtotal of F1")
                .containsExactly(40d);
        assertThat(result.lines().get(6).cells().getFirst())
                .as("the subtotal of F3")
                .containsExactly(60d);
    }

    @Test
    @DisplayName(
            "новый файл той же формы заменяет старый в тех месяцах, которые в нём есть; остальные месяцы старого остаются")
    void newerFileShadowsOlderByMonths() {
        Result result = build(
                List.of(factNew, fact), spec(List.of(period()), List.of(), List.of(measure(FACT_MEASURE)), List.of()));

        assertThat(cells(result, "2026-01"))
                .as("January is in the older file only")
                .containsExactly(80d);
        assertThat(cells(result, "2026-02"))
                .as("February is taken from the newer file")
                .containsExactly(500d);
        assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(580d);

        ScreenView screen = screen(
                List.of(factNew, fact), spec(List.of(period()), List.of(), List.of(measure(FACT_MEASURE)), List.of()));
        SourceView older = screen.sources().list().get(1);
        assertThat(older.shadow()).contains("Февраль 2026").contains("TEST факт (новый).xlsx");
        assertThat(screen.sources().list().get(0).shadow()).isNull();
    }

    @Test
    @DisplayName(
            "колонку с суммой переименовали: месяц по-прежнему из шапки файла — суммы каждого месяца формы на месте, «без периода» нет")
    void renamedColumnKeepsMonthOfHeader() throws Exception {
        // As the wizard keeps it ("the months of the header"), and as the program chooses when nothing is kept.
        for (@Nullable String periodSource : Arrays.asList(SbpCheck.PERIOD_HEADER, null)) {
            // Two files of one form, each the month on the floor over the sum; a person renamed the sum in both.
            Loaded september =
                    renamedMonthLoad(20, "Сентябрь", 100, Instant.parse("2026-10-01T10:00:00Z"), periodSource);
            Loaded october = renamedMonthLoad(21, "Октябрь", 10, Instant.parse("2026-11-01T10:00:00Z"), periodSource);
            assertThat(september.source().columns().get(1).name()).isEqualTo(RENAMED_SUM);
            assertThat(september.source().columns().get(1).fileName()).isEqualTo("Сентябрь 2026 / Сумма выдачи, тыс.");

            Result result = build(
                    List.of(october, september),
                    spec(List.of(period()), List.of(), List.of(measure(RENAMED_SUM)), List.of()));

            assertThat(result.lines())
                    .extracting("key")
                    .as("every month of the form, no line «without a period»; kept source " + periodSource)
                    .containsExactly(SbpReportBuilder.TOTAL, "2026-09", "2026-10");
            assertThat(cells(result, "2026-09"))
                    .as("the older file is not shadowed: its month is not in the newer one")
                    .containsExactly(300d);
            assertThat(cells(result, "2026-10")).containsExactly(30d);
            assertThat(cells(result, SbpReportBuilder.TOTAL)).containsExactly(330d);
        }
    }

    @Test
    @DisplayName(
            "переименованы все колонки файлов — связи, дата, суммы без месяца в названии, номер документа: отчёт по каждому полю и периоду тот же")
    void renamingEveryColumnChangesNoReport() {
        Instant factWhen = Instant.parse("2026-03-02T10:00:00Z");
        Instant newWhen = Instant.parse("2026-03-05T10:00:00Z");
        List<Loaded> asIs = List.of(factNew, fact, plan);
        List<Loaded> renamed = List.of(
                factLoad(
                        FACT_NEW,
                        folder.resolve("TEST факт (новый).xlsx"),
                        "TEST факт (новый).xlsx",
                        newWhen,
                        SbpReportEngineTest::renamedEvery),
                factLoad(
                        FACT,
                        folder.resolve("TEST факт.xlsx"),
                        "TEST факт.xlsx",
                        factWhen,
                        SbpReportEngineTest::renamedEvery),
                planLoad(SbpReportEngineTest::renamedEvery));
        for (Loaded load : renamed) {
            assertThat(load.source().columns())
                    .as("every column with a header has a name other than its header")
                    .filteredOn(column -> !column.hidden() && !column.fileName().isEmpty())
                    .isNotEmpty()
                    .allSatisfy(column -> assertThat(column.name()).isNotEqualTo(column.fileName()));
        }
        assertThat(renamed.get(2).source().columns())
                .as("the sums of the plan lost the month of their header, as in the complaint of row 6.12")
                .filteredOn(column -> column.role().equals(SbpColumns.ROLE_NUM))
                .extracting(Column::fileName, Column::name)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Январь / " + PLAN_MEASURE, PLAN_MEASURE),
                        org.assertj.core.groups.Tuple.tuple("Февраль / " + PLAN_MEASURE, PLAN_MEASURE));
        List<Value> valuesAsIs = values(FACT_MEASURE, CONTRACT);
        List<Value> valuesRenamed = values(RENAMED_FACT, RENAMED_CONTRACT);
        List<Field> wholeFile = List.of();
        List<List<Field>> rows = new ArrayList<>();
        rows.add(List.of(period()));
        for (String dim : List.of(DIM_BANK, DIM_BRANCH, DIM_DISTRICT, DIM_DISTRICT_TO)) {
            rows.add(List.of(level(dim), period()));
        }
        Filter onlyF1 = new Filter("level", DIM_BRANCH, List.of("F1"), null, null);
        for (List<Field> on : rows) {
            for (List<Filter> filters : List.of(List.<Filter>of(), List.of(onlyF1))) {
                Result before = build(asIs, spec(on, wholeFile, valuesAsIs, filters));
                assertThat(before.lines()).as("the report holds rows: " + on).hasSizeGreaterThan(1);
                assertThat(build(renamed, spec(on, wholeFile, valuesRenamed, filters))
                                .lines())
                        .as("the same rows, labels and numbers after renaming: " + on + ", filters " + filters)
                        .usingRecursiveComparison()
                        .isEqualTo(before.lines());
            }
        }
        Result months = build(asIs, spec(rows.getFirst(), wholeFile, valuesAsIs, List.of()));
        assertThat(months.lines())
                .extracting("key")
                .as("the months of the plan come from its header, of the facts from their date column")
                .contains("2026-01", "2026-02");
        assertThat(cells(months, SbpReportBuilder.TOTAL))
                .as("plan, fact, different contracts, rows of data: no value of the comparison is empty")
                .doesNotContainNull()
                .doesNotContain(0d);
    }

    @Test
    @DisplayName(
            "два названия у одного справочника: «где выдан» и «куда выдан» — разные поля отчёта, в «Полях» простым списком")
    void rolesOfOneBook() {
        Result where = build(
                List.of(fact),
                spec(List.of(level(DIM_DISTRICT)), List.of(), List.of(measure(FACT_MEASURE)), List.of()));
        Result whereTo = build(
                List.of(fact),
                spec(List.of(level(DIM_DISTRICT_TO)), List.of(), List.of(measure(FACT_MEASURE)), List.of()));
        assertThat(cells(where, "R1")).containsExactly(80d);
        assertThat(cells(whereTo, "R1")).containsExactly(200d);
        assertThat(cells(whereTo, "R2")).containsExactly(80d);

        ScreenView screen = screen(List.of(fact), SbpReportSpec.Spec.empty());
        List<FieldView> districts = screen.fields().stream()
                .filter(field -> field.dim() != null && field.dim().startsWith(DIM_DISTRICT))
                .toList();
        assertThat(districts)
                .as("two names are given to columns of the book: two fields, the one named at the book first")
                .extracting("dim")
                .containsExactly(DIM_DISTRICT, DIM_DISTRICT_TO);
        assertThat(districts).extracting("name").containsExactly("где выдан", "куда выдан");
        assertThat(districts)
                .as("the fields stand in one plain list")
                .extracting("sub")
                .containsOnly(false);
        assertThat(districts.get(0).roleText())
                .as("the book of a field is told beside its name")
                .isEqualTo("Округ (TEST)");
        assertThat(screen.fields().stream().map(FieldView::dim).toList())
                .as("no field of a book without a name of its own, and none the files are not tied to")
                .doesNotContain(DIM_DISTRICT + ":all");
    }

    @Test
    @DisplayName("подпись и порядок разреза: код и название, порядок по коду, одинаковые подписи — одна строка")
    void signsAndOrder() {
        Level byCode = new Level(List.of("code", "name"), "code", null, null);
        Result signed = build(
                List.of(fact),
                new Spec(
                        List.of(level(DIM_BRANCH)),
                        List.of(),
                        List.of(measure(FACT_MEASURE)),
                        List.of(),
                        Map.of(DIM_BRANCH, byCode),
                        "month",
                        true,
                        true));
        assertThat(labels(signed)).containsExactly("Итого", "F1 · TEST отделение 1", "F2 · TEST отделение 2");

        Level byBank = new Level(List.of(TO_BANK), null, true, null);
        Result merged = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH)),
                        List.of(),
                        List.of(measure(PLAN_MEASURE)),
                        List.of(),
                        Map.of(DIM_BRANCH, byBank),
                        "month",
                        true,
                        true));
        assertThat(labels(merged)).containsExactly("Итого", "TEST банк Альфа", "TEST банк Бета");
    }

    @Test
    @DisplayName("два разреза на строках: промежуточный итог по первому; без него — только строки")
    void subtotalsOfFirstCut() {
        Spec two =
                spec(List.of(level(DIM_BANK), level(DIM_BRANCH)), List.of(), List.of(measure(PLAN_MEASURE)), List.of());
        Result grouped = build(List.of(plan), two);
        assertThat(grouped.lines()).extracting("kind").containsExactly("total", "row", "sub", "row", "sub");
        assertThat(grouped.lines().get(2).labels()).containsExactly("Итого: TEST банк Альфа", "");
        assertThat(grouped.lines().get(2).cells().getFirst()).containsExactly(300d);

        Result flat = build(
                List.of(plan),
                new Spec(two.rows(), two.cols(), two.values(), two.filters(), Map.of(), "month", false, true));
        assertThat(flat.lines()).extracting("kind").containsExactly("total", "row", "row");
    }

    @Test
    @DisplayName(
            "«из чего сложилось»: строки файла с листом, номером строки, колонкой и значением; у отношения — обе части")
    void explainCell() {
        Spec spec = spec(
                List.of(level(DIM_BRANCH)),
                List.of(),
                List.of(
                        measure(PLAN_MEASURE),
                        measure(FACT_MEASURE),
                        new Value("ratio", null, null, null, null, 1, 0, true)),
                List.of());
        Snapshot data = SbpReportFixtures.snapshot(books, List.of(fact, plan));
        SbpReportBuilder builder = new SbpReportBuilder(data, SbpReportSpec.clean(spec), TEXTS);
        Result result = builder.build();

        List<ExplainPart> parts = builder.explain(result, "F1", SbpReportBuilder.TOTAL, 2);
        assertThat(parts).isNotNull();
        assertThat(parts).extracting("name").containsExactly("суммаси", "режа");
        assertThat(parts.get(0).n()).isEqualTo(2);
        assertThat(parts.get(0).rows()).extracting("rowNo").containsExactly(2, 3);
        assertThat(parts.get(0).rows().getFirst().col()).isEqualTo("C " + FACT_MEASURE);
        assertThat(parts.get(0).rows().getFirst().file()).isEqualTo("TEST факт.xlsx");
        assertThat(parts.get(1).rows()).extracting("value").containsExactly(100d, 200d);
        assertThat(builder.explain(result, "F7", SbpReportBuilder.TOTAL, 0)).isNull();
    }

    @Test
    @DisplayName(
            "«весь файл относится к»: у файла нет колонки разреза, но ключ задан — числа идут в строку справочника")
    void wholeFileBelongsToRow() {
        Loaded keyed = SbpReportFixtures.load(
                PLAN,
                plan.source().load().fileName(),
                "План",
                new Header(0, 1, 0),
                new SbpReportFixtures.Read(plan.source().load().columns(), plan.rows()),
                Instant.parse("2026-03-01T10:00:00Z"),
                PLAN,
                null,
                List.of(new Key(PLAN, DISTRICT, "R2", null)),
                books);
        Spec spec = spec(List.of(level(DIM_DISTRICT)), List.of(), List.of(measure(PLAN_MEASURE)), List.of());
        Result result = build(List.of(keyed), spec);

        assertThat(labels(result)).containsExactly("Итого", "TEST округ Юг");
        assertThat(result.warnings()).isEmpty();
        DimLine line =
                screen(List.of(keyed), spec).sources().list().getFirst().dims().getFirst();
        assertThat(line.state()).isEqualTo("const");
        assertThat(line.constLabel()).isEqualTo("R2 · TEST округ Юг");
    }

    @Test
    @DisplayName(
            "подмены «офис → филиал отчёта» нет: офис считается в своей строке, как бы ни называлась колонка справочника")
    void officeCountsInItsOwnRow() throws Exception {
        long offices = 7;
        SbpBooks withOffices = new SbpBooks(List.of(new Book(
                offices,
                "Офис (TEST)",
                10,
                "",
                false,
                List.of(new BookCol("71", "Филиал отчёта (код)", Kind.TEXT, null)),
                List.of(
                        new BookRow("F1", "TEST филиал головной", Map.of()),
                        new BookRow("O1", "TEST офис первый", Map.of("71", "F1")),
                        new BookRow("O2", "TEST офис без филиала", Map.of())),
                List.of())));
        Path file = folder.resolve("TEST офисы.xlsx");
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Офис");
            sheet.value(0, 1, FACT_MEASURE);
            sheet.value(1, 0, "F1");
            sheet.value(1, 1, 10);
            sheet.value(2, 0, "O1");
            sheet.value(2, 1, 5);
            sheet.value(3, 0, "O2");
            sheet.value(3, 1, 7);
        });
        Header header = new Header(0, 0, 0);
        Loaded load = SbpReportFixtures.load(
                20,
                "TEST офисы.xlsx",
                "Факт",
                header,
                SbpReportFixtures.read(
                        file,
                        "Факт",
                        header,
                        Map.of("A", Left.link(offices, SbpColumns.BY_CODE, true), "B", Left.of(SbpColumns.ROLE_NUM)),
                        withOffices),
                Instant.parse("2026-03-01T10:00:00Z"),
                20,
                null,
                List.of(),
                withOffices);
        Spec spec = spec(List.of(level(String.valueOf(offices))), List.of(), List.of(measure(FACT_MEASURE)), List.of());
        Result result = new SbpReportBuilder(
                        SbpReportFixtures.snapshot(withOffices, List.of(load)), SbpReportSpec.clean(spec), TEXTS)
                .build();

        assertThat(labels(result))
                .containsExactly("Итого", "TEST офис без филиала", "TEST офис первый", "TEST филиал головной");
        assertThat(cells(result, "F1"))
                .as("the head branch counts its own row only")
                .containsExactly(10d);
        assertThat(cells(result, "O1"))
                .as("the office is counted in its own row")
                .containsExactly(5d);
        assertThat(cells(result, "O2")).containsExactly(7d);
    }

    @Test
    @DisplayName(
            "«Головной офис»: связь справочника на себя — поле под названием человека; офис стоит в строке своего головного, со «всеми строками справочника» — тоже")
    void headOfficeIsALinkOfTheBookToItself() throws Exception {
        long offices = 7;
        long headName = 77;
        String toHead = "72";
        SbpBooks withOffices = new SbpBooks(List.of(new Book(
                offices,
                "Офис (TEST)",
                10,
                "",
                false,
                List.of(new BookCol(toHead, "Головной офис", Kind.REF, offices)),
                List.of(
                        new BookRow("F1", "TEST филиал головной", Map.of(toHead, "F1")),
                        new BookRow("O1", "TEST офис первый", Map.of(toHead, "F1")),
                        new BookRow("O2", "TEST офис сам себе", Map.of(toHead, "O2")),
                        new BookRow("O3", "TEST офис без строк", Map.of(toHead, "F1"))),
                List.of(new BookRole(headName, "Головной офис банка")))));
        Path file = folder.resolve("TEST офисы и головные.xlsx");
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Офис");
            sheet.value(0, 1, FACT_MEASURE);
            sheet.value(1, 0, "F1");
            sheet.value(1, 1, 10);
            sheet.value(2, 0, "O1");
            sheet.value(2, 1, 5);
            sheet.value(3, 0, "O2");
            sheet.value(3, 1, 7);
        });
        Header header = new Header(0, 0, 0);
        Loaded load = SbpReportFixtures.load(
                21,
                "TEST офисы и головные.xlsx",
                "Факт",
                header,
                SbpReportFixtures.read(
                        file,
                        "Факт",
                        header,
                        Map.of(
                                "A",
                                Left.link(offices, SbpColumns.BY_CODE, true)
                                        .tied(new Link(List.of(toHead), offices, headName)),
                                "B",
                                Left.of(SbpColumns.ROLE_NUM)),
                        withOffices),
                Instant.parse("2026-03-01T10:00:00Z"),
                21,
                null,
                List.of(),
                withOffices);
        Snapshot snapshot = SbpReportFixtures.snapshot(withOffices, List.of(load));
        String own = String.valueOf(offices);
        String head = offices + ":" + headName;

        Result byHead = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(
                                spec(List.of(level(head)), List.of(), List.of(measure(FACT_MEASURE)), List.of())),
                        TEXTS)
                .build();
        assertThat(byHead.rowHeads()).containsExactly("Головной офис банка");
        assertThat(labels(byHead)).containsExactly("Итого", "TEST офис сам себе", "TEST филиал головной");
        assertThat(cells(byHead, "F1"))
                .as("the office stands in the row of its head office")
                .containsExactly(15d);
        assertThat(cells(byHead, "O2")).containsExactly(7d);

        Result byOwn = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(
                                spec(List.of(level(own)), List.of(), List.of(measure(FACT_MEASURE)), List.of())),
                        TEXTS)
                .build();
        assertThat(cells(byOwn, "F1"))
                .as("the field named as the book goes by the own code")
                .containsExactly(10d);
        assertThat(cells(byOwn, "O1")).containsExactly(5d);

        Result nested = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(new Spec(
                                List.of(level(head), level(own)),
                                List.of(),
                                List.of(measure(FACT_MEASURE)),
                                List.of(),
                                Map.of(),
                                "month",
                                false,
                                true,
                                true)),
                        TEXTS)
                .build();
        assertThat(nested.lines().stream().map(Line::labels).toList())
                .as("every row of the book stands under its head office, the office no file holds too")
                .containsExactly(
                        List.of("Итого", ""),
                        List.of("TEST офис сам себе", "TEST офис сам себе"),
                        List.of("TEST филиал головной", "TEST офис без строк"),
                        List.of("TEST филиал головной", "TEST офис первый"),
                        List.of("TEST филиал головной", "TEST филиал головной"));
    }

    @Test
    @DisplayName(
            "связь справочника на себя пуста у верхней строки: строка считается в своей собственной строке, а не в «(пусто)», и путь идёт от неё дальше; пустая связь в другой справочник — по-прежнему «(пусто)»")
    void rowWithAnEmptyLinkToItsOwnBookStandsForItself() throws Exception {
        long banks = 6;
        long offices = 7;
        long headName = 77;
        long bankOfHead = 78;
        String toHead = "72";
        String toBank = "73";
        SbpBooks withOffices = new SbpBooks(List.of(
                new Book(
                        banks,
                        "Банк (TEST)",
                        10,
                        "",
                        false,
                        List.of(),
                        List.of(new BookRow("B1", "TEST банк Альфа", Map.of())),
                        List.of(new BookRole(bankOfHead, "Банк головного"))),
                new Book(
                        offices,
                        "Офис (TEST)",
                        10,
                        "",
                        false,
                        List.of(
                                new BookCol(toHead, "Головной офис", Kind.REF, offices),
                                new BookCol(toBank, "Банк", Kind.REF, banks)),
                        List.of(
                                new BookRow("F1", "TEST филиал головной", Map.of(toBank, "B1")),
                                new BookRow("O1", "TEST офис первый", Map.of(toHead, "F1")),
                                new BookRow("O2", "TEST офис без головного", Map.of(toHead, " ")),
                                new BookRow("O3", "TEST офис без строк", Map.of(toHead, "F1"))),
                        List.of(new BookRole(headName, "Головной офис банка")))));
        Path file = folder.resolve("TEST офисы без головного.xlsx");
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Офис");
            sheet.value(0, 1, FACT_MEASURE);
            sheet.value(1, 0, "F1");
            sheet.value(1, 1, 10);
            sheet.value(2, 0, "O1");
            sheet.value(2, 1, 5);
            sheet.value(3, 0, "O2");
            sheet.value(3, 1, 7);
        });
        Header header = new Header(0, 0, 0);
        Loaded load = SbpReportFixtures.load(
                22,
                "TEST офисы без головного.xlsx",
                "Факт",
                header,
                SbpReportFixtures.read(
                        file,
                        "Факт",
                        header,
                        Map.of(
                                "A",
                                Left.link(offices, SbpColumns.BY_CODE, true)
                                        .tied(
                                                new Link(List.of(toHead), offices, headName),
                                                new Link(List.of(toHead, toBank), banks, bankOfHead)),
                                "B",
                                Left.of(SbpColumns.ROLE_NUM)),
                        withOffices),
                Instant.parse("2026-03-01T10:00:00Z"),
                22,
                null,
                List.of(),
                withOffices);
        Snapshot snapshot = SbpReportFixtures.snapshot(withOffices, List.of(load));
        String own = String.valueOf(offices);
        String head = offices + ":" + headName;

        Result byHead = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(
                                spec(List.of(level(head)), List.of(), List.of(measure(FACT_MEASURE)), List.of())),
                        TEXTS)
                .build();
        assertThat(labels(byHead))
                .as("no row \"(empty)\": the rows with no head office are rows themselves")
                .containsExactly("Итого", "TEST офис без головного", "TEST филиал головной");
        assertThat(cells(byHead, "F1"))
                .as("the head office holds its own numbers and the numbers of its office")
                .containsExactly(15d);
        assertThat(cells(byHead, "O2")).containsExactly(7d);

        Result byBank = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(spec(
                                List.of(level(banks + ":" + bankOfHead)),
                                List.of(),
                                List.of(measure(FACT_MEASURE)),
                                List.of())),
                        TEXTS)
                .build();
        assertThat(labels(byBank))
                .as("the way goes on from the row that stands for itself; an empty link to another book stays empty")
                .containsExactly("Итого", "TEST банк Альфа", "(пусто)");
        assertThat(cells(byBank, "B1")).containsExactly(15d);

        Result nested = new SbpReportBuilder(
                        snapshot,
                        SbpReportSpec.clean(new Spec(
                                List.of(level(head), level(own)),
                                List.of(),
                                List.of(measure(FACT_MEASURE)),
                                List.of(),
                                Map.of(),
                                "month",
                                false,
                                true,
                                true)),
                        TEXTS)
                .build();
        assertThat(nested.lines().stream().map(Line::labels).toList())
                .as("with every row of the book the row with no head office stands under itself")
                .containsExactly(
                        List.of("Итого", ""),
                        List.of("TEST офис без головного", "TEST офис без головного"),
                        List.of("TEST филиал головной", "TEST офис без строк"),
                        List.of("TEST филиал головной", "TEST офис первый"),
                        List.of("TEST филиал головной", "TEST филиал головной"));
    }

    @Test
    @DisplayName(
            "текстовая колонка файла без справочника — поле отчёта как есть, но только по отметке человека: без отметки поля нет; с отметкой значения колонки идут строками, поле стоит в списке после полей справочников")
    void textColumnIsAFieldOnceAPersonMarkedIt() {
        Header header = new Header(0, 0, 0);
        SbpReportFixtures.Read read = SbpReportFixtures.read(
                folder.resolve("TEST факт.xlsx"),
                "Факт",
                header,
                Map.of(
                        "A", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(BANK_OF_BRANCH),
                        "B", Left.of(SbpColumns.ROLE_DATE),
                        "C", Left.of(SbpColumns.ROLE_NUM),
                        "D", Left.of(SbpColumns.ROLE_TEXT)),
                books);
        Instant when = Instant.parse("2026-03-02T10:00:00Z");
        Loaded unmarked =
                SbpReportFixtures.load(FACT, "TEST факт.xlsx", "Факт", header, read, when, FACT, "B", List.of(), books);
        assertThat(screen(List.of(unmarked), SbpReportSpec.Spec.empty()).fields().stream()
                        .filter(field -> field.t().equals("level"))
                        .map(FieldView::dim)
                        .toList())
                .as("a text column nobody marked is loaded, yet it is no field of reports")
                .containsExactly(DIM_BANK, DIM_BRANCH);
        SbpReportFixtures.Read marked = new SbpReportFixtures.Read(
                read.columns().stream()
                        .map(column -> column.letters().equals("D") ? column.reporting(true) : column)
                        .toList(),
                read.rows());
        Loaded texted = SbpReportFixtures.load(
                FACT, "TEST факт.xlsx", "Факт", header, marked, when, FACT, "B", List.of(), books);
        String dim = SbpDimKeys.textKey(texted.source().columns().stream()
                .filter(column -> column.letters().equals("D"))
                .findFirst()
                .orElseThrow());
        assertThat(dim).isNotNull().startsWith("t:");
        Spec spec = spec(List.of(level(dim)), List.of(), List.of(measure(FACT_MEASURE)), List.of());
        Result result = build(List.of(texted), spec);

        assertThat(result.rowHeads()).containsExactly(CONTRACT);
        assertThat(labels(result)).containsExactly("Итого", "K-1", "K-2", "K-3");
        assertThat(cells(result, "K-3")).as("two rows of one contract").containsExactly(200d);
        assertThat(result.warnings()).isEmpty();

        ScreenView screen = screen(List.of(texted), spec);
        List<String> dims = screen.fields().stream()
                .filter(field -> field.t().equals("level"))
                .map(FieldView::dim)
                .toList();
        assertThat(dims)
                .as("the fields of the books first, the text column after them")
                .containsExactly(DIM_BANK, DIM_BRANCH, dim);
        assertThat(SbpReportSpec.clean(spec).rows().getFirst().dim())
                .as("the key is kept as a report is saved")
                .isEqualTo(dim);
        Filter one = new Filter("level", dim, List.of("K-3"), null, null);
        Result filtered = build(
                List.of(texted),
                spec(List.of(level(DIM_BRANCH)), List.of(), List.of(measure(FACT_MEASURE)), List.of(one)));
        assertThat(cells(filtered, SbpReportBuilder.TOTAL))
                .as("a text field filters as any other")
                .containsExactly(200d);
    }

    @Test
    @DisplayName("без загрузок, без значений и без полей на строках и колонках таблицы нет — сказано почему")
    void nothingToCount() {
        Spec noValues = spec(List.of(level(DIM_BRANCH)), List.of(), List.of(), List.of());
        Spec noAxes = spec(List.of(), List.of(), List.of(measure(PLAN_MEASURE)), List.of());

        assertThat(build(List.of(), noValues).error()).isEqualTo(SbpReportBuilder.ERROR_NO_LOADS);
        assertThat(build(List.of(plan), noValues).error()).isEqualTo(SbpReportBuilder.ERROR_NO_VALUES);
        assertThat(build(List.of(plan), noAxes).error()).isEqualTo(SbpReportBuilder.ERROR_NO_AXES);
    }

    @Test
    @DisplayName("таблица уходит в Excel: название и период сверху, шапка в две строки, под ней итог и строки")
    void excel() throws Exception {
        Spec spec = spec(List.of(level(DIM_BRANCH)), List.of(period()), List.of(measure(PLAN_MEASURE)), List.of());
        Result result = build(List.of(plan), spec);
        SbpReportLook look = SbpSavedReportViews.look(result, SbpReportSpec.clean(spec), TEXTS);
        byte[] file = SbpReportExcel.write(result, look, "TEST свод", "Свод");

        Path saved = folder.resolve("TEST свод.xlsx");
        Files.write(saved, file);
        // The name and the line of periods take two rows; the head of the table starts in the third.
        var read = SbpReportFixtures.read(saved, "Свод", new Header(2, 3, 0), Map.of(), books);
        assertThat(read.columns()).extracting("name").contains("Январь 2026 / режа", "Итого / режа");
        assertThat(read.columns().getFirst().name()).isEqualTo("Отделение (TEST)");
    }

    @Test
    @DisplayName(
            "два способа с одним названием в одном файле: ошибки нет, строка берёт первый непустой; под названием отчёта про путь ничего не пишется")
    void twoWaysUnderOneNameTakeTheFirstThatIsNotEmpty() throws Exception {
        Header header = new Header(0, 0, 0);
        // The fact with both its columns of districts under one name: "E" stands first, "F" is taken when "E" is empty.
        Loaded both = SbpReportFixtures.load(
                FACT,
                "TEST факт.xlsx",
                "Факт",
                header,
                SbpReportFixtures.read(
                        folder.resolve("TEST факт.xlsx"),
                        "Факт",
                        header,
                        Map.of(
                                "A", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(BANK_OF_BRANCH),
                                "B", Left.of(SbpColumns.ROLE_DATE),
                                "C", Left.of(SbpColumns.ROLE_NUM),
                                "E", Left.link(DISTRICT, SbpColumns.BY_CODE, false),
                                "F", Left.link(DISTRICT, SbpColumns.BY_CODE, false)),
                        books),
                Instant.parse("2026-03-02T10:00:00Z"),
                FACT,
                "B",
                List.of(),
                books);
        Spec spec = spec(List.of(level(DIM_DISTRICT)), List.of(), List.of(measure(FACT_MEASURE)), List.of());
        Result result = build(List.of(both), spec);

        assertThat(labels(result))
                .as("no row is left empty: the second way fills it")
                .containsExactly("Итого", "TEST округ Север", "TEST округ Юг");
        assertThat(cells(result, "R1"))
                .as("50 and 30 by the first way, 120 by the second")
                .containsExactly(200d);
        assertThat(cells(result, "R2")).containsExactly(80d);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.pathLines()).isEmpty();
        assertThat(use(result, FACT).paths.get(DIM_DISTRICT).letter()).isEqualTo("E");
        assertThat(use(result, FACT).paths.get(DIM_DISTRICT).next()).isNotNull();

        DimLine line =
                screen(List.of(both), spec).sources().list().getFirst().dims().getFirst();
        assertThat(line.paths())
                .as("nothing to choose: the card is for reading")
                .isEmpty();
        assertThat(line.text())
                .startsWith("берётся первый непустой: из колонки E")
                .contains("если пусто — из колонки F");

        // The whole file tied to a row by a person is the last way: a row that has a bank by its branch keeps it.
        Loaded keyed = SbpReportFixtures.load(
                PLAN,
                plan.source().load().fileName(),
                "План",
                new Header(0, 1, 0),
                new SbpReportFixtures.Read(plan.source().load().columns(), plan.rows()),
                Instant.parse("2026-03-01T10:00:00Z"),
                PLAN,
                null,
                List.of(new Key(PLAN, BANK, "B2", null)),
                books);
        Result byBank = build(
                List.of(keyed), spec(List.of(level(DIM_BANK)), List.of(), List.of(measure(PLAN_MEASURE)), List.of()));
        assertThat(cells(byBank, "B1")).containsExactly(300d);
        assertThat(cells(byBank, "B2")).containsExactly(700d);
    }

    @Test
    @DisplayName(
            "запасная колонка — число, а у справочника есть другой вид кода: отчёт находит те же строки справочника, что проверка строк, и итог сходится с файлом")
    void spareColumnCountsInAReportAsInTheCheck() throws Exception {
        long plots = 9;
        String oldCode = "91";
        SbpBooks withPlots = new SbpBooks(List.of(new Book(
                plots,
                "Участок (TEST)",
                10,
                "",
                false,
                List.of(new BookCol(oldCode, "Старый код", Kind.CODE, null)),
                List.of(
                        new BookRow("1", "TEST участок один", Map.of(oldCode, "2")),
                        new BookRow("2", "TEST участок два", Map.of(oldCode, "1"))),
                List.of())));
        Path file = folder.resolve("TEST участки с запасной.xlsx");
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Участок");
            sheet.value(0, 1, FACT_MEASURE);
            sheet.value(0, 2, "Номер участка");
            // The own code, then three rows with an empty cell: two take the number of the spare column, one has none.
            sheet.value(1, 0, "1");
            sheet.value(1, 1, 10);
            sheet.value(1, 2, 2);
            sheet.value(2, 1, 20);
            sheet.value(2, 2, 2);
            sheet.value(3, 1, 30);
            sheet.value(3, 2, 1);
            sheet.value(4, 1, 40);
        });
        Header header = new Header(0, 0, 0);
        Read read = SbpReportFixtures.read(
                file,
                "Факт",
                header,
                Map.of(
                        "A", Left.link(plots, SbpColumns.BY_CODE, false),
                        "B", Left.of(SbpColumns.ROLE_NUM),
                        "C", Left.of(SbpColumns.ROLE_NUM)),
                withPlots);
        String dim = String.valueOf(plots);
        Spec spec = spec(List.of(level(dim)), List.of(), List.of(measure(FACT_MEASURE)), List.of());

        // The spare column is a number, looked for by code.
        Read byCode = new Read(spared(read.columns(), null, SbpColumns.BY_CODE), read.rows());
        SbpCheck.Result checked = SbpCheck.check(byCode.columns(), byCode.rows(), 0, null, withPlots);
        assertThat(checked.refused()).isEmpty();
        assertThat(checked.spareRows()).isEqualTo(2);
        Result result = plotsReport(byCode, file, header, spec, withPlots, 31);
        assertThat(labels(result)).containsExactly("Итого", "TEST участок два", "TEST участок один", "(пусто)");
        assertThat(cells(result, "1"))
                .as("its own row and the row with 1 in the spare column")
                .containsExactly(40d);
        assertThat(cells(result, "2")).as("the row with 2 in the spare column").containsExactly(20d);
        assertThat(result.lines().getFirst().cells().getFirst())
                .as("the total is the sum of the file")
                .containsExactly(100d);

        // The column is written in the old code and its spare is looked for "by code or by name": the old code goes
        // first in the check of the rows, and so it does in the report.
        Read byAny = new Read(spared(read.columns(), oldCode, null), read.rows());
        assertThat(SbpCheck.check(byAny.columns(), byAny.rows(), 0, null, withPlots)
                        .refused())
                .isEmpty();
        Result kinded = plotsReport(byAny, file, header, spec, withPlots, 32);
        assertThat(cells(kinded, "1"))
                .as("\"2\" in the spare column is the old code of the first row")
                .containsExactly(20d);
        assertThat(cells(kinded, "2"))
                .as("\"1\" in the own column and in the spare one is the old code of the second row")
                .containsExactly(40d);
    }

    private static Result plotsReport(Read read, Path file, Header header, Spec spec, SbpBooks books, long id) {
        Loaded load = SbpReportFixtures.load(
                id,
                file.getFileName().toString(),
                "Факт",
                header,
                read,
                Instant.parse("2026-03-01T10:00:00Z"),
                id,
                "load",
                List.of(),
                books);
        return new SbpReportBuilder(SbpReportFixtures.snapshot(books, List.of(load)), SbpReportSpec.clean(spec), TEXTS)
                .build();
    }

    /** The columns with the link "A" under the choice "take the value from column C", looked for the way given. */
    private static List<Column> spared(List<Column> columns, @Nullable String kind, @Nullable String fbBy) {
        List<Column> out = new ArrayList<>(columns);
        Column c = out.getFirst();
        out.set(
                0,
                new Column(
                        c.index(),
                        c.letters(),
                        c.fileName(),
                        c.name(),
                        c.examples(),
                        c.role(),
                        c.hidden(),
                        c.formula(),
                        c.note(),
                        c.formulaSheets(),
                        c.by(),
                        Boolean.FALSE,
                        true,
                        c.unit(),
                        "C",
                        false,
                        true,
                        c.sibling(),
                        c.junk(),
                        kind,
                        c.measure(),
                        c.links(),
                        c.inReports(),
                        SbpColumns.EMPTY_SPARE,
                        fbBy));
        return out;
    }

    /** A plan of two districts kept by one column of the book of districts in the role given. */
    private static Loaded districtPlan(long id, String measure, String role, int north, int south) throws Exception {
        String name = "TEST план округов " + id + ".xlsx";
        Path file = folder.resolve(name);
        write(file, "План", sheet -> {
            sheet.value(0, 0, "Округ");
            sheet.value(0, 1, measure);
            sheet.value(1, 0, "R1");
            sheet.value(1, 1, north);
            sheet.value(2, 0, "R2");
            sheet.value(2, 1, south);
        });
        Header header = new Header(0, 0, 0);
        return SbpReportFixtures.load(
                id,
                name,
                "План",
                header,
                SbpReportFixtures.read(
                        file,
                        "План",
                        header,
                        Map.of(
                                "A",
                                new Left(role, null, SbpColumns.BY_CODE, true, "", 1),
                                "B",
                                Left.of(SbpColumns.ROLE_NUM)),
                        books),
                Instant.parse("2026-03-03T10:00:00Z"),
                id,
                "load",
                List.of(),
                books);
    }

    @Test
    @DisplayName(
            "одно название — колонкам разных файлов: два плана стоят в одной строке округа; под другим названием второй план — в «(не указано)»; программа сама поля без названия не строит")
    void oneNameForColumnsOfDifferentFilesIsOneField() throws Exception {
        String where = SbpColumns.ROLE_REF + DISTRICT;
        String to = SbpColumns.ROLE_REF + DISTRICT + ":" + ROLE_TO;
        Loaded planWhere = districtPlan(31, "TEST режа где", where, 100, 200);
        Loaded planSame = districtPlan(33, "TEST режа куда", where, 10, 20);
        Loaded planTo = districtPlan(32, "TEST режа куда", to, 10, 20);
        List<Value> both = List.of(measure("TEST режа где"), measure("TEST режа куда"));

        Result together =
                build(List.of(planSame, planWhere), spec(List.of(level(DIM_DISTRICT)), List.of(), both, List.of()));
        assertThat(labels(together)).containsExactly("Итого", "TEST округ Север", "TEST округ Юг");
        assertThat(cells(together, "R1")).containsExactly(100d, 10d);
        assertThat(cells(together, "R2")).containsExactly(200d, 20d);
        assertThat(together.warnings()).isEmpty();
        assertThat(together.rowHeads())
                .as("the field is named as a person named it")
                .containsExactly("где выдан");

        Result byName =
                build(List.of(planTo, planWhere), spec(List.of(level(DIM_DISTRICT_TO)), List.of(), both, List.of()));
        assertThat(labels(byName))
                .as("a field under one name does not see the column that stands under another")
                .contains("(не указано)");
        assertThat(cells(byName, "R1")).containsExactly(null, 10d);

        String any = DIM_DISTRICT + ":all";
        Result old = build(List.of(planTo, planWhere), spec(List.of(level(any)), List.of(), both, List.of()));
        assertThat(labels(old))
                .as("a report saved with the book in any role: the program chooses no column by itself")
                .containsExactly("Итого", "(не указано)");
        assertThat(screen(List.of(planTo, planWhere), SbpReportSpec.Spec.empty()).fields().stream()
                        .map(FieldView::dim)
                        .toList())
                .contains(DIM_DISTRICT, DIM_DISTRICT_TO)
                .doesNotContain(any);
    }

    @Test
    @DisplayName(
            "«все строки справочника»: видны и строки, которых нет в файлах, с пустыми ячейками; банк — его отделения по связи справочников; фильтр и период на строках")
    void everyRowOfTheBook() {
        List<Value> planned = List.of(measure(PLAN_MEASURE));
        Spec branches = new Spec(
                List.of(level(DIM_BRANCH)), List.of(), planned, List.of(), Map.of(), "month", true, true, true);
        Result all = build(List.of(plan), branches);
        assertThat(labels(all)).containsExactly("Итого", "TEST отделение 1", "TEST отделение 2", "TEST отделение 3");
        assertThat(cells(all, "F3"))
                .as("no file holds the branch: its cell is empty")
                .containsExactly((Double) null);
        assertThat(cells(all, "F1")).containsExactly(300d);
        assertThat(cells(all, SbpReportBuilder.TOTAL))
                .as("an empty row adds nothing to the total")
                .containsExactly(1000d);
        assertThat(labels(build(List.of(plan), spec(List.of(level(DIM_BRANCH)), List.of(), planned, List.of()))))
                .as("without the mark the report shows the rows the files hold")
                .containsExactly("Итого", "TEST отделение 1", "TEST отделение 2");

        Result nested = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BANK), level(DIM_BRANCH)),
                        List.of(),
                        planned,
                        List.of(),
                        Map.of(),
                        "month",
                        false,
                        true,
                        true));
        assertThat(nested.lines().stream().map(Line::labels).toList())
                .as("a branch stands under the bank its row of the book names")
                .containsExactly(
                        List.of("Итого", ""),
                        List.of("TEST банк Альфа", "TEST отделение 1"),
                        List.of("TEST банк Альфа", "TEST отделение 3"),
                        List.of("TEST банк Бета", "TEST отделение 2"));

        Filter beta = new Filter("level", DIM_BANK, List.of("B2"), null, null);
        Result filtered = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH)),
                        List.of(),
                        planned,
                        List.of(beta),
                        Map.of(),
                        "month",
                        true,
                        true,
                        true));
        assertThat(labels(filtered))
                .as("a row of the book the filter leaves out is not added")
                .containsExactly("Итого", "TEST отделение 2");

        Result counted = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH)),
                        List.of(),
                        List.of(rowsOf(DIM_BRANCH)),
                        List.of(),
                        Map.of(),
                        "month",
                        true,
                        true,
                        true));
        assertThat(labels(counted))
                .as("the list of the book needs no measure: the rows of data are counted")
                .containsExactly("Итого", "TEST отделение 1", "TEST отделение 2", "TEST отделение 3");
        assertThat(cells(counted, "F3")).containsExactly((Double) null);

        Result byMonths = build(
                List.of(plan),
                new Spec(
                        List.of(level(DIM_BRANCH), period()),
                        List.of(),
                        planned,
                        List.of(),
                        Map.of(),
                        "month",
                        false,
                        true,
                        true));
        assertThat(byMonths.lines().stream()
                        .map(line -> line.labels().getFirst())
                        .toList())
                .as("with the period on the rows no row is added: a row no file holds has no period")
                .doesNotContain("TEST отделение 3");
    }

    /**
     * A file of the form «loans issued» for one month: the month over the sum in the header, the sum renamed by a
     * person; two rows, {@code base} and twice {@code base}.
     *
     * @param periodSource the source of the period the load keeps; null — as the program chooses
     */
    private static Loaded renamedMonthLoad(long id, String month, int base, Instant when, @Nullable String periodSource)
            throws Exception {
        String name = "TEST выдача за " + month + ".xlsx";
        Path file = folder.resolve(name);
        write(file, "Выдача", sheet -> {
            sheet.value(0, 0, "Отделение");
            sheet.value(0, 1, month + " 2026");
            sheet.value(1, 1, "Сумма выдачи, тыс.");
            sheet.range(0, 0, 1, 0).merge();
            sheet.value(2, 0, "F1");
            sheet.value(2, 1, base);
            sheet.value(3, 0, "F2");
            sheet.value(3, 1, 2 * base);
        });
        Header header = new Header(0, 1, 0);
        Map<String, Left> left = Map.of(
                "A",
                Left.link(BRANCH, SbpColumns.BY_CODE, true),
                "B",
                new Left(SbpColumns.ROLE_NUM, RENAMED_SUM, SbpColumns.BY_CODE, true, "", 1));
        return SbpReportFixtures.load(
                id,
                name,
                "Выдача",
                header,
                SbpReportFixtures.read(file, "Выдача", header, left, books),
                when,
                RENAMED_FORM,
                periodSource,
                List.of(),
                books);
    }

    /** The plan of 2026: the months on the floor over the measure, the columns as {@code as} leaves them. */
    private static Loaded planLoad(UnaryOperator<Read> as) {
        Header planHeader = new Header(0, 1, 0);
        return SbpReportFixtures.load(
                PLAN,
                "TEST план 2026.xlsx",
                "План",
                planHeader,
                as.apply(SbpReportFixtures.read(
                        folder.resolve("TEST план 2026.xlsx"),
                        "План",
                        planHeader,
                        Map.of(
                                "A", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(BANK_OF_BRANCH),
                                "B", Left.of(SbpColumns.ROLE_NUM),
                                "C", Left.of(SbpColumns.ROLE_NUM)),
                        books)),
                Instant.parse("2026-03-01T10:00:00Z"),
                PLAN,
                null,
                List.of(),
                books);
    }

    /** The plan, the fact under the name given, the different contracts under the name given, the rows of data. */
    private static List<Value> values(String fact, String contract) {
        return List.of(
                measure(PLAN_MEASURE),
                measure(fact),
                new Value("measure", contract, "uniq", 1, null, null, null, null),
                rowsOf(DIM_BRANCH));
    }

    /**
     * Every column with a header renamed as a person may: the sum and the contract of the fact get names of their
     * own, the months of the plan keep only the measure of the header (the floor of the month goes), any other column
     * gets a name of its own.
     */
    private static Read renamedEvery(Read read) {
        Map<String, String> measures = Map.of(FACT_MEASURE, RENAMED_FACT, CONTRACT, RENAMED_CONTRACT);
        List<Column> renamed = new ArrayList<>();
        for (Column c : read.columns()) {
            boolean measured = c.role().equals(SbpColumns.ROLE_NUM) || c.role().equals(SbpColumns.ROLE_ID);
            String name = c.fileName().isEmpty()
                    ? c.name()
                    : measured
                            ? measures.getOrDefault(c.fileName(), SbpMeasures.headerName(c.fileName(), c.role()))
                            : "Переименована " + c.letters();
            renamed.add(new Column(
                    c.index(),
                    c.letters(),
                    c.fileName(),
                    name,
                    c.examples(),
                    c.role(),
                    c.hidden(),
                    c.formula(),
                    c.note(),
                    c.formulaSheets(),
                    c.by(),
                    c.req(),
                    c.reqSet(),
                    c.unit(),
                    c.fb(),
                    c.fbAuto(),
                    c.fbSet(),
                    c.sibling(),
                    c.junk(),
                    c.kind(),
                    c.measure(),
                    c.links(),
                    c.inReports()));
        }
        return new Read(renamed, read.rows());
    }

    private static Loaded factLoad(long id, Path file, String name, Instant when) {
        return factLoad(id, file, name, when, UnaryOperator.identity());
    }

    private static Loaded factLoad(long id, Path file, String name, Instant when, UnaryOperator<Read> as) {
        Header header = new Header(0, 0, 0);
        return SbpReportFixtures.load(
                id,
                name,
                "Факт",
                header,
                as.apply(SbpReportFixtures.read(
                        file,
                        "Факт",
                        header,
                        Map.of(
                                "A", Left.link(BRANCH, SbpColumns.BY_CODE, true).tied(BANK_OF_BRANCH),
                                "B", Left.of(SbpColumns.ROLE_DATE),
                                "C", Left.of(SbpColumns.ROLE_NUM),
                                "D", Left.of(SbpColumns.ROLE_ID),
                                "E", Left.link(DISTRICT, SbpColumns.BY_CODE, false),
                                "F",
                                        new Left(
                                                SbpColumns.ROLE_REF + DISTRICT + ":" + ROLE_TO,
                                                null,
                                                SbpColumns.BY_CODE,
                                                false,
                                                "",
                                                1)),
                        books)),
                when,
                FACT,
                "B",
                List.of(),
                books);
    }

    @Test
    @DisplayName("несколько запросов сразу по одному состоянию данных получают то же, что один запрос")
    void requestsAtOnceOverOneStateOfData() throws Exception {
        Spec spec = SbpReportSpec.clean(spec(
                List.of(level(DIM_DISTRICT), level(DIM_BRANCH)),
                List.of(period()),
                List.of(measure(PLAN_MEASURE), measure(FACT_MEASURE)),
                List.of()));
        List<Loaded> loads = List.of(fact, plan);
        ScreenView alone = screenOver(SbpReportFixtures.snapshot(new SbpBooks(books.all()), loads), spec);
        assertThat(alone.fields()).isNotEmpty();

        int readers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(readers);
        try {
            for (int round = 0; round < 40; round++) {
                // A state of the data nobody has read yet: nothing is worked out and kept in it, as after a start
                // of the server, when the screen sends its first requests together.
                Snapshot data = SbpReportFixtures.snapshot(new SbpBooks(books.all()), loads);
                CyclicBarrier together = new CyclicBarrier(readers);
                List<Future<ScreenView>> views = new ArrayList<>();
                for (int reader = 0; reader < readers; reader++) {
                    views.add(pool.submit(() -> {
                        together.await(30, TimeUnit.SECONDS);
                        return screenOver(data, spec);
                    }));
                }
                for (Future<ScreenView> view : views) {
                    assertThat(view.get(60, TimeUnit.SECONDS))
                            .usingRecursiveComparison()
                            .isEqualTo(alone);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static ScreenView screenOver(Snapshot data, Spec spec) {
        SbpReportBuilder builder = new SbpReportBuilder(data, spec, TEXTS);
        return new SbpReportScreen(data, spec, TEXTS, builder).view(builder.build());
    }

    @Test
    @DisplayName(
            "строка справочника без своего названия: в отчёте одно поле — значение её составной колонки; значение файла находится по нему же")
    void rowWithoutANameGoesByItsCompositeColumn() throws Exception {
        long places = 8;
        long regions = 9;
        String suffix = "91";
        String toPlace = "92";
        String full = "93";
        SbpBooks withRegions = new SbpBooks(List.of(
                new Book(
                        places,
                        "Топоним (TEST)",
                        10,
                        "",
                        false,
                        List.of(),
                        List.of(
                                new BookRow("001", "TEST Андижон", Map.of()),
                                new BookRow("002", "TEST Наманган", Map.of())),
                        List.of()),
                new Book(
                        regions,
                        "Вилоят (TEST)",
                        10,
                        "",
                        false,
                        List.of(
                                new BookCol(suffix, "Суффикс", Kind.TEXT, null),
                                new BookCol(toPlace, "Топоним (код)", Kind.REF, places),
                                new BookCol(full, "Полное название", Kind.COMPOSITE, null)),
                        List.of(
                                new BookRow(
                                        "1703",
                                        "",
                                        Map.of(suffix, "вилояти", toPlace, "001", full, "TEST Андижон вилояти")),
                                new BookRow(
                                        "1714",
                                        "",
                                        Map.of(suffix, "вилояти", toPlace, "002", full, "TEST Наманган вилояти"))),
                        List.of())));
        Path file = folder.resolve("TEST вилоятлар.xlsx");
        write(file, "Факт", sheet -> {
            sheet.value(0, 0, "Вилоят");
            sheet.value(0, 1, FACT_MEASURE);
            sheet.value(1, 0, "test андижон  ВИЛОЯТИ");
            sheet.value(1, 1, 10);
            sheet.value(2, 0, "TEST Наманган вилояти");
            sheet.value(2, 1, 5);
            sheet.value(3, 0, "TEST Андижон вилояти");
            sheet.value(3, 1, 7);
        });
        Header header = new Header(0, 0, 0);
        Loaded load = SbpReportFixtures.load(
                23,
                "TEST вилоятлар.xlsx",
                "Факт",
                header,
                SbpReportFixtures.read(
                        file,
                        "Факт",
                        header,
                        Map.of("A", Left.link(regions, SbpColumns.BY_NAME, true), "B", Left.of(SbpColumns.ROLE_NUM)),
                        withRegions),
                Instant.parse("2026-03-01T10:00:00Z"),
                23,
                null,
                List.of(),
                withRegions);

        Result byRegion = new SbpReportBuilder(
                        SbpReportFixtures.snapshot(withRegions, List.of(load)),
                        SbpReportSpec.clean(spec(
                                List.of(level(String.valueOf(regions))),
                                List.of(),
                                List.of(measure(FACT_MEASURE)),
                                List.of())),
                        TEXTS)
                .build();

        assertThat(labels(byRegion))
                .as("one field: the text the composite column of the region keeps, with nothing added")
                .containsExactly("Итого", "TEST Андижон вилояти", "TEST Наманган вилояти");
        assertThat(cells(byRegion, "1703"))
                .as("the name of a region written two ways counts in one row")
                .containsExactly(17d);
        assertThat(cells(byRegion, "1714")).containsExactly(5d);
    }

    private static Result build(List<Loaded> loads, Spec spec) {
        return new SbpReportBuilder(SbpReportFixtures.snapshot(books, loads), SbpReportSpec.clean(spec), TEXTS).build();
    }

    private static ScreenView screen(List<Loaded> loads, Spec asked) {
        Snapshot data = SbpReportFixtures.snapshot(books, loads);
        Spec spec = SbpReportSpec.clean(asked);
        SbpReportBuilder builder = new SbpReportBuilder(data, spec, TEXTS);
        return new SbpReportScreen(data, spec, TEXTS, builder).view(builder.build());
    }

    private static Spec spec(List<Field> rows, List<Field> cols, List<Value> values, List<Filter> filters) {
        return new Spec(rows, cols, values, filters, Map.of(), "month", true, true);
    }

    private static Field level(String dim) {
        return new Field("level", dim);
    }

    private static Field period() {
        return new Field("period", null);
    }

    private static Value measure(String name) {
        return new Value("measure", name, "sum", 1, null, null, null, null);
    }

    /** The value "rows of data" over a cut: how many rows of files stand in a cell. */
    private static Value rowsOf(String dim) {
        return new Value("level", null, "count", null, dim, null, null, null);
    }

    /** The values of the row with this key, by the columns of the table: the first value of each. */
    private static List<@Nullable Double> cells(Result result, String key) {
        for (Line line : result.lines()) {
            if (line.key().equals(key)) {
                List<@Nullable Double> out = new ArrayList<>();
                boolean oneColumn = line.cells().size() == 1;
                for (List<@Nullable Double> cell : line.cells()) {
                    if (oneColumn) {
                        out.addAll(cell);
                    } else {
                        out.add(cell.getFirst());
                    }
                }
                return out;
            }
        }
        throw new AssertionError("no row " + key + " among "
                + result.lines().stream().map(Line::key).toList());
    }

    private static List<String> labels(Result result) {
        return result.lines().stream().map(line -> line.labels().getFirst()).toList();
    }

    private static Use use(Result result, long loadId) {
        return result.sources().stream()
                .filter(use -> use.source.id() == loadId)
                .findFirst()
                .orElseThrow();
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

    private static void row(Worksheet sheet, int at, String branch, int january, int february) {
        sheet.value(at, 0, branch);
        sheet.value(at, 1, january);
        sheet.value(at, 2, february);
    }

    private static void factHead(Worksheet sheet) {
        sheet.value(0, 0, "Отделение");
        sheet.value(0, 1, "Сана");
        sheet.value(0, 2, FACT_MEASURE);
        sheet.value(0, 3, CONTRACT);
        sheet.value(0, 4, "Округ где");
        sheet.value(0, 5, "Округ куда");
    }

    private static void fact(
            Worksheet sheet,
            int at,
            String branch,
            LocalDate day,
            int sum,
            String contract,
            @Nullable String where,
            String to) {
        sheet.value(at, 0, branch);
        sheet.value(at, 1, day);
        sheet.style(at, 1).format("dd.MM.yyyy").set();
        sheet.value(at, 2, sum);
        sheet.value(at, 3, contract);
        if (where != null) {
            sheet.value(at, 4, where);
        }
        sheet.value(at, 5, to);
    }
}
