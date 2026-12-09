package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnEdit;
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
        assertThat(columns.get(0).emptyMode())
                .as("a link of a new file loads the rows with an empty cell until a person says otherwise")
                .isEqualTo(SbpColumns.EMPTY_LOAD);
        assertThat(columns.get(0).req()).isFalse();
        assertThat(columns.get(4).formula())
                .as("the total equals the sum of the three months in every row")
                .isEqualTo(new Formula("sum", List.of("B", "C", "D"), null, null, false, 5, 5));
        assertThat(columns.get(5).formula())
                .as("the share equals January divided by the total")
                .isEqualTo(new Formula("ratio", List.of(), "B", "E", false, 5, 5));
        assertThat(columns.get(1).examples()).containsExactly("10", "11", "5");
    }

    @Test
    @DisplayName(
            "процент — текст; слово-показатель верхнего этажа даёт число; номер — считать разные; без названия — не грузить")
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

        Sheet sheet =
                sheet(Map.of(), row("Банк", null, "Изоҳ"), row("001", "TEST хвост", "TEST а"), row("002", null, null));
        List<Column> columns = SbpColumns.guess(sheet, books);
        assertThat(columns.get(1).hidden()).isTrue();
        assertThat(columns.get(1).junk()).isNotNull();
        assertThat(columns.get(1).junk().args()).containsEntry("filled", 1).containsEntry("total", 2);
    }

    @Test
    @DisplayName(
            "ссылка по названию при колонке-коде того же справочника — текст; числа с формулами другого листа — текст")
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
                Map.of(),
                row("Ҳудуд", "Кредит сони"),
                row("TEST а", 1),
                row("TEST б", 1),
                row("TEST в", 2),
                row("TEST г", 4));

        Prepared prepared = SbpTotals.prepare(SbpColumns.guess(sheet, new SbpBooks(List.of())), sheet);

        assertThat(prepared.totals())
                .as("row 4 equals rows 2-3 too, but only the last row may be a total here")
                .containsExactly(new Total(5, new Why(SbpTotals.WHY_ABOVE, "", 2, 4, false)));
        assertThat(prepared.cuts()).isEmpty();
    }

    @Test
    @DisplayName(
            "значение ищется по коду, по коду с нулями впереди, по названию и по названию с именем родителя; правила «Другие коды» нет")
    void lookup() {
        SbpBooks books = new SbpBooks(List.of(BANK, BRANCH));

        assertThat(SbpBookNames.fullName(BRANCH, BRANCH.rows().getFirst())).isEqualTo("TEST Чилонзор филиали");
        assertThat(books.lookup(BRANCH, "10", By.CODE)).isEqualTo(new Hit("10", false, false));
        assertThat(books.lookup(BRANCH, "0010", By.CODE)).isEqualTo(new Hit("10", false, false));
        assertThat(books.lookup(BRANCH, "78", By.CODE))
                .as("a code written in a column named \"other codes\" finds no row: the rule is gone")
                .isNull();
        assertThat(books.lookup(BRANCH, "78", By.NAME)).isNull();
        assertThat(books.lookup(BRANCH, " test  «чилонзор» филиали", By.NAME)).isEqualTo(new Hit("10", false, true));
        assertThat(books.lookup(BRANCH, "TEST банк 1 TEST Чилонзор", By.ANY)).isEqualTo(new Hit("10", false, true));
        assertThat(books.lookup(BRANCH, "TEST нет такого", By.ANY)).isNull();
        assertThat(books.siblings(BANK)).isEmpty();
    }

    @Test
    @DisplayName(
            "вид кода: значение ищется по коду вида, названного колонкой; мастер сам берёт вид, по которому находится больше значений")
    void kindsOfCode() {
        Book district = new Book(
                3,
                "Район",
                3,
                "",
                false,
                List.of(new BookCol("k", "Код (4 знака)", Kind.CODE, null)),
                List.of(
                        new BookRow("1", "TEST район 1", Map.of("k", "0301")),
                        new BookRow("2", "TEST район 2", Map.of("k", "0302; 0399")),
                        new BookRow("3", "TEST район 3", Map.of())),
                List.of());
        SbpBooks books = new SbpBooks(List.of(BANK, district));

        assertThat(SbpBookNames.kinds(district)).extracting(BookCol::key).containsExactly("k");
        assertThat(books.lookup(district, "0302", By.CODE))
                .as("the own code of the book knows nothing of another kind")
                .isNull();
        assertThat(books.lookup(district, "0302", By.CODE, "k")).isEqualTo(new Hit("2", true, false));
        assertThat(books.lookup(district, "0399", By.CODE, "k"))
                .as("a row may go by several codes of a kind")
                .isEqualTo(new Hit("2", true, false));
        assertThat(books.lookup(district, "2", By.CODE, "k"))
                .as("the own code is not a code of the kind")
                .isNull();
        assertThat(books.lookup(district, "0301", By.CODES)).isEqualTo(new Hit("1", true, false));
        assertThat(books.lookup(district, "0301", By.ANY)).isEqualTo(new Hit("1", true, false));
        assertThat(books.lookup(district, "0301", By.NAME)).isNull();
        assertThat(books.lookup(district, "0301", By.CODE, "gone"))
                .as("a kind the book no longer has finds nothing")
                .isNull();

        Sheet sheet = sheet(
                Map.of(),
                row("Район коди", "Район", "Сумма"),
                row("0301", "1", 10),
                row("0302", "2", 20),
                row("0399", "2", 5),
                row("0301", "3", 7));
        List<Column> columns = SbpColumns.guess(sheet, books);

        assertThat(columns.stream().map(Column::role)).containsExactly("ref:3", "ref:3", "num");
        assertThat(columns.get(0).kind())
                .as("four values of four are codes of the kind")
                .isEqualTo("k");
        assertThat(columns.get(0).by()).isEqualTo("code");
        assertThat(columns.get(1).kind()).as("the own codes of the book").isNull();
        assertThat(SbpColumns.kindKnown("ref:3", "k", books)).isTrue();
        assertThat(SbpColumns.kindKnown("ref:3", "gone", books)).isFalse();
        assertThat(SbpColumns.kindKnown("ref:1", "k", books)).isFalse();
    }

    @Test
    @DisplayName(
            "запасную колонку программа подбирает сама только колонке, сохранённой до выбора из трёх; у нового файла третий пункт сам не включается")
    void spareColumnIsGuessedOnlyForAColumnKeptBefore() {
        Book district = new Book(
                6, "Район", 4, "", false, List.of(), List.of(new BookRow("0301", "TEST район 1", Map.of())), List.of());
        Book office = new Book(
                5,
                "Офис",
                2,
                "",
                false,
                List.of(new BookCol("k", "Код района", Kind.CODE, null), new BookCol("d", "Район", Kind.REF, 6L)),
                List.of(new BookRow("10", "TEST офис", Map.of("k", "0301", "d", "0301"))),
                List.of());
        SbpBooks books = new SbpBooks(List.of(office, district));
        Sheet sheet = sheet(Map.of(), row("Офис", "Район", "Сумма"), row("10", "0301", 1), row(null, "0301", 2));

        List<Column> kept = SbpColumns.settle(
                List.of(link(0, "Офис", "ref:5", null), link(1, "Район", "ref:6", null)), sheet, books);
        assertThat(kept.get(0).fb())
                .as("kept before the choice of three: the program chooses the spare column as it did")
                .isEqualTo("B");
        assertThat(kept.get(0).fbAuto()).isTrue();
        assertThat(kept.get(0).emptyMode()).isEqualTo(SbpColumns.EMPTY_SPARE);
        assertThat(kept.get(0).req()).as("the first link was required").isTrue();
        ColumnEdit hide = new ColumnEdit("B", null, null, Boolean.TRUE, null, null, null, null, null, null, null, null);
        assertThat(edited(kept, sheet, books, hide).get(0).fb())
                .as("its spare column is not loaded any more: the column stays as it was kept, no other is chosen")
                .isEqualTo("B");

        List<Column> fresh = SbpColumns.settle(
                List.of(
                        link(0, "Офис", "ref:5", SbpColumns.EMPTY_LOAD),
                        link(1, "Район", "ref:6", SbpColumns.EMPTY_LOAD)),
                sheet,
                books);
        assertThat(fresh.get(0).fb())
                .as("a link of a new file gets no spare column by itself")
                .isEmpty();
        assertThat(fresh.get(0).emptyMode()).isEqualTo(SbpColumns.EMPTY_LOAD);

        List<Column> guessed = SbpColumns.guess(sheet, books);
        assertThat(guessed.stream().filter(Column::link).map(Column::emptyMode))
                .as("whatever the program takes for a link in a new file, its empty cells are loaded")
                .containsOnly(SbpColumns.EMPTY_LOAD);
        assertThat(guessed.stream().filter(Column::link).map(Column::fb)).containsOnly("");
    }

    @Test
    @DisplayName(
            "колонку сделали справочником руками: у неё сразу «Загрузить строку», запасной нет — и после «справочник → текст → справочник» тоже")
    void columnMadeALinkByAPersonLoadsItsEmptyCells() {
        Book district = new Book(
                6, "Район", 4, "", false, List.of(), List.of(new BookRow("0301", "TEST район 1", Map.of())), List.of());
        Book office = new Book(
                5,
                "Офис",
                2,
                "",
                false,
                List.of(new BookCol("k", "Код района", Kind.CODE, null), new BookCol("d", "Район", Kind.REF, 6L)),
                List.of(new BookRow("10", "TEST офис", Map.of("k", "0301", "d", "0301"))),
                List.of());
        SbpBooks books = new SbpBooks(List.of(office, district));
        Sheet sheet = sheet(Map.of(), row("Офис", "Район", "Сумма"), row("10", "0301", 1), row(null, "0301", 2));
        // Kept before the choice of three: the first link is required and has a spare column the program chose.
        List<Column> kept = SbpColumns.settle(
                List.of(link(0, "Офис", "ref:5", null), link(1, "Район", "ref:6", null)), sheet, books);
        assertThat(kept.get(0).fb()).isEqualTo("B");

        List<Column> asText = edited(kept, sheet, books, role("A", SbpColumns.ROLE_TEXT));
        assertThat(asText.get(0).fb()).as("a text has no spare column").isEmpty();
        assertThat(asText.get(0).empty()).isNull();

        Column again = edited(asText, sheet, books, role("A", "ref:5")).get(0);
        assertThat(again.empty())
                .as("made a link by a person: the row with an empty cell is loaded, as in a new file")
                .isEqualTo(SbpColumns.EMPTY_LOAD);
        assertThat(again.req()).isFalse();
        assertThat(again.fb())
                .as("no spare column comes back or is chosen by the program")
                .isEmpty();
        assertThat(again.loadsEmpty()).isTrue();
    }

    @Test
    @DisplayName(
            "запасная колонка перестала загружаться — у ссылки её больше нет; выбрать запасной незагружаемую колонку нельзя")
    void columnThatIsNotLoadedIsNobodysSpare() {
        Book district = new Book(
                6, "Район", 4, "", false, List.of(), List.of(new BookRow("0301", "TEST район 1", Map.of())), List.of());
        SbpBooks books = new SbpBooks(List.of(district));
        Sheet sheet = sheet(Map.of(), row("Район", "Название", "Сумма"), row("0301", "TEST район 1", 1));
        List<Column> start = SbpColumns.settle(SbpColumns.guess(sheet, books), sheet, books);
        List<Column> linked = edited(start, sheet, books, role("A", "ref:6"), role("B", SbpColumns.ROLE_TEXT));

        ColumnEdit spare = new ColumnEdit(
                "A", null, null, null, null, null, "B", null, null, null, null, null, SbpColumns.EMPTY_SPARE, null);
        List<Column> spared = edited(linked, sheet, books, spare);
        assertThat(spared.get(0).spare()).isEqualTo("B");

        ColumnEdit hide = new ColumnEdit("B", null, null, Boolean.TRUE, null, null, null, null, null, null, null, null);
        List<Column> hidden = edited(spared, sheet, books, hide);
        assertThat(hidden.get(0).fb())
                .as("the spare column is not loaded any more: the link names none")
                .isEmpty();
        assertThat(hidden.get(0).emptyMode()).isEqualTo(SbpColumns.EMPTY_SPARE);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> edited(hidden, sheet, books, spare))
                .as("a column that is not loaded cannot be chosen as a spare one")
                .isInstanceOf(RuntimeException.class);
    }

    private static ColumnEdit role(String letters, String role) {
        return new ColumnEdit(letters, null, role, null, null, null, null, null, null, null, null, null);
    }

    /** The columns after the changes of a person, as the page of the columns keeps them. */
    private static List<Column> edited(List<Column> columns, Sheet sheet, SbpBooks books, ColumnEdit... changes) {
        List<SbpColumnShapes.Col> cols = SbpColumns.working(columns);
        for (ColumnEdit change : changes) {
            SbpColumnEdits.apply(change, cols, books, List.of());
        }
        return SbpColumns.settle(cols.stream().map(SbpColumnShapes.Col::column).toList(), sheet, books);
    }

    /** A link by code; {@code empty} null — as a column kept before the choice "when a cell is empty" was there. */
    private static Column link(int index, String name, String role, @org.jspecify.annotations.Nullable String empty) {
        return new Column(
                index,
                SbpSheet.columnLetters(index),
                name,
                name,
                List.of(),
                role,
                false,
                null,
                null,
                List.of(),
                SbpColumns.BY_CODE,
                empty == null ? null : Boolean.FALSE,
                false,
                1,
                "",
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                empty,
                null);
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
