package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Place;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The rules that tie the loads of one form: the memory of columns by the signature of a header, and "the whole file
 * belongs to" by the name of the file, of the sheet, by the header and the cells above it. Only TEST data.
 */
class SbpFormRulesTest {

    private static final Book REGION = new Book(
            1,
            "Область",
            2,
            "",
            false,
            List.of(),
            List.of(
                    new BookRow("26", "TEST Тошкент шаҳри", Map.of()),
                    new BookRow("27", "TEST Самарқанд вилояти", Map.of())),
            List.of());

    private static final Book DISTRICT = new Book(
            2,
            "Район",
            4,
            "",
            true,
            List.of(new BookCol("r", "Область", Kind.REF, 1L)),
            List.of(new BookRow("2601", "TEST Чилонзор", Map.of("r", "26"))),
            List.of(new BookRole(7, "куда выдан")));

    private static final Book PROGRAM = new Book(
            3,
            "Программа",
            10,
            "",
            false,
            List.of(),
            List.of(
                    new BookRow("ПҚ-312", "TEST Маҳалла лойиҳаси", Map.of()),
                    new BookRow("77", "TEST Ёшлар дафтари", Map.of()),
                    new BookRow("А3", "TEST иккинчи", Map.of())),
            List.of());

    private static final SbpBooks BOOKS = new SbpBooks(List.of(REGION, DISTRICT, PROGRAM));

    @Test
    @DisplayName("память колонок: файл с той же шапкой получает роли, имена и галочки, оставленные человеком")
    void memoIsTakenBySignature() {
        Sheet first = sheet(
                0,
                row("Район коди", "Сумма", "Изоҳ", null),
                row("2601", 10, "TEST а", "TEST хвост"),
                row("2601", 20, "TEST б", null));
        List<Column> guessed = SbpColumns.guess(first, BOOKS);
        assertThat(guessed.stream().map(Column::role)).containsExactly("ref:2", "num", "text", "text");
        assertThat(guessed.get(3).hidden())
                .as("a column the header has no name for is not loaded")
                .isTrue();

        List<Column> left = new ArrayList<>();
        left.add(with(guessed.get(0), "ref:2:7", "Район выдачи", false));
        left.add(with(guessed.get(1), "num", "Сумма кредита", false));
        left.add(with(guessed.get(2), "text", "Изоҳ", true));
        left.add(guessed.get(3));

        Sheet next = sheet(0, row("Район коди", "Сумма", "Изоҳ"), row("2601", 5, "TEST в"));
        assertThat(SbpColumns.signature(next))
                .as("the unnamed column is not a part of the signature: it may hold nothing in another period")
                .isEqualTo(SbpColumns.signature(left));
        List<Column> remembered = SbpColumns.guess(next, BOOKS, left);
        assertThat(remembered.stream().map(Column::role)).containsExactly("ref:2:7", "num", "text");
        assertThat(remembered.stream().map(Column::name)).containsExactly("Район выдачи", "Сумма кредита", "Изоҳ");
        assertThat(remembered.get(2).hidden()).isTrue();
        assertThat(remembered.get(0).by())
                .as("how the values are looked for is found anew")
                .isEqualTo("code");
        assertThat(remembered.get(0).examples())
                .as("the examples are of the new file")
                .containsExactly("2601");
    }

    @Test
    @DisplayName("память колонок не берётся частично: новая названная колонка или пропавшая роль — догадка заново")
    void memoIsTakenWholeOrNotAtAll() {
        Sheet sheet = sheet(0, row("Район коди", "Сумма"), row("2601", 10));
        List<Column> guessed = SbpColumns.guess(sheet, BOOKS);
        List<Column> left = List.of(with(guessed.get(0), "text", "Мой район", false), guessed.get(1));

        Sheet wider = sheet(0, row("Район коди", "Сумма", "Сана"), row("2601", 10, "01.05.2026"));
        assertThat(SbpColumns.signature(wider)).isNotEqualTo(SbpColumns.signature(left));
        assertThat(SbpColumns.guess(wider, BOOKS, left).getFirst().role())
                .as("a named column the memory does not know: the memory is not taken")
                .isEqualTo("ref:2");

        List<Column> gone = List.of(with(guessed.get(0), "ref:99", "Мой район", false), guessed.get(1));
        List<Column> anew = SbpColumns.guess(sheet, BOOKS, gone);
        assertThat(anew.getFirst().role()).as("the book of the memory is gone").isEqualTo("ref:2");
        assertThat(anew.getFirst().name()).isEqualTo("Район коди");

        List<Column> noRole = List.of(with(guessed.get(0), "ref:2:8", "Мой район", false), guessed.get(1));
        assertThat(SbpColumns.guess(sheet, BOOKS, noRole).getFirst().role())
                .as("the role of the memory is gone")
                .isEqualTo("ref:2");
        assertThat(SbpColumns.guess(sheet, BOOKS, left).getFirst().name()).isEqualTo("Мой район");
    }

