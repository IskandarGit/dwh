package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.By;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.FormulaStat;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Why;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What the columns of a sheet hold, the rows of totals and the cuts: general rules, only TEST data. */
class SbpColumnsGuessTest {

    private static final Book BANK = new Book(
            1,
            "Банк",
            3,
            "",
            false,
            List.of(),
            List.of(
                    new BookRow("001", "TEST банк 1", Map.of()),
                    new BookRow("002", "TEST банк 2", Map.of()),
                    new BookRow("003", "TEST банк 3", Map.of())),
            List.of());

    private static final Book BRANCH = new Book(
            2,
            "Филиал (офис)",
            5,
            "",
            false,
            List.of(
                    new BookCol("b", "Банк", Kind.REF, 1L),
                    new BookCol("o", "Другие коды", Kind.TEXT, null),
                    new BookCol("t", "Тип", Kind.TEXT, null)),
            List.of(new BookRow("10", "TEST Чилонзор", Map.of("b", "001", "o", "77; 78", "t", "филиали"))),
            List.of());

    @Test
    @DisplayName("роли по словам шапки, поиск по коду, сумма колонок и доля находятся по числам листа")
    void rolesSumAndRatio() {
        Sheet sheet = sheet(
                Map.of(),
                row("Банк коди", "Январь сумма", "Февраль сумма", "Март сумма", "Жами сумма", "Улуш", "Изоҳ"),
                row("001", 10, 20, 35, 65, 0.1538, "TEST а"),
                row("002", 11, 22, 30, 63, 0.1746, "TEST б"),
                row("003", 5, 9, 40, 54, 0.0926, "TEST в"),
                row("001", 7, 3, 21, 31, 0.2258, "TEST г"),
                row("002", 8, 6, 50, 64, 0.125, "TEST д"));

        List<Column> columns = SbpColumns.guess(sheet, new SbpBooks(List.of(BANK, BRANCH)));

        assertThat(columns.stream().map(Column::role))
                .containsExactly("ref:1", "num", "num", "num", "calc", "calc", "text");
        assertThat(columns.get(0).by()).isEqualTo("code");
        assertThat(columns.get(0).req()).isTrue();
        assertThat(columns.get(4).formula())
                .as("the total equals the sum of the three months in every row")
                .isEqualTo(new Formula("sum", List.of("B", "C", "D"), null, null, false, 5, 5));
        assertThat(columns.get(5).formula())
                .as("the share equals January divided by the total")
                .isEqualTo(new Formula("ratio", List.of(), "B", "E", false, 5, 5));
        assertThat(columns.get(1).examples()).containsExactly("10", "11", "5");
    }

    @Test
    @DisplayName("процент — текст; слово-показатель верхнего этажа даёт число; номер — считать разные; без названия — не грузить")
    void rolesByFloors() {
        SbpBooks books = new SbpBooks(List.of(BANK, BRANCH));

        assertThat(SbpColumns.roleByWords("Бажарилиши фоизда", books)).isEqualTo("text");
        assertThat(SbpColumns.roleByWords("Ажратилган кредит / Январь", books)).isEqualTo("num");
        assertThat(SbpColumns.roleByWords("Шартнома рақами", books)).isEqualTo("id");
        assertThat(SbpColumns.roleByWords("Берилган сана", books)).isEqualTo("date");
        assertThat(SbpColumns.roleByWords("Филиал коди", books)).isEqualTo("ref:2");
        assertThat(SbpColumns.roleByWords("Bank nomi", books)).isEqualTo("ref:1");
        assertThat(SbpColumns.roleByWords("Банк / шундан / январь", books))
                .as("the floors above the lowest give a measure, never a book")
                .isEqualTo("text");

        Sheet sheet = sheet(Map.of(), row("Банк", null, "Изоҳ"), row("001", "TEST хвост", "TEST а"), row("002", null, null));
        List<Column> columns = SbpColumns.guess(sheet, books);
        assertThat(columns.get(1).hidden()).isTrue();
        assertThat(columns.get(1).junk()).isNotNull();
        assertThat(columns.get(1).junk().args()).containsEntry("filled", 1).containsEntry("total", 2);
    }

