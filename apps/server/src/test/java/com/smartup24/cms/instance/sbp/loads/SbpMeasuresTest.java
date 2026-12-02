package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartup24.cms.instance.sbp.loads.SbpColumns.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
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

        SbpLoadColumnsService.setMeasure(cols.get(0), " режа ", cols, offered);
        assertThat(cols).extracting(col -> col.measure).containsExactly("Режа", "Режа", null, null, null);

        SbpLoadColumnsService.setMeasure(cols.get(1), "", cols, offered);
        assertThat(cols).extracting(col -> col.measure).containsOnlyNulls();

        SbpLoadColumnsService.setMeasure(cols.get(0), "хажм", cols, offered);
        SbpLoadColumnsService.setMeasure(cols.get(2), "хажм", cols, offered);
        assertThat(cols)
                .as("a measure chosen for the column whose header names it is the measure of the header")
                .extracting(col -> col.measure)
                .containsExactly("хажм", "хажм", null, null, null);

        assertThatThrownBy(() -> SbpLoadColumnsService.setMeasure(cols.get(0), "нет такого", cols, offered))
                .as("a measure no file has")
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> SbpLoadColumnsService.setMeasure(cols.get(0), "TEST битим", cols, offered))
                .as("a count of documents is not a measure of a column of numbers")
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> SbpLoadColumnsService.setMeasure(cols.get(4), "Режа", cols, offered))
                .as("a text column counts in no measure")
                .isInstanceOf(RuntimeException.class);
        SbpLoadColumnsService.setMeasure(cols.get(3), "TEST битим", cols, offered);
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
