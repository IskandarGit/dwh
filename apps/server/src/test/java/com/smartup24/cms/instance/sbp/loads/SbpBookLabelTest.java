package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The name of a row that has no name of its own: it goes by the row its link points at. Only TEST data. */
class SbpBookLabelTest {

    private static final long PLACE = 1;
    private static final long REGION = 2;
    private static final long DISTRICT = 3;
    private static final long FIRM = 4;
    private static final long MAN = 5;
    private static final long PERSON = 6;
    private static final long IMPORTER = 7;
    private static final long RING = 8;

    private static final Book PLACES = book(
            PLACE,
            "TEST Топоним",
            List.of(),
            List.of(
                    new BookRow("001", "TEST Андижон", Map.of()),
                    new BookRow("002", "TEST Асака", Map.of()),
                    new BookRow("003", "TEST Фарғона", Map.of())));

    private static final Book REGIONS = book(
            REGION,
            "TEST Вилоят",
            List.of(new BookCol("21", "Суффикс", Kind.TEXT, null), new BookCol("22", "Топоним (код)", Kind.REF, PLACE)),
            List.of(
                    new BookRow("1703", "", Map.of("21", "вилояти", "22", "001")),
                    new BookRow("1730", " ", Map.of("21", "вилояти", "22", "003")),
                    new BookRow("1726", "TEST Тошкент", Map.of("21", "шаҳри", "22", "003")),
                    new BookRow("1799", "", Map.of("21", "вилояти")),
                    new BookRow("1798", "", Map.of("22", "999"))));

    private static final Book DISTRICTS = book(
            DISTRICT,
            "TEST Туман",
            List.of(
                    new BookCol("31", "Суффикс", Kind.TEXT, null),
                    new BookCol("32", "Топоним (код)", Kind.REF, PLACE),
                    new BookCol("33", "Вилоят (код)", Kind.REF, REGION)),
            List.of(
                    new BookRow("1703202", "", Map.of("31", "тумани", "32", "002", "33", "1703")),
                    new BookRow("1703203", "", Map.of("31", "тумани", "33", "1703"))));

    private static final Book FIRMS =
            book(FIRM, "TEST Корхона", List.of(), List.of(new BookRow("F1", "TEST Альфа МЧЖ", Map.of())));

    private static final Book MEN =
            book(MAN, "TEST Фуқаро", List.of(), List.of(new BookRow("M1", "TEST Фуқаро Бир", Map.of())));

    private static final Book PERSONS = book(
            PERSON,
            "TEST Шахс",
            List.of(
                    new BookCol("61", "Корхона (код)", Kind.REF, FIRM),
                    new BookCol("62", "Фуқаро (код)", Kind.REF, MAN)),
            List.of(new BookRow("P1", "", Map.of("61", "F1")), new BookRow("P2", "", Map.of("61", " ", "62", "M1"))));

    private static final Book IMPORTERS = book(
            IMPORTER,
            "TEST Импортчи",
            List.of(new BookCol("71", "Шахс (код)", Kind.REF, PERSON)),
            List.of(new BookRow("I1", "", Map.of("71", "P1")), new BookRow("I2", "", Map.of("71", "P2"))));

    private static final Book RINGS = book(
            RING,
            "TEST Ҳалқа",
            List.of(new BookCol("81", "Суффикс", Kind.TEXT, null), new BookCol("82", "Юқори (код)", Kind.REF, RING)),
            List.of(
                    new BookRow("A", "", Map.of("81", "биринчи", "82", "B")),
                    new BookRow("B", "", Map.of("82", "A")),
                    new BookRow("C", "", Map.of("81", "ўзи", "82", "C"))));

    private static final SbpBooks BOOKS =
            new SbpBooks(List.of(PLACES, REGIONS, DISTRICTS, FIRMS, MEN, PERSONS, IMPORTERS, RINGS));

    @Test
    @DisplayName("строка без своего названия: подпись — название строки по первой заполненной ссылке плюс свой суффикс")
    void rowWithoutANameGoesByItsLinkAndItsSuffix() {
        assertThat(BOOKS.label(REGIONS, "1703")).isEqualTo("TEST Андижон вилояти");
        assertThat(BOOKS.label(REGIONS, "1730"))
                .as("a name of spaces alone is no name")
                .isEqualTo("TEST Фарғона вилояти");
        assertThat(BOOKS.label(DISTRICTS, "1703202"))
                .as("the first filled link names the row, not the second one")
                .isEqualTo("TEST Асака тумани");
        assertThat(BOOKS.label(DISTRICTS, "1703203"))
                .as("the first link is empty: the next filled one names the row, by the name its own link gives it")
                .isEqualTo("TEST Андижон вилояти тумани");
    }

    @Test
    @DisplayName(
            "строка со своим названием остаётся при нём; без ссылки и названия — один суффикс; ссылка в никуда — пусто")
    void ownNameStaysAndAnEmptyLinkGivesNothing() {
        assertThat(BOOKS.label(REGIONS, "1726")).isEqualTo("TEST Тошкент шаҳри");
        assertThat(BOOKS.label(REGIONS, "1799")).isEqualTo("Вилояти");
        assertThat(BOOKS.label(REGIONS, "1798")).isEmpty();
        assertThat(BOOKS.label(REGIONS, "0000")).as("no such row").isEmpty();
    }

    @Test
    @DisplayName("цепочка ссылок: импортёр → лицо → юрлицо или физлицо — подпись названием лица")
    void chainOfLinksEndsAtTheFirstName() {
        assertThat(BOOKS.label(IMPORTERS, "I1")).isEqualTo("TEST Альфа МЧЖ");
        assertThat(BOOKS.label(IMPORTERS, "I2"))
                .as("the first link of the person is empty, the second one is filled")
                .isEqualTo("TEST Фуқаро Бир");
    }

    @Test
    @DisplayName("ссылки по кругу: подпись находится и счёт не зацикливается")
    void linksInACircleEnd() {
        assertThat(BOOKS.label(RINGS, "A")).isEqualTo("Биринчи");
        assertThat(BOOKS.label(RINGS, "B")).isEqualTo("Биринчи");
        assertThat(BOOKS.label(RINGS, "C")).as("a row that points at itself").isEqualTo("Ўзи");
    }

    @Test
    @DisplayName("поиск по названию: строка без своего названия находится по подписи")
    void rowWithoutANameIsFoundByItsLabel() {
        Hit exact = BOOKS.lookup(REGIONS, "TEST Андижон вилояти", By.NAME);
        assertThat(exact).isNotNull();
        assertThat(exact.code()).isEqualTo("1703");
        assertThat(exact.byName()).isTrue();

        Hit loose = BOOKS.lookup(REGIONS, "test  андижон ВИЛОЯТИ", By.ANY);
        assertThat(loose).isNotNull();
        assertThat(loose.code()).isEqualTo("1703");

        Hit importer = BOOKS.lookup(IMPORTERS, "TEST Альфа МЧЖ", By.NAME);
        assertThat(importer).isNotNull();
        assertThat(importer.code()).isEqualTo("I1");

        assertThat(BOOKS.lookup(REGIONS, "1703", By.CODE))
                .as("the search by code is as it was")
                .isEqualTo(new Hit("1703", false, false));
        assertThat(BOOKS.lookup(REGIONS, "TEST Андижон вилояти", By.CODE)).isNull();
    }

    private static Book book(long id, String name, List<BookCol> cols, List<BookRow> rows) {
        return new Book(id, name, 10, "", false, cols, rows, List.of());
    }
}
