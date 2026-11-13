package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpHeaderGuess;
import com.smartup24.cms.instance.sbp.loads.SbpSheet;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Where the header of a sheet is and what its columns are called: general rules, only TEST data. */
class SbpHeaderGuessTest {

    @Test
    @DisplayName("шапка в одну строку в первой строке листа")
    void oneRowHeader() {
        var rows = sheet(row("Код", "Название", "Сумма"), row(1, "TEST один", 10), row(2, "TEST два", 20));

        Header header = SbpHeaderGuess.guess(rows, List.of());

        assertThat(header).isEqualTo(new Header(0, 0, 0));
        assertThat(SbpHeaderGuess.names(rows, List.of(), header)).containsExactly("Код", "Название", "Сумма");
    }

    @Test
    @DisplayName("заголовок листа и штамп даты над шапкой в шапку не входят")
    void titleAndStampAboveHeader() {
        var rows = sheet(
                row("TEST отчёт за месяц"),
                row(null, null, null, "01.05.2026"),
                row("Код", "Название", "План", "Факт"),
                row(1, "TEST один", 10, 5),
                row(2, "TEST два", 20, 7));

        assertThat(SbpHeaderGuess.guess(rows, List.of())).isEqualTo(new Header(2, 2, 0));
    }

    @Test
    @DisplayName("шапка в две строки с объединёнными ячейками: по вертикали и по горизонтали")
    void twoRowMergedHeader() {
        var rows = sheet(
                row("TEST отчёт"),
                row("Т/р", "Филиал", "План", null, "Факт"),
                row(null, null, "сони", "суммаси", null),
                row(1, "TEST филиал", 3, 300, 2),
                row(2, "TEST офис", 4, 400, 1));
        List<Merge> merges =
                List.of(new Merge(1, 0, 2, 0), new Merge(1, 1, 2, 1), new Merge(1, 2, 1, 3), new Merge(1, 4, 2, 4));

        Header header = SbpHeaderGuess.guess(rows, merges);

        assertThat(header).isEqualTo(new Header(1, 2, 0));
        assertThat(SbpHeaderGuess.names(rows, merges, header))
                .containsExactly("Т/р", "Филиал", "План / сони", "План / суммаси", "Факт");
    }

    @Test
    @DisplayName("число и дата, записанные текстом, — данные, а не шапка")
    void numbersAsTextAreData() {
        var rows = sheet(
                row("Код", "Дата", "Сумма"),
                row("00014", "01.05.2026", "1 250,5"),
                row("00015", "02.05.2026", "300"));

        assertThat(SbpHeaderGuess.guess(rows, List.of())).isEqualTo(new Header(0, 0, 0));
    }

    @Test
    @DisplayName("пустые колонки слева от таблицы в загрузку не идут")
    void emptyColumnsOnTheLeft() {
        var rows = sheet(row(null, null, "Код", "Название"), row(null, null, 1, "TEST один"));

        Header header = SbpHeaderGuess.guess(rows, List.of());

        assertThat(header).isEqualTo(new Header(0, 0, 2));
        assertThat(SbpHeaderGuess.names(rows, List.of(), header)).containsExactly("", "", "Код", "Название");
    }

    @Test
    @DisplayName("«шундан» и «в том числе» берут название соседа слева; колонка без текста в шапке — без названия")
    void ofWhichTakesTheNeighbour() {
        var rows = sheet(
                row("Филиал", "Режа", "шундан аёллар", "в том числе ёшлар", null, "Изоҳ"),
                row("TEST филиал", 10, 4, 3, "хвост", "TEST"));

        Header header = SbpHeaderGuess.guess(rows, List.of());

        assertThat(header).isEqualTo(new Header(0, 0, 0));
        assertThat(SbpHeaderGuess.names(rows, List.of(), header))
                .containsExactly("Филиал", "Режа", "Режа / шундан аёллар", "Режа / в том числе ёшлар", "", "Изоҳ");
    }

    @Test
    @DisplayName("на листе одни числа — шапка не найдена")
    void noWordsNoHeader() {
        assertThat(SbpHeaderGuess.guess(sheet(row(1, 2, 3), row(4, 5, 6)), List.of()))
                .isNull();
        assertThat(SbpHeaderGuess.guess(List.of(), List.of())).isNull();
    }

    @Test
    @DisplayName("буквы колонок как в Excel")
    void columnLetters() {
        assertThat(SbpSheet.columnLetters(0)).isEqualTo("A");
        assertThat(SbpSheet.columnLetters(25)).isEqualTo("Z");
        assertThat(SbpSheet.columnLetters(26)).isEqualTo("AA");
        assertThat(SbpSheet.columnLetters(701)).isEqualTo("ZZ");
    }

    private static List<List<Cell>> sheet(List<Cell>... rows) {
        return List.of(rows);
    }

    /** A number becomes a numeric cell, a text a text cell, null an empty one. */
    private static List<Cell> row(Object... values) {
        List<Cell> cells = new ArrayList<>();
        for (Object value : values) {
            cells.add(value == null ? null : new Cell(String.valueOf(value), value instanceof Number));
        }
        return cells;
    }
}
