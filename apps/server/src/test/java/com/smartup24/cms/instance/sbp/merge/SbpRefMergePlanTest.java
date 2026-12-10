package com.smartup24.cms.instance.sbp.merge;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.ColumnPlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.NameDiff;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.RolePlan;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.RowLine;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergePlan.Side;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Role;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** How the rows, columns and roles of two reference books are brought together: general rules, only TEST data. */
class SbpRefMergePlanTest {

    private static final long SHORT = 1;
    private static final long LONG = 2;
    private static final long REGION = 3;

    /** The book of short codes: three rows, the third is in no other book. */
    private static Side shortBook(Column... columns) {
        return new Side(
                ref(SHORT, "TEST район (код A)", 3, "TEST офиса"),
                List.of(columns),
                List.of(
                        row(11, SHORT, "1", "TEST район один", Map.of("10", "0101", "12", "R1")),
                        row(12, SHORT, "2", "TEST район два", Map.of("10", "0102", "12", "R1")),
                        row(13, SHORT, "9", "9", Map.of())),
                List.of(new Role(1, SHORT, "TEST выдачи")));
    }

    /** The book of long codes: two of its rows are the second row of the short book. */
    private static Side longBook(Column... columns) {
        return new Side(
                ref(LONG, "TEST район (код B)", 4, ""),
                List.of(columns),
                List.of(
                        row(21, LONG, "0101", "TEST район один", Map.of("20", "1", "22", "R1")),
                        row(22, LONG, "0102", "TEST район ДВА (шаҳар)", Map.of("20", "2", "22", "R2")),
                        row(23, LONG, "0103", "TEST район два, посёлок", Map.of("20", "2", "23", "TEST примечание"))),
                List.of(new Role(2, LONG, "test  ВЫДАЧИ"), new Role(3, LONG, "TEST заёмщика")));
    }

    private static final Column SHORT_TO_LONG = column(10, SHORT, "Код (B)", ColType.REF, LONG);
    private static final Column SHORT_REGION = column(12, SHORT, "Область", ColType.REF, REGION);
    private static final Column LONG_TO_SHORT = column(20, LONG, "Код (A)", ColType.REF, SHORT);
    private static final Column LONG_REGION = column(22, LONG, "Регион", ColType.REF, REGION);
    private static final Column LONG_NOTE = column(23, LONG, "Область", ColType.TEXT, null);

    @Test
    @DisplayName("пары читаются из связи второго справочника: два его кода могут быть одной строкой первого")
    void pairsByTheLinkOfTheAbsorbedBook() {
        SbpRefMergePlan plan = new SbpRefMergePlan(
                shortBook(SHORT_TO_LONG, SHORT_REGION), longBook(LONG_TO_SHORT, LONG_REGION, LONG_NOTE));

        assertThat(plan.how()).isEqualTo(SbpRefMergePlan.HOW_LINK);
        assertThat(plan.pairs())
                .containsExactly(Map.entry("0101", "1"), Map.entry("0102", "2"), Map.entry("0103", "2"));
        assertThat(plan.kindCodes())
                .containsExactly(Map.entry("1", List.of("0101")), Map.entry("2", List.of("0102", "0103")));
        assertThat(plan.keptWithCode()).isEqualTo(2);
        assertThat(plan.carried()).isEmpty();
        assertThat(plan.possible()).isTrue();
        assertThat(plan.codeAfter("0103")).isEqualTo("2");
        assertThat(plan.codeAfter("7777"))
                .as("the absorbed book had no such row")
                .isNull();
        assertThat(plan.nameDiffs())
                .as("names compare without case; a different name is listed, the kept one stays")
                .containsExactly(
                        new NameDiff("0102", "TEST район ДВА (шаҳар)", "2", "TEST район два"),
                        new NameDiff("0103", "TEST район два, посёлок", "2", "TEST район два"));
    }

