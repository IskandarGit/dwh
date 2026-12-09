package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Period;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.PeriodOption;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Reject;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Why;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The check of the rows of a load: which rows are loaded and why the others are not. Only TEST data. */
class SbpCheckTest {

    private static final Book BANK = new Book(
            1,
            "Банк",
            3,
            "",
            false,
            List.of(),
            List.of(new BookRow("001", "TEST банк 1", Map.of()), new BookRow("002", "TEST банк 2", Map.of())),
            List.of());

    private static final SbpBooks BOOKS = new SbpBooks(List.of(BANK));

    private static final List<Column> COLUMNS = List.of(
            column(0, "Код банка", "ref:1", SbpColumns.BY_CODE, "B"),
            column(1, "Банк", SbpColumns.ROLE_TEXT, null, ""),
            column(2, "Сумма", SbpColumns.ROLE_NUM, null, ""),
            column(3, "Сана", SbpColumns.ROLE_DATE, null, ""));

    @Test
    @DisplayName("строка либо загружается целиком, либо нет — с первой причиной по порядку колонок")
    void firstReasonOfEveryRow() {
        List<Row> data = new ArrayList<>();
        data.add(row(5, text("001"), text("x"), number("10"), date("01.05.2026")));
        data.add(row(6, number("1"), null, number("20"), date("02.05.2026")));
        data.add(row(7, null, text("TEST банк 2"), number("30"), date("03.05.2026")));
        data.add(row(8, null, null, number("40"), date("04.05.2026")));
        data.add(row(9, text("0010"), null, number("50"), date("05.05.2026")));
        data.add(row(10, text("002"), null, text("много"), date("06.05.2026")));
        data.add(row(11, text("002"), null, number("70"), text("вчера")));
        data.add(row(12, text("002"), null, number("80"), null));
        Row total = row(13, text("Жами"), null, number("220"), null);
        total.total = true;
        total.why = new Why(SbpTotals.WHY_WORD, "Жами", 0, 0, false);
        data.add(total);

        Result result = SbpCheck.check(COLUMNS, data, 0, "D", BOOKS);

        assertThat(result.read()).isEqualTo(9);
        assertThat(result.loaded())
                .as("the code found, and the empty code taken by name from the spare column")
                .isEqualTo(2);
        assertThat(result.refused().stream()
                        .map(refused -> refused.row().rowNo())
                        .toList())
                .containsExactly(6, 8, 9, 10, 11, 12);
        List<Reject> why = result.refused().stream().map(SbpCheck.Refused::why).toList();
        assertThat(why.get(0))
                .as("the book has the code with zeros in front")
                .isEqualTo(new Reject(SbpCheck.WHY_NOT_FOUND, "A", null, "1", 1L, true, false));
        assertThat(why.get(1))
                .as("empty in the column and in its spare one")
                .isEqualTo(new Reject(SbpCheck.WHY_EMPTY_KEY, "A", "B", null, null, false, false));
        assertThat(why.get(2))
                .as("longer than a code of the book may be")
                .isEqualTo(new Reject(SbpCheck.WHY_NOT_FOUND, "A", null, "0010", 1L, false, true));
        assertThat(why.get(3).why()).isEqualTo(SbpCheck.WHY_NOT_NUMBER);
        assertThat(why.get(3).code()).isEqualTo("много");
        assertThat(why.get(4)).isEqualTo(new Reject(SbpCheck.WHY_NOT_DATE, "D", null, "вчера", null, false, false));
        assertThat(why.get(5)).isEqualTo(new Reject(SbpCheck.WHY_NO_PERIOD, "D", null, null, null, false, false));

        assertThat(result.links()).hasSize(1);
        assertThat(result.links().getFirst().found()).isEqualTo(5);
        assertThat(result.links().getFirst().byName()).isEqualTo(1);
        assertThat(result.links().getFirst().empty()).isEqualTo(1);
        assertThat(result.links().getFirst().missing().stream()
                        .map(SbpCheck.Missing::code)
                        .toList())
                .as("equally frequent values go by the code")
                .containsExactly("0010", "1");

        assertThat(result.totalCheck()).isNotNull();
        assertThat(result.totalCheck().cols()).hasSize(1);
        assertThat(result.totalCheck().cols().getFirst().sum())
                .as("the sum of all the rows of data that hold a number, loaded and not")
                .isEqualTo(300);
        assertThat(result.totalCheck().cols().getFirst().loaded()).isEqualTo(40);
        assertThat(result.totalCheck().bad()).isEqualTo(1);
    }

