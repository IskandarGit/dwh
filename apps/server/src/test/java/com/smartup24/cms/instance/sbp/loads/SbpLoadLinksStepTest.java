package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A link column that leads into its own book is walked once in a way from a column of a file: the rule holds for
 * any book and wherever in the way the step comes again, not only right after itself.
 */
class SbpLoadLinksStepTest {

    private static final long UNITS = 1;
    private static final long TOWNS = 2;

    /** A unit names its parent unit and its deputy unit — two links to its own book — and its town. */
    private static final Book UNIT_BOOK = book(
            UNITS,
            "TEST units",
            new BookCol("parent", "Parent", Kind.REF, UNITS),
            new BookCol("deputy", "Deputy", Kind.REF, UNITS),
            new BookCol("town", "Town", Kind.REF, TOWNS),
            new BookCol("note", "Note", Kind.TEXT, null));

    /** A town names its main unit and the town it belongs to. */
    private static final Book TOWN_BOOK = book(
            TOWNS,
            "TEST towns",
            new BookCol("main", "Main unit", Kind.REF, UNITS),
            new BookCol("over", "Town over", Kind.REF, TOWNS));

    private static final SbpBooks BOOKS = new SbpBooks(List.of(UNIT_BOOK, TOWN_BOOK));

    private static Book book(long id, String name, BookCol... cols) {
        return new Book(id, name, 20, "", false, List.of(cols), List.of(), List.of());
    }

    private static boolean repeats(String... hops) {
        return SbpLinkSteps.repeatsOwnStep(UNIT_BOOK, List.of(hops), BOOKS);
    }

    @Test
    @DisplayName(
            "шаг в свой же справочник, сделанный один раз, — не повтор: и один, и со связями справочника после него")
    void aStepIntoTheOwnBookTakenOnceIsNoRepeat() {
        assertThat(repeats("parent")).isFalse();
        assertThat(repeats("parent", "town")).isFalse();
        assertThat(repeats("parent", "town", "over")).isFalse();
        assertThat(repeats("town")).isFalse();
    }

    @Test
    @DisplayName(
            "тот же шаг в свой же справочник второй раз — повтор: подряд, с шагом после него и через другой справочник")
    void theSameStepIntoTheOwnBookTakenAgainIsARepeat() {
        assertThat(repeats("parent", "parent")).isTrue();
        assertThat(repeats("parent", "parent", "town")).isTrue();
        assertThat(repeats("parent", "town", "main", "parent"))
                .as("not right after itself")
                .isTrue();
        assertThat(repeats("town", "over", "over"))
                .as("a book met later in the way has the same rule")
                .isTrue();
    }

    @Test
    @DisplayName(
            "две разные колонки-связи на свой же справочник в одном пути — не повтор; круг через другой справочник — тоже")
    void anotherLinkToTheOwnBookAndAWayThroughAnotherBookAreNoRepeat() {
        assertThat(repeats("parent", "deputy")).isFalse();
        assertThat(repeats("town", "main", "town", "main"))
                .as("no step here leads into its own book")
                .isFalse();
        assertThat(repeats("parent", "town", "over", "main", "deputy")).isFalse();
    }

    @Test
    @DisplayName("шаг, которого у справочника нет, или колонка без связи — не дело этого правила")
    void aStepThatIsNoLinkIsNotOfThisRule() {
        assertThat(repeats("parent", "none")).isFalse();
        assertThat(repeats("note", "note")).isFalse();
    }
}