    @Test
    @DisplayName(
            "колонки: та же — по виду и названию, ссылка — по справочнику; остальные добавляются, занятое имя уточняется")
    void columnsGoOnOrAreAdded() {
        SbpRefMergePlan plan = new SbpRefMergePlan(
                shortBook(SHORT_TO_LONG, SHORT_REGION), longBook(LONG_TO_SHORT, LONG_REGION, LONG_NOTE));

        assertThat(plan.columns())
                .containsExactly(
                        new ColumnPlan("22", "12", "Область", SbpRefMergePlan.COLUMN_SAME, 1),
                        new ColumnPlan("23", null, "Область (TEST район (код B))", SbpRefMergePlan.COLUMN_ADDED, 0));
        assertThat(plan.keptLink()).isEqualTo(SHORT_TO_LONG);
        assertThat(plan.absorbedLink()).isEqualTo(LONG_TO_SHORT);
    }

    @Test
    @DisplayName(
            "роли: одноимённая роль (без регистра и пробелов) сливается, другая переходит; основная остаётся у первого")
    void rolesMoveOrMerge() {
        SbpRefMergePlan plan = new SbpRefMergePlan(shortBook(SHORT_TO_LONG), longBook(LONG_TO_SHORT));

        assertThat(plan.roles())
                .containsExactly(new RolePlan(2, "test  ВЫДАЧИ", 1L), new RolePlan(3, "TEST заёмщика", null));
        assertThat(plan.mainRole()).isEqualTo("TEST офиса");
        assertThat(plan.mainRolesDiffer()).isFalse();
        assertThat(new SbpRefMergePlan(longBook(LONG_TO_SHORT), shortBook(SHORT_TO_LONG)).mainRole())
                .as("a kept book without a name of the main role takes the one of the absorbed book")
                .isEqualTo("TEST офиса");
    }

    @Test
    @DisplayName(
            "строка без пары переносится отдельной строкой под своим кодом; занятый или длинный код — в список и стоп")
    void rowsWithoutAPairAreCarriedOrStop() {
        SbpRefMergePlan carried = new SbpRefMergePlan(longBook(LONG_TO_SHORT), shortBook(SHORT_TO_LONG));
        assertThat(carried.pairs()).containsExactly(Map.entry("1", "0101"), Map.entry("2", "0102"));
        assertThat(carried.carried().stream().map(Row::code)).containsExactly("9");
        assertThat(carried.codeAfter("9")).as("a carried row keeps its code").isEqualTo("9");
        assertThat(carried.possible()).isTrue();

        Side taken = new Side(
                ref(LONG, "TEST район (код B)", 4, ""),
                List.of(LONG_TO_SHORT),
                List.of(
                        row(21, LONG, "0101", "TEST район один", Map.of("20", "1")),
                        row(22, LONG, "9", "TEST чужая", Map.of())),
                List.of());
        SbpRefMergePlan stopped = new SbpRefMergePlan(taken, shortBook());
        assertThat(stopped.blocked()).containsExactly(new RowLine("9", "9", SbpRefMergePlan.WHY_CODE_TAKEN));
        assertThat(stopped.possible()).isFalse();

        Side narrow = new Side(ref(SHORT, "TEST район (код A)", 3, ""), List.of(), List.of(), List.of());
        SbpRefMergePlan tooLong = new SbpRefMergePlan(narrow, longBook());
        assertThat(tooLong.blocked().stream().map(RowLine::why))
                .containsOnly(SbpRefMergePlan.WHY_CODE_TOO_LONG)
                .hasSize(3);
    }

    @Test
    @DisplayName(
            "связь есть только у первого справочника: строка второго, на которую смотрят две строки первого, — в список и стоп")
    void ambiguousBackLinkStops() {
        Side kept = new Side(
                ref(SHORT, "TEST район (код A)", 4, ""),
                List.of(SHORT_TO_LONG),
                List.of(
                        row(11, SHORT, "1", "TEST район один", Map.of("10", "0101")),
                        row(12, SHORT, "2", "TEST район два", Map.of("10", "0102")),
                        row(13, SHORT, "3", "TEST район три", Map.of("10", "0102"))),
                List.of());
        SbpRefMergePlan plan = new SbpRefMergePlan(kept, longBook());

        assertThat(plan.pairs()).containsExactly(Map.entry("0101", "1"));
        assertThat(plan.blocked())
                .containsExactly(new RowLine("0102", "TEST район ДВА (шаҳар)", SbpRefMergePlan.WHY_AMBIGUOUS));
        assertThat(plan.carried().stream().map(Row::code)).containsExactly("0103");
    }

