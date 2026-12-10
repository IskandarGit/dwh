package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The name of a row that has no name of its own: the loads and the reports read it from the composite column the
 * row keeps — they build nothing themselves. Only TEST data.
 */
class SbpBookCompositeNameTest {

    private static final long PLACE = 1;
    private static final long REGION = 2;

    private static final Book PLACES = book(
            PLACE,
            "TEST Топоним",
            List.of(),
            List.of(new BookRow("001", "TEST Андижон", Map.of()), new BookRow("002", "TEST Фарғона", Map.of())));

    /** A text column, a link and two composite columns: the second one is read only when the first holds nothing. */
    private static final Book REGIONS = book(
            REGION,
            "TEST Вилоят",
            List.of(
                    new BookCol("21", "Суффикс", Kind.TEXT, null),
                    new BookCol("22", "Топоним (код)", Kind.REF, PLACE),
                    new BookCol("23", "Полное название", Kind.COMPOSITE, null),
                    new BookCol("24", "Код и суффикс", Kind.COMPOSITE, null)),
            List.of(
                    new BookRow("1703", "", Map.of("21", "вилояти", "22", "001", "23", "TEST Андижон вилояти")),
                    new BookRow("1730", " ", Map.of("21", "вилояти", "22", "002", "23", " ", "24", "1730 вилояти")),
                    new BookRow("1726", "TEST Тошкент", Map.of("21", "шаҳри", "22", "002", "23", "TEST Фарғона шаҳри")),
                    new BookRow("1799", "", Map.of("21", "вилояти", "22", "001")),
                    new BookRow("1798", "", Map.of("22", "001"))));

    private static final SbpBooks BOOKS = new SbpBooks(List.of(PLACES, REGIONS));

    @Test
    @DisplayName("строка без своего названия: название — значение составной колонки, как оно лежит в строке")
    void rowWithoutANameGoesByItsCompositeColumn() {
        assertThat(name("1703"))
                .as("the stored text as it stands: the suffix is not added once more")
                .isEqualTo("TEST Андижон вилояти");
        assertThat(name("1730"))
                .as("a name of spaces is no name; the first composite column is empty, the next one names the row")
                .isEqualTo("1730 вилояти");
    }

    @Test
    @DisplayName(
            "строка со своим названием остаётся при нём; без названия и без значения составной колонки — как раньше")
    void ownNameStaysAndAnEmptyCompositeColumnNamesNothing() {
        assertThat(name("1726")).as("the own name with the suffix").isEqualTo("TEST Тошкент шаҳри");
        assertThat(name("1799")).as("the suffix alone").isEqualTo("Вилояти");
        assertThat(name("1798"))
                .as("a link alone names nothing: nobody builds a name on the way")
                .isEmpty();
    }

    @Test
    @DisplayName("поиск по названию: строка без своего названия находится по значению составной колонки")
    void rowWithoutANameIsFoundByItsCompositeColumn() {
        Hit exact = BOOKS.lookup(REGIONS, "TEST Андижон вилояти", By.NAME);
        assertThat(exact).isNotNull();
        assertThat(exact.code()).isEqualTo("1703");
        assertThat(exact.byName()).isTrue();

        Hit loose = BOOKS.lookup(REGIONS, "test  андижон ВИЛОЯТИ", By.ANY);
        assertThat(loose).isNotNull();
        assertThat(loose.code()).isEqualTo("1703");

        assertThat(BOOKS.lookup(REGIONS, "1703", By.CODE))
                .as("the search by code is as it was")
                .isEqualTo(new Hit("1703", false, false));
        assertThat(BOOKS.lookup(REGIONS, "TEST Андижон вилояти", By.CODE)).isNull();
    }

    @Test
    @DisplayName("составная колонка справочника читается загрузками как составная, остальные виды — как раньше")
    void compositeColumnOfABookIsReadAsOne() {
        assertThat(SbpColumnEdits.kind(ColType.COMPOSITE)).isEqualTo(Kind.COMPOSITE);
        assertThat(SbpColumnEdits.kind(ColType.TEXT)).isEqualTo(Kind.TEXT);
        assertThat(SbpColumnEdits.kind(ColType.CODE)).isEqualTo(Kind.CODE);
        assertThat(SbpColumnEdits.kind(ColType.REF)).isEqualTo(Kind.REF);
        assertThat(List.of(ColType.NUMBER, ColType.DATE, ColType.BOOL, ColType.CHOICE))
                .allSatisfy(type -> assertThat(SbpColumnEdits.kind(type)).isEqualTo(Kind.OTHER));
    }

    private static String name(String code) {
        BookRow row = BOOKS.row(REGIONS, code);
        assertThat(row).as(code).isNotNull();
        return SbpBookNames.fullName(REGIONS, row);
    }

    private static Book book(long id, String name, List<BookCol> cols, List<BookRow> rows) {
        return new Book(id, name, 10, "", false, cols, rows, List.of());
    }
}