    @Test
    @DisplayName("необязательная ссылка пропускает пустой код; строки другого среза не грузятся и не проверяются")
    void optionalLinkAndCuts() {
        List<Column> columns = List.of(
                new Column(
                        0, "A", "Банк", "Банк", List.of(), "ref:1", false, null, null, List.of(), "code", false, true,
                        1, "", false, false, null, null, null),
                column(1, "Сумма", SbpColumns.ROLE_NUM, null, ""));
        Row first = row(5, null, number("1"));
        first.cut = 1;
        Row second = row(9, text("999"), number("2"));
        second.cut = 2;

        Result result = SbpCheck.check(columns, List.of(first, second), 1, null, BOOKS);

        assertThat(result.loaded()).isEqualTo(1);
        assertThat(result.refused()).isEmpty();
        assertThat(result.otherCuts()).isEqualTo(1);
        assertThat(result.totalCheck()).isNull();
    }

    @Test
    @DisplayName("«Загрузить строку»: строка с пустой ячейкой ссылки грузится и считается у поля «(пусто)»")
    void emptyCellLoadsTheRow() {
        List<Column> columns = List.of(link(0, SbpColumns.EMPTY_LOAD, "", null), plain(1, SbpColumns.ROLE_NUM));
        List<Row> data = List.of(row(5, text("001"), number("10")), row(6, null, number("20")));

        Result result = SbpCheck.check(columns, data, 0, null, BOOKS);

        assertThat(result.loaded()).isEqualTo(2);
        assertThat(result.refused()).isEmpty();
        assertThat(result.emptyFields()).containsExactly(new SbpCheck.EmptyField("ref:1:0", 1));
        assertThat(result.spareRows()).isZero();
    }

    @Test
    @DisplayName("«Не загружать строку»: строка с пустой ячейкой ссылки не грузится, причина — пустой код")
    void emptyCellTurnsTheRowDown() {
        List<Column> columns = List.of(link(0, SbpColumns.EMPTY_SKIP, "", null), plain(1, SbpColumns.ROLE_NUM));
        List<Row> data = List.of(row(5, text("001"), number("10")), row(6, null, number("20")));

        Result result = SbpCheck.check(columns, data, 0, null, BOOKS);

        assertThat(result.loaded()).isEqualTo(1);
        assertThat(result.refused().stream().map(SbpCheck.Refused::why).toList())
                .containsExactly(new Reject(SbpCheck.WHY_EMPTY_KEY, "A", null, null, null, false, false));
        assertThat(result.emptyFields()).isEmpty();
        assertThat(result.sums())
                .as("the sum of the file and of the rows that are loaded: what the row left out costs")
                .containsExactly(new SbpCheck.SumCol("B", 30, 10));
    }

    @Test
    @DisplayName(
            "«Взять значение из другой колонки»: нашлось — грузится, нет в справочнике — не грузится, пусто и там — в «(пусто)»")
    void emptyCellTakesTheSpareColumn() {
        List<Column> columns = List.of(
                link(0, SbpColumns.EMPTY_SPARE, "B", SbpColumns.BY_NAME),
                plain(1, SbpColumns.ROLE_TEXT),
                plain(2, SbpColumns.ROLE_NUM));
        List<Row> data = List.of(
                row(5, text("001"), text("нет такого"), number("10")),
                row(6, null, text("TEST банк 2"), number("20")),
                row(7, null, text("TEST банк 9"), number("30")),
                row(8, null, null, number("40")),
                row(9, null, text("002"), number("50")));

        Result result = SbpCheck.check(columns, data, 0, null, BOOKS);

        assertThat(result.loaded())
                .as("the code of the column itself, the name from the spare column, and the row empty in both")
                .isEqualTo(3);
        assertThat(result.spareRows()).isEqualTo(1);
        assertThat(result.emptyFields()).containsExactly(new SbpCheck.EmptyField("ref:1:0", 1));
        assertThat(result.refused().stream().map(SbpCheck.Refused::why).toList())
                .as("the spare value is looked for by the name only: a code in the spare column is not found")
                .containsExactly(
                        new Reject(SbpCheck.WHY_NOT_FOUND, "A", "B", "TEST банк 9", 1L, false, false),
                        new Reject(SbpCheck.WHY_NOT_FOUND, "A", "B", "002", 1L, false, false));
        assertThat(result.links().getFirst().missing())
                .as("a value of the spare column says which column it stands in")
                .containsExactly(
                        new SbpCheck.Missing("002", 1, false, "B"), new SbpCheck.Missing("TEST банк 9", 1, false, "B"));
    }