    @Test
    @DisplayName("ячейки над шапкой: только текст, с адресом, как лежат на листе")
    void cellsAboveTheHeader() {
        Sheet sheet = sheet(
                2,
                row("TEST Тошкент шаҳри бўйича", null, 2026),
                row(null, "  ", "01.05.2026 ҳолатига"),
                row("Район коди", "Сумма"),
                row("2601", 10));
        assertThat(sheet.above())
                .containsExactly(new Above("A1", "TEST Тошкент шаҳри бўйича"), new Above("C2", "01.05.2026 ҳолатига"));
    }

    @Test
    @DisplayName(
            "весь файл относится к: строка справочника находится по названию и по коду в имени файла, листе, шапке и над таблицей")
    void rowIsFoundInThePlaces() {
        List<Column> loaded = SbpCheck.loaded(SbpColumns.guess(
                sheet(
                        0,
                        row("TEST Маҳалла лойиҳаси / сони", "TEST Маҳалла лойиҳаси / сумма", "Изоҳ"),
                        row(1, 10, "TEST а")),
                BOOKS));
        List<Place> places = SbpFileKeys.places(
                "TEST toshkent shahri 2026.XLSX",
                "ПҚ-312",
                loaded,
                List.of(new Above("B2", "TEST Самарканд вилояти, 77")));
        assertThat(places.stream().map(Place::where)).containsExactly("file", "sheet", "floor", "above:B2");
        assertThat(places.getFirst().text())
                .as("the tail of the file name is left out")
                .isEqualTo("TEST toshkent shahri 2026");

        List<Candidate> found = SbpFileKeys.candidates(places, BOOKS);
        assertThat(SbpFileKeys.of(found, REGION.id()).stream().map(Candidate::code))
                .as("Latin spelling is read as Cyrillic; a long word may differ by one letter")
                .containsExactly("26", "27");
        assertThat(SbpFileKeys.of(found, REGION.id()).getFirst().where()).containsExactly("file");
        assertThat(SbpFileKeys.of(found, REGION.id()).get(1).where()).containsExactly("above:B2");
        List<Candidate> programs = SbpFileKeys.of(found, PROGRAM.id());
        assertThat(programs.stream().map(Candidate::code))
                .as("a code with letters fits; a short number (77) is not looked for as a code")
                .containsExactly("ПҚ-312");
        assertThat(programs.getFirst().where())
                .as("by the code on the sheet and by the name on the floor most columns share")
                .containsExactly("sheet", "floor");
        assertThat(programs.getFirst().name()).isEqualTo("TEST Маҳалла лойиҳаси");
    }

    @Test
    @DisplayName("весь файл относится к: общий этаж шапки — тот, что есть у половины колонок и не меньше чем у двух")
    void sharedFloors() {
        assertThat(SbpFileKeys.sharedFloors(List.of("Жами / сони", "Жами / сумма", "Изоҳ", "Сана")))
                .containsExactly("Жами");
        assertThat(SbpFileKeys.sharedFloors(List.of("Жами / сони", "Жами / сумма", "Изоҳ", "Сана", "Район")))
                .as("two columns of five is less than a half")
                .isEmpty();
        assertThat(SbpFileKeys.sharedFloors(List.of("Жами / Жами")))
                .as("one column shares nothing")
                .isEmpty();
    }

    @Test
    @DisplayName("весь файл относится к: путь к справочнику — колонка основной роли, прямо или по связи справочников")
    void pathByColumns() {
        List<Column> byDistrict =
                SbpCheck.loaded(SbpColumns.guess(sheet(0, row("Район коди", "Сумма"), row("2601", 10)), BOOKS));
        assertThat(SbpFileKeys.hasPath(byDistrict, DISTRICT, BOOKS)).isTrue();
        assertThat(SbpFileKeys.hasPath(byDistrict, REGION, BOOKS))
                .as("the district names its region: the file has a way to the region")
                .isTrue();
        assertThat(SbpFileKeys.hasPath(byDistrict, PROGRAM, BOOKS)).isFalse();

        List<Column> byRole = List.of(with(byDistrict.getFirst(), "ref:2:7", "Район выдачи", false), byDistrict.get(1));
        assertThat(SbpFileKeys.hasPath(byRole, DISTRICT, BOOKS))
                .as("a column of an added role does not lead to the book by its main role")
                .isFalse();
    }

    private static Column with(Column column, String role, String name, boolean hidden) {
        return new Column(
                column.index(),
                column.letters(),
                column.fileName(),
                name,
                column.examples(),
                role,
                hidden,
                column.formula(),
                column.note(),
                column.formulaSheets(),
                column.by(),
                column.req(),
                column.reqSet(),
                column.unit(),
                column.fb(),
                column.fbAuto(),
                column.fbSet(),
                column.sibling(),
                column.junk(),
                column.kind());
    }

    @SafeVarargs
    private static Sheet sheet(int headerRow, List<Cell>... rows) {
        return Sheet.of(new Full(List.of(rows), List.of(), Map.of()), new Header(headerRow, headerRow, 0));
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