    @Test
    @DisplayName("связи нет: строки сводятся по названию, единственному в обоих справочниках")
    void withoutALinkRowsPairByName() {
        Side kept = new Side(
                ref(SHORT, "TEST район (код A)", 4, ""),
                List.of(),
                List.of(
                        row(11, SHORT, "1", "TEST район один", Map.of()),
                        row(12, SHORT, "2", "TEST центр", Map.of()),
                        row(13, SHORT, "3", "TEST центр", Map.of())),
                List.of());
        Side absorbed = new Side(
                ref(LONG, "TEST район (код B)", 4, ""),
                List.of(),
                List.of(
                        row(21, LONG, "0101", "«test  РАЙОН один»", Map.of()),
                        row(22, LONG, "0102", "TEST центр", Map.of())),
                List.of());
        SbpRefMergePlan plan = new SbpRefMergePlan(kept, absorbed);

        assertThat(plan.how()).isEqualTo(SbpRefMergePlan.HOW_NAME);
        assertThat(plan.pairs()).containsExactly(Map.entry("0101", "1"));
        assertThat(plan.carried().stream().map(Row::code))
                .as("a name two rows share pairs nothing")
                .containsExactly("0102");
    }

    @Test
    @DisplayName(
            "составная колонка поглощаемого справочника переходит со своими частями — по ключам колонок, которые теперь их держат; без единой части — простым текстом")
    void compositeColumnIsCarriedWithItsParts() {
        Column built = new Column(
                30,
                2,
                3,
                "TEST полное",
                ColType.COMPOSITE,
                null,
                null,
                List.of(),
                false,
                false,
                List.of("21", "code", "22", "29"));

        var carried = SbpRefMergeWriter.carried("TEST полное", built, Map.of("21", "71", "22", "72"));
        assertThat(carried.type()).isEqualTo(ColType.COMPOSITE);
        assertThat(carried.parts())
                .as("the parts by the keys of the kept book; a part that went nowhere is left out")
                .containsExactly("71", "code", "72");

        var bare = SbpRefMergeWriter.carried("TEST полное", withParts(built, List.of("29")), Map.of());
        assertThat(bare.type())
                .as("nothing to build of: the values come as a plain text")
                .isEqualTo(ColType.TEXT);
        assertThat(bare.parts()).isEmpty();

        var plain = SbpRefMergeWriter.carried("TEST вид", column(31, 2, "TEST вид", ColType.TEXT, null), Map.of());
        assertThat(plain.type()).isEqualTo(ColType.TEXT);
        assertThat(plain.textLen()).isEqualTo(50);
    }

    private static Column withParts(Column column, List<String> parts) {
        return new Column(
                column.id(),
                column.refId(),
                column.ordinal(),
                column.name(),
                column.type(),
                column.textLen(),
                column.targetRefId(),
                column.choices(),
                column.required(),
                column.hidden(),
                parts);
    }

    private static Ref ref(long id, String name, int codeLen, String mainRole) {
        return new Ref(id, name, "", codeLen, false, 100, 1, null, Instant.EPOCH, mainRole, false);
    }

    private static Column column(long id, long refId, String name, ColType type, @Nullable Long target) {
        return new Column(
                id,
                refId,
                (int) id,
                name,
                type,
                type == ColType.TEXT ? 50 : null,
                target,
                List.of(),
                false,
                false,
                List.of());
    }

    private static Row row(long id, long refId, String code, String name, Map<String, Object> vals) {
        return new Row(id, refId, code, name, vals, 0);
    }
}
