package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The names a person gave the columns of a load go to the file brought as its new period. */
class SbpColumnNamesTest {

    @Test
    @DisplayName(
            "сентябрь: «Сентябрь 2026 / Сумма выдачи, тыс.» переименована в «Сумма выдачи» — октябрь той же формы получает это название и выбранный показатель")
    void newMonthTakesTheNameOfTheColumn() {
        List<Column> september = List.of(
                column("A", "Отделение", "Отделение", null),
                column("B", "Сентябрь 2026 / Количество", "Сентябрь 2026 / Количество", null),
                column("C", "Сентябрь 2026 / Сумма выдачи, тыс.", "Сумма выдачи", "Выдано"));
        List<Column> october = List.of(
                column("A", "Отделение", "Отделение", null),
                column("B", "Октябрь 2026 / Количество", "Октябрь 2026 / Количество", null),
                column("C", "Октябрь 2026 / Сумма выдачи, тыс.", "Октябрь 2026 / Сумма выдачи, тыс.", null));

        List<Column> taken = SbpColumnNames.takenOver(october, september);

        assertThat(taken)
                .extracting(Column::name)
                .as("only the renamed column takes a name; the others keep the header of October")
                .containsExactly("Отделение", "Октябрь 2026 / Количество", "Сумма выдачи");
        assertThat(taken)
                .extracting(Column::fileName)
                .as("the header of the file stays: the month is read from it")
                .containsExactly("Отделение", "Октябрь 2026 / Количество", "Октябрь 2026 / Сумма выдачи, тыс.");
        assertThat(taken.get(2).measure()).isEqualTo("Выдано");
    }

    @Test
    @DisplayName(
            "название не переходит: другая колонка под теми же буквами, название с месяцем, колонка уже названа человеком")
    void nameStaysWhereItWouldMislead() {
        List<Column> september = List.of(
                column("B", "Сентябрь 2026 / Количество", "Кредиты", null),
                column("C", "Сентябрь 2026 / Сумма", "Сентябрь 2026 / Выдано", null),
                column("D", "Сентябрь 2026 / Сумма", "Выдано", null),
                column("E", "Сентябрь", "План месяца", null));
        List<Column> october = List.of(
                column("B", "Октябрь 2026 / Остаток", "Октябрь 2026 / Остаток", null),
                column("C", "Октябрь 2026 / Сумма", "Октябрь 2026 / Сумма", null),
                column("D", "Октябрь 2026 / Сумма", "Погашено", null),
                column("E", "Октябрь", "Октябрь", null));

        assertThat(SbpColumnNames.takenOver(october, september))
                .extracting(Column::name)
                .containsExactly("Октябрь 2026 / Остаток", "Октябрь 2026 / Сумма", "Погашено", "Октябрь");
        assertThat(SbpColumnNames.takenOver(october, List.of()))
                .as("an earlier load without columns changes nothing")
                .isEqualTo(october);
    }

    private static Column column(String letters, String fileName, String name, @Nullable String measure) {
        return new Column(
                letters.charAt(0) - 'A',
                letters,
                fileName,
                name,
                List.of(),
                SbpColumns.ROLE_NUM,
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
}