    @Test
    @DisplayName("ссылка по названию при колонке-коде того же справочника — текст; числа с формулами другого листа — текст")
    void demotions() {
        Sheet sheet = sheet(
                Map.of(2, new FormulaStat(3, 3, List.of("TEST база"))),
                row("Банк коди", "Банк номи", "Сумма"),
                row("001", "TEST банк 1", 10),
                row("002", "TEST банк 2", 20),
                row("003", "TEST банк 3", 30));

        List<Column> columns = SbpColumns.guess(sheet, new SbpBooks(List.of(BANK)));

        assertThat(columns.stream().map(Column::role)).containsExactly("ref:1", "text", "text");
        assertThat(columns.get(1).note()).isNotNull();
        assertThat(columns.get(1).note().code()).isEqualTo(SbpColumns.NOTE_KEY_EXISTS);
        assertThat(columns.get(1).note().args()).containsEntry("keyLetters", "A");
        assertThat(columns.get(2).formulaSheets()).containsExactly("TEST база");
    }

    @Test
    @DisplayName("итог по слову, итог без слова по сумме строк над ним, два среза одних итогов")
    void totalsAndCuts() {
        Sheet sheet = sheet(
                Map.of(),
                row("Ҳудуд", "Кредит сони"),
                row("Жами", 12),
                row("TEST а", 5),
                row("TEST б", 7),
                row("TEST кесим", 12),
                row("TEST в", 4),
                row("TEST г", 8));
        List<Column> columns = SbpColumns.guess(sheet, new SbpBooks(List.of()));

        Prepared prepared = SbpTotals.prepare(columns, sheet);

        assertThat(columns.stream().map(Column::role)).containsExactly("text", "num");
        assertThat(prepared.rows()).isEqualTo(6);
        assertThat(prepared.totals())
                .containsExactly(
                        new Total(2, new Why(SbpTotals.WHY_WORD, "Жами", 0, 0, false)),
                        new Total(5, new Why(SbpTotals.WHY_ABOVE, "", 3, 4, false)));
        assertThat(prepared.cuts())
                .containsExactly(
                        new Cut(3, 4, List.of("TEST а", "TEST б")), new Cut(6, 7, List.of("TEST в", "TEST г")));
    }

    @Test
    @DisplayName("на листе без слова-итога итог — только последняя строка, равная сумме остальных")
    void totalOnlyAtTheEnd() {
        Sheet sheet = sheet(
                Map.of(), row("Ҳудуд", "Кредит сони"), row("TEST а", 1), row("TEST б", 1), row("TEST в", 2), row("TEST г", 4));

        Prepared prepared = SbpTotals.prepare(SbpColumns.guess(sheet, new SbpBooks(List.of())), sheet);

        assertThat(prepared.totals())
                .as("row 4 equals rows 2-3 too, but only the last row may be a total here")
                .containsExactly(new Total(5, new Why(SbpTotals.WHY_ABOVE, "", 2, 4, false)));
        assertThat(prepared.cuts()).isEmpty();
    }

    @Test
    @DisplayName("значение ищется по коду, по коду с нулями впереди, по другому коду, по названию и по названию с именем родителя")
    void lookup() {
        SbpBooks books = new SbpBooks(List.of(BANK, BRANCH));

        assertThat(SbpBooks.fullName(BRANCH, BRANCH.rows().getFirst())).isEqualTo("TEST Чилонзор филиали");
        assertThat(books.lookup(BRANCH, "10", By.CODE)).isEqualTo(new Hit("10", false, false));
        assertThat(books.lookup(BRANCH, "0010", By.CODE)).isEqualTo(new Hit("10", false, false));
        assertThat(books.lookup(BRANCH, "78", By.CODE)).isEqualTo(new Hit("10", true, false));
        assertThat(books.lookup(BRANCH, "78", By.NAME)).isNull();
        assertThat(books.lookup(BRANCH, " test  «чилонзор» филиали", By.NAME)).isEqualTo(new Hit("10", false, true));
        assertThat(books.lookup(BRANCH, "TEST банк 1 TEST Чилонзор", By.ANY)).isEqualTo(new Hit("10", false, true));
        assertThat(books.lookup(BRANCH, "TEST нет такого", By.ANY)).isNull();
        assertThat(books.siblings(BANK)).isEmpty();
    }

    @SafeVarargs
    private static Sheet sheet(Map<Integer, FormulaStat> formulas, List<Cell>... rows) {
        return Sheet.of(new Full(List.of(rows), List.of(), formulas), new Header(0, 0, 0));
    }

    private static List<Cell> row(Object... values) {
        List<Cell> cells = new ArrayList<>();
        for (Object value : values) {
            if (value == null) {
                cells.add(null);
            } else if (value instanceof Number number) {
                cells.add(new Cell(SbpText.number(number.doubleValue()), true));
            } else {
                cells.add(new Cell(value.toString(), false));
            }
        }
        return cells;
    }
}