    @Test
    @DisplayName("значение запасной колонки ищется по выбранному полю справочника: по коду, по названию, по любому")
    void spareValueIsLookedForByTheChosenField() {
        List<Row> data = List.of(row(5, null, text("002")), row(6, null, text("TEST банк 1")));

        assertThat(SbpCheck.check(spared(SbpColumns.BY_CODE), data, 0, null, BOOKS).refused().stream()
                        .map(SbpCheck.Refused::why)
                        .toList())
                .as("a name in the spare column is no code that is too long: the reason says only that it is not found")
                .containsExactly(new Reject(SbpCheck.WHY_NOT_FOUND, "A", "B", "TEST банк 1", 1L, false, false));
        assertThat(SbpCheck.check(spared(SbpColumns.BY_NAME), data, 0, null, BOOKS).refused().stream()
                        .map(refused -> refused.row().rowNo())
                        .toList())
                .containsExactly(5);
        assertThat(SbpCheck.check(spared(SbpColumns.SPARE_BY_ANY), data, 0, null, BOOKS)
                        .refused())
                .isEmpty();
        assertThat(SbpCheck.check(spared(null), data, 0, null, BOOKS).refused())
                .as("nothing chosen is by anything")
                .isEmpty();
    }

    @Test
    @DisplayName("две колонки одного поля: строка без значения считается, только когда пусты обе")
    void fieldOfTwoColumnsIsEmptyWhenBothAre() {
        List<Column> columns =
                List.of(link(0, SbpColumns.EMPTY_LOAD, "", null), link(1, SbpColumns.EMPTY_LOAD, "", null));
        List<Row> data = List.of(row(5, text("001"), null), row(6, null, text("002")), row(7, null, null));

        Result result = SbpCheck.check(columns, data, 0, null, BOOKS);

        assertThat(result.loaded()).isEqualTo(3);
        assertThat(result.emptyFields()).containsExactly(new SbpCheck.EmptyField("ref:1:0", 1));
    }

    @Test
    @DisplayName(
            "колонка, сохранённая до выбора из трёх, считается по-прежнему: обязательна — не грузить, с запасной — пусто в обеих не грузить")
    void columnKeptBeforeTheChoiceCountsAsBefore() {
        Column required = column(0, "Банк", "ref:1", SbpColumns.BY_CODE, "");
        Column withSpare = column(0, "Банк", "ref:1", SbpColumns.BY_CODE, "B");
        Column optional = new Column(
                0, "A", "Банк", "Банк", List.of(), "ref:1", false, null, null, List.of(), "code", false, true, 1, "",
                false, false, null, null, null);

        assertThat(required.emptyMode()).isEqualTo(SbpColumns.EMPTY_SKIP);
        assertThat(withSpare.emptyMode())
                .as("required and with a spare column is the third choice")
                .isEqualTo(SbpColumns.EMPTY_SPARE);
        assertThat(optional.emptyMode()).isEqualTo(SbpColumns.EMPTY_LOAD);
        assertThat(required.loadsEmpty()).isFalse();
        assertThat(withSpare.loadsEmpty())
                .as("a row empty in the column and in its spare one was not loaded, and is not")
                .isFalse();
        assertThat(optional.loadsEmpty()).isTrue();
        assertThat(withSpare.spare()).isEqualTo("B");
    }

