package com.smartup24.cms.instance.sbp.merge;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Link;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The links of a file to the reference books after two books became one: a link through a column of the book taken
 * away goes through its column in the book that stays, so the field a person tied is not lost.
 */
class SbpRefMergeLinksTest {

    private static final long KEEP = 7;
    private static final long ABSORB = 8;
    private static final long DISTRICT = 5;
    private static final long OFFICE = 3;

    private static Column link(String letters, long bookId, Link... links) {
        Column column = new Column(
                0,
                letters,
                "TEST",
                "TEST",
                List.of(),
                SbpColumns.ROLE_REF + bookId,
                false,
                null,
                null,
                List.of(),
                SbpColumns.BY_CODE,
                true,
                false,
                1,
                "",
                false,
                false,
                null,
                null,
                null);
        return links.length == 0 ? column : column.linked(column.role(), List.of(links));
    }

    @Test
    @DisplayName(
            "объединение справочников: связь файла через колонку поглощённого справочника идёт через его колонку в оставшемся; шаг между двумя справочниками исчезает; связь «один в другой» пропадает")
    void linksGoThroughTheColumnsOfTheKeptBook() {
        // Column 81 of the absorbed book (its district) became column 71 of the kept one; 79 tied the kept book to
        // the absorbed one.
        Map<String, String> columnKeys = Map.of("81", "71");
        Set<String> goneHops = Set.of("79");
        List<Column> columns = List.of(
                link("A", ABSORB, new Link(List.of("81"), DISTRICT, 15)),
                link(
                        "B",
                        OFFICE,
                        new Link(List.of("31", "79", "81"), DISTRICT, 0),
                        new Link(List.of("32"), ABSORB, 16)),
                link("C", KEEP, new Link(List.of("79"), ABSORB, 17), new Link(List.of("72"), DISTRICT, 0)),
                link("D", OFFICE, new Link(List.of("33"), DISTRICT, 0)));

        List<Column> turned =
                SbpRefMergeService.turned(columns, KEEP, ABSORB, "90", Map.of(16L, 26L), columnKeys, goneHops);

        assertThat(turned).isNotNull();
        assertThat(turned.get(0).role()).isEqualTo("ref:" + KEEP);
        assertThat(turned.get(0).links())
                .as("the step through the absorbed book goes through the column of the kept one")
                .containsExactly(new Link(List.of("71"), DISTRICT, 15));
        assertThat(turned.get(1).links())
                .as("the step from one of the two books to the other is no step; a name that moved is told anew")
                .containsExactly(new Link(List.of("31", "71"), DISTRICT, 0), new Link(List.of("32"), KEEP, 26));
        assertThat(turned.get(2).links())
                .as("a link that only led from the kept book to the absorbed one is gone")
                .containsExactly(new Link(List.of("72"), DISTRICT, 0));
        assertThat(turned.get(3))
                .as("a column the merge does not touch stays the very same")
                .isSameAs(columns.get(3));
        assertThat(SbpRefMergeService.turned(
                        List.of(columns.get(3)), KEEP, ABSORB, "90", Map.of(), columnKeys, goneHops))
                .as("nothing names the two books: nothing to write")
                .isNull();
    }
}
