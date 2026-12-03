package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.MeasureLine;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The measure of a column: named by the header, or chosen by a person out of the measures the files have. */
class SbpMeasuresTest {

    @Test
    @DisplayName("показатель колонки — нижний этаж шапки, кроме периода; выбранный человеком стоит вместо него")
    void nameByHeaderOrChosen() {
        assertThat(SbpMeasures.name(column("C", "TEST план / режа / Январь", "num", null)))
                .isEqualTo("режа");
        assertThat(SbpMeasures.name(column("C", "Январь", "num", null))).isEqualTo("число");
        assertThat(SbpMeasures.name(column("C", "TEST план / сумма / Январь", "num", "режа")))
                .isEqualTo("режа");
        assertThat(SbpMeasures.name(column("C", "TEST план / сумма", "num", "  ")))
                .isEqualTo("сумма");
        assertThat(SbpMeasures.key("  Режа   2026 ")).isEqualTo(SbpMeasures.key("режа 2026"));
    }

    @Test
    @DisplayName(
            "колонки переименовали в «Выдано за январь» и «Погашено за январь»: два показателя под этими названиями, не одно общее «число»")
    void nameWithMonthGivenByPersonIsTheMeasure() {
        Column issued = renamed("C", "Январь / выдано", "Выдано за январь");
        Column repaid = renamed("D", "Январь / погашено", "Погашено за январь");

        assertThat(SbpMeasures.name(issued)).isEqualTo("Выдано за январь");
        assertThat(SbpMeasures.name(repaid)).isEqualTo("Погашено за январь");
        assertThat(SbpMeasures.name(renamed("E", "Январь / выдано", "Январь / Выдано")))
                .as("a name with floors still loses the floor of the month: the months of one measure stay one")
                .isEqualTo("Выдано");
        assertThat(SbpMeasures.name(column("F", "Январь", "num", null)))
                .as("a header that names only a month, not renamed, counts in the word of the kind as before")
                .isEqualTo("число");
        assertThat(SbpMeasures.lines(List.of(issued, repaid), List.of()))
                .as("two lines of measures on the screen of the wizard")
                .extracting(MeasureLine::name)
                .containsExactly("Выдано за январь", "Погашено за январь");

        List<Col> cols = SbpColumns.working(List.of(issued, repaid));
        SbpColumnEdits.setMeasure(cols.get(0), "режа", cols, List.of(new Known("режа", false)));
        assertThat(cols)
                .as("a measure chosen for one of them does not drag the other along")
                .extracting(col -> col.measure)
                .containsExactly("режа", null);
    }

    @Test
    @DisplayName("название колонки длиннее 500 знаков — отказ: длиннее показатель отчёт не находит")
    void nameOfColumnIsNoLongerThanTheNameOfAMeasure() {
        List<Col> cols = SbpColumns.working(List.of(column("C", "Январь / выдано", "num", null)));
        SbpBooks none = new SbpBooks(List.of());

        SbpColumnEdits.apply(edit("C", "в".repeat(500)), cols, none, List.of());
        assertThat(cols.getFirst().name).hasSize(500);
        assertThatThrownBy(() -> SbpColumnEdits.apply(edit("C", "в".repeat(501)), cols, none, List.of()))
                .isInstanceOf(RuntimeException.class);
        assertThat(cols.getFirst().name).as("a refused name changes nothing").hasSize(500);
    }

    private static SbpColumnsViews.ColumnEdit edit(String letters, String name) {
        return new SbpColumnsViews.ColumnEdit(
                letters, name, null, null, null, null, null, null, null, null, null, null);
    }

    /** A column of numbers whose header {@code fileName} a person renamed {@code name}. */
    private static Column renamed(String letters, String fileName, String name) {
        Column header = column(letters, fileName, "num", null);
        return new Column(
                header.index(),
                header.letters(),
                fileName,
                name,
                header.examples(),
                header.role(),
                header.hidden(),
                header.formula(),
                header.note(),
                header.formulaSheets(),
                header.by(),
                header.req(),
                header.reqSet(),
                header.unit(),
                header.fb(),
                header.fbAuto(),
                header.fbSet(),
                header.sibling(),
                header.junk(),
                header.kind(),
                header.measure());
    }

    @Test
    @DisplayName(
            "показатели файлов: каждый один раз, первым написанием; сумма и счёт документов под одним именем — два показателя")
    void knownMeasures() {
        List<Known> known = SbpMeasures.known(List.of(
                List.of(column("C", "Режа / Январь", "num", null), column("D", "Режа / Февраль", "num", null)),
                List.of(
                        column("C", "режа", "num", null),
                        column("D", "режа", "id", null),
                        column("E", "TEST текст", "text", null),
                        hidden(column("F", "TEST скрытая", "num", null)))));

        assertThat(known).containsExactly(new Known("Режа", false), new Known("режа", true));
    }

