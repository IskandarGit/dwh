package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The ends of a cell are cut as a browser cuts them; the file name loses the folders before it. */
class SbpTextTrimTest {

    private static final String ALL =
            " \t\n\u000b\f\r\u00a0\u1680\u2000\u2005\u200a\u2028\u2029\u202f\u205f\u3000\ufeff";

    @Test
    @DisplayName("обрезка краёв: все виды пробелов браузера, середина не тронута")
    void trim() {
        assertThat(SbpText.trim(ALL + "TEST  \u00a0 значение" + ALL)).isEqualTo("TEST  \u00a0 значение");
        assertThat(SbpText.trim(ALL)).isEmpty();
        assertThat(SbpText.trim("")).isEmpty();
        assertThat(SbpText.trim("без краёв")).isEqualTo("без краёв");
        assertThat(SbpText.trim("\u200bне пробел\u200b"))
                .as("a zero-width space is not white space")
                .hasSize(11);
        assertThat(SbpText.blank(ALL)).isTrue();
    }

    @Test
    @DisplayName("имя файла: папки отправителя перед именем отбрасываются")
    void baseName() {
        assertThat(SbpLoadService.baseName("..\\..\\Windows\\TEST.xlsx")).isEqualTo("TEST.xlsx");
        assertThat(SbpLoadService.baseName("/tmp/папка/TEST файл.xlsx ")).isEqualTo("TEST файл.xlsx");
        assertThat(SbpLoadService.baseName("TEST.xlsx")).isEqualTo("TEST.xlsx");
        assertThat(SbpLoadService.baseName("папка/")).isEmpty();
        assertThat(SbpLoadService.baseName(null)).isEmpty();
    }
}