    @Test
    @DisplayName("источник периода: месяцы шапки, если они есть, иначе первая колонка-дата, иначе дата загрузки")
    void periodSources() {
        Column january = column(2, "План / январь", SbpColumns.ROLE_NUM, null, "");
        Column halfYear = column(2, "План / январь-июнь", SbpColumns.ROLE_NUM, null, "");
        Column quarter = column(2, "II чорак / сумма", SbpColumns.ROLE_NUM, null, "");
        Column day = column(3, "Сана", SbpColumns.ROLE_DATE, null, "");

        Period byHeader = SbpCheck.period(List.of(january, day), null);
        assertThat(byHeader.options().stream().map(PeriodOption::source).toList())
                .containsExactly(SbpCheck.PERIOD_HEADER, "D", SbpCheck.PERIOD_LOAD);
        assertThat(byHeader.selected()).isEqualTo(SbpCheck.PERIOD_HEADER);
        assertThat(SbpCheck.period(List.of(january, day), "D").selected()).isEqualTo("D");
        assertThat(SbpCheck.period(List.of(january, day), "Z").selected())
                .as("a source that is no longer there gives way to the one the program chooses")
                .isEqualTo(SbpCheck.PERIOD_HEADER);
        assertThat(SbpCheck.period(List.of(halfYear, day), null).selected())
                .as("two months on one floor name no month")
                .isEqualTo("D");
        assertThat(SbpCheck.period(List.of(quarter), null).selected()).isEqualTo(SbpCheck.PERIOD_HEADER);
        assertThat(SbpCheck.period(List.of(halfYear), null).selected()).isEqualTo(SbpCheck.PERIOD_LOAD);
    }

    @Test
    @DisplayName("источник периода «месяцы шапки» остаётся, когда колонку переименовали: месяц читается из шапки файла")
    void periodOfHeaderSurvivesRename() {
        Column renamed = column(2, "Сентябрь 2026 / Сумма выдачи, тыс.", "Сумма выдачи", SbpColumns.ROLE_NUM);
        Column monthOnlyInName = column(2, "Сумма выдачи, тыс.", "Сентябрь / Сумма", SbpColumns.ROLE_NUM);
        Column day = column(3, "Сана", SbpColumns.ROLE_DATE, null, "");

        Period period = SbpCheck.period(List.of(renamed, day), null);
        assertThat(period.options().stream().map(PeriodOption::source).toList())
                .containsExactly(SbpCheck.PERIOD_HEADER, "D", SbpCheck.PERIOD_LOAD);
        assertThat(period.selected()).isEqualTo(SbpCheck.PERIOD_HEADER);
        assertThat(SbpCheck.period(List.of(monthOnlyInName, day), null).selected())
                .as("a month a person wrote into the name is not a month of the file")
                .isEqualTo("D");
    }

    private static Column column(int index, String name, String role, @Nullable String by, String fb) {
        return column(index, name, name, role, by, fb);
    }

    private static Column column(int index, String fileName, String name, String role) {
        return column(index, fileName, name, role, null, "");
    }

    private static Column column(int index, String fileName, String name, String role, @Nullable String by, String fb) {
        return new Column(
                index,
                SbpSheet.columnLetters(index),
                fileName,
                name,
                List.of(),
                role,
                false,
                null,
                null,
                List.of(),
                by,
                by == null ? null : Boolean.TRUE,
                false,
                1,
                fb,
                false,
                false,
                null,
                null,
                null);
    }

    /** A link to the book of banks by code, with the choice for an empty cell a person made. */
    private static Column link(int index, String empty, String fb, @Nullable String fbBy) {
        return new Column(
                index,
                SbpSheet.columnLetters(index),
                "Банк",
                "Банк",
                List.of(),
                "ref:1",
                false,
                null,
                null,
                List.of(),
                SbpColumns.BY_CODE,
                empty.equals(SbpColumns.EMPTY_SKIP),
                true,
                1,
                fb,
                false,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                empty,
                fbBy);
    }

    private static Column plain(int index, String role) {
        return column(index, "Колонка " + index, role, null, "");
    }

    /** A link whose empty cell is taken from column B, looked for by the field given. */
    private static List<Column> spared(@Nullable String fbBy) {
        return List.of(link(0, SbpColumns.EMPTY_SPARE, "B", fbBy), plain(1, SbpColumns.ROLE_TEXT));
    }

    private static Row row(int rowNo, @Nullable Cell... cells) {
        return new Row(rowNo, cells);
    }

    private static Cell text(String text) {
        return new Cell(text, false);
    }

    private static Cell number(String text) {
        return new Cell(text, true);
    }

    private static Cell date(String day) {
        return new Cell(day, true);
    }
}