    @Test
    @DisplayName(
            "строки показателей листа: по названию шапки, с числом колонок; «стоит отдельно», когда в других файлах такого нет")
    void linesOfSheet() {
        List<Column> columns = List.of(
                column("C", "сумма / Январь", "num", null),
                column("D", "сумма / Февраль", "num", null),
                column("E", "хажм", "num", null),
                column("F", "TEST шартнома", "id", null));
        List<Known> elsewhere = List.of(new Known("режа", false), new Known("Хажм", false));

        assertThat(SbpMeasures.lines(columns, elsewhere))
                .containsExactly(
                        new MeasureLine("C", "сумма", "сумма", false, 2, true),
                        new MeasureLine("E", "хажм", "хажм", false, 1, false),
                        new MeasureLine("F", "TEST шартнома", "TEST шартнома", true, 1, false));
        assertThat(SbpMeasures.lines(columns, List.of()))
                .as("nothing is loaded yet: no measure stands apart from anything")
                .extracting(MeasureLine::alone)
                .containsOnly(false);
    }

    @Test
    @DisplayName(
            "выбор показателя: колонки того же показателя листа идут вместе; пустой выбор — как в шапке; чужой — отказ")
    void choosingMovesTheColumnsOfOneMeasureTogether() {
        List<Col> cols = SbpColumns.working(List.of(
                column("C", "сумма / Январь", "num", null),
                column("D", "сумма / Февраль", "num", null),
                column("E", "хажм", "num", null),
                column("F", "TEST шартнома", "id", null),
                column("G", "TEST изоҳ", "text", null)));
        List<Known> offered =
                List.of(new Known("Режа", false), new Known("хажм", false), new Known("TEST битим", true));

        SbpColumnEdits.setMeasure(cols.get(0), " режа ", cols, offered);
        assertThat(cols).extracting(col -> col.measure).containsExactly("Режа", "Режа", null, null, null);

        SbpColumnEdits.setMeasure(cols.get(1), "", cols, offered);
        assertThat(cols).extracting(col -> col.measure).containsOnlyNulls();

        SbpColumnEdits.setMeasure(cols.get(0), "хажм", cols, offered);
        SbpColumnEdits.setMeasure(cols.get(2), "хажм", cols, offered);
        assertThat(cols)
                .as("a measure chosen for the column whose header names it is the measure of the header")
                .extracting(col -> col.measure)
                .containsExactly("хажм", "хажм", null, null, null);

        assertThatThrownBy(() -> SbpColumnEdits.setMeasure(cols.get(0), "нет такого", cols, offered))
                .as("a measure no file has")
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> SbpColumnEdits.setMeasure(cols.get(0), "TEST битим", cols, offered))
                .as("a count of documents is not a measure of a column of numbers")
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> SbpColumnEdits.setMeasure(cols.get(4), "Режа", cols, offered))
                .as("a text column counts in no measure")
                .isInstanceOf(RuntimeException.class);
        SbpColumnEdits.setMeasure(cols.get(3), "TEST битим", cols, offered);
        assertThat(cols.get(3).measure).isEqualTo("TEST битим");
    }

    @Test
    @DisplayName(
            "выбранный показатель переживает запись колонки в базу и чтение из неё; колонка без него читается как прежде")
    void chosenMeasureIsKeptInJson() {
        tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
        String written = mapper.writeValueAsString(column("C", "TEST план / сумма", "num", "режа"));

        assertThat(mapper.readValue(written, Column.class).measure()).isEqualTo("режа");
        String old = written.replace(",\"measure\":\"режа\"", "");
        assertThat(old).as("a column kept before measures could be chosen").doesNotContain("measure");
        assertThat(mapper.readValue(old, Column.class).measure()).isNull();
    }

    private static Column column(String letters, String name, String role, String measure) {
        return new Column(
                letters.charAt(0) - 'A',
                letters,
                name,
                name,
                List.of(),
                role,
                false,
                null,
                null,
                List.of(),
                null,
                null,
                false,
                1,
                "",
                false,
                false,
                null,
                null,
                null,
                measure);
    }

    private static Column hidden(Column column) {
        return new Column(
                column.index(),
                column.letters(),
                column.fileName(),
                column.name(),
                List.of(),
                column.role(),
                true,
                null,
                null,
                List.of(),
                null,
                null,
                false,
                1,
                "",
                false,
                false,
                null,
                null,
                null,
                column.measure());
    }
}
