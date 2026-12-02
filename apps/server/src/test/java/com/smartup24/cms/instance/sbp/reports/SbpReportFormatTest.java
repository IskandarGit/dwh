package com.smartup24.cms.instance.sbp.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Format;
import com.smartup24.cms.instance.sbp.reports.SbpFormatParts.Paint;
import com.smartup24.cms.instance.sbp.reports.SbpReportFormats.Preset;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadCell;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.HeadType;
import com.smartup24.cms.instance.sbp.reports.SbpReportLook.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportLookTest.Form;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Col;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpXlsxSheet.Cell;
import com.smartup24.cms.instance.sbp.reports.SbpXlsxSheet.Edge;
import com.smartup24.cms.instance.sbp.reports.SbpXlsxSheet.Style;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * The format of reports on every shape the generator can give: the thirteen forms of the prototype in each of the
 * three formats of the program, in a format with every kind of change in it, and in a format of the organization
 * with what one report changes laid over it. Every cell of the Excel sheet — its fill, the colour of its text,
 * bold and italic, the font and its size, the format of its number, where its text stands, its lines — is checked
 * against what the test counts itself from the format, by the order of the rules written in words.
 */
class SbpReportFormatTest {

    private static final String SEP = "\u0001";
    private static final String TOTAL = "__total";
    private static final String STD = "std";
    private static final String SB = "sb";
    private static final String BW = "bw";
    private static final double PT = 0.75;
    private static final double CLOSE = 1e-6;

    @TempDir
    static Path folder;

    @BeforeAll
    static void files() throws Exception {
        SbpReportLookTest.prepare(folder);
    }

    // ---- the formats of the program are data

    @Test
    @DisplayName("готовые виды — данные: три вида из файла программы, значения как в PRESETS прототипа, каждый целый")
    void presetsAreDataOfTheProgram() {
        List<Preset> presets = SbpReportFormats.presets();
        assertThat(presets).extracting(Preset::id).containsExactly(STD, SB, BW);
        assertThat(SbpReportFormats.standardId()).isEqualTo(STD);

        Format std = SbpReportFormats.standard();
        assertThat(std.font()).isEqualTo("std");
        assertThat(List.of(std.size(), std.titleSize(), std.rowH())).containsExactly(13, 19, 30);
        assertThat(List.of(std.grid(), std.gridColor(), std.sepColor())).containsExactly("rows", "#E3E7ED", "#C5CCD6");
        assertThat(List.of(std.align(), std.headAlign(), std.dec())).containsExactly("right", "center", "auto");
        assertThat(List.of(std.upper(), std.wrap(), std.showSub(), std.stickyTotal(), std.repeat(), std.wrapLabels()))
                .containsExactly(false, true, true, true, false, false);
        assertThat(std.part("grand")).isEqualTo(new Paint("#DCE6F5", null, true, null, null, null));
        assertThat(std.part("miss")).isEqualTo(new Paint(null, "#8A5A00", null, true, null, null));
        assertThat(std.part("head")).isEqualTo(new Paint("#EEF2F7", "#1F2A37", true, null, null, null));

        Format sb = preset(SB);
        assertThat(List.of(sb.font(), sb.grid(), sb.align(), sb.dec()))
                .containsExactly("calibri", "full", "center", "0");
        assertThat(List.of(sb.size(), sb.titleSize(), sb.rowH())).containsExactly(15, 22, 32);
        assertThat(List.of(sb.zeroColor(), sb.negColor(), sb.gridColor()))
                .containsExactly("#1F2A37", "#FF0000", "#8C96A3");
        assertThat(sb.repeat()).isTrue();
        assertThat(sb.part("head")).isEqualTo(new Paint(null, "#C00000", true, true, null, null));
        assertThat(sb.part("group")).isEqualTo(new Paint("#DAE3F3", null, true, null, null, null));
        assertThat(sb.kind("pct").dec()).isZero();

        Format bw = preset(BW);
        assertThat(List.of(bw.font(), bw.grid(), bw.gridColor(), bw.negColor()))
                .containsExactly("arial", "full", "#000000", "#000000");
        assertThat(List.of(bw.size(), bw.titleSize(), bw.rowH())).containsExactly(12, 17, 26);
        assertThat(bw.part("grand")).isEqualTo(new Paint("#E7E6E6", null, true, null, null, null));
        assertThat(bw.part("group").fill()).isNull();

        // Every format of the program says everything: nothing is taken from the standard one.
        for (Preset preset : presets) {
            assertThat(SbpReportFormats.whole(preset.format())).as(preset.id()).isEqualTo(preset.format());
            assertThat(preset.format().parts()).as(preset.id()).hasSize(12);
        }
    }

    @Test
    @DisplayName("вид чистится: шрифт не из списка, размер вне пределов, не цвет, чужая часть — отбрасываются")
    void aFormatIsCleaned() {
        Map<String, Paint> parts = new LinkedHashMap<>();
        parts.put("grand", new Paint("#dce6f5", "red", true, null, 2, 300));
        parts.put("nowhere", new Paint("#FFFFFF", null, null, null, null, null));
        parts.put("group", new Paint("", null, null, null, null, null));
        Map<String, Paint> measures = new LinkedHashMap<>();
        measures.put("m:TEST|sum|1", new Paint(null, null, null, null, 7, 9000));
        measures.put("m:empty|sum|1", new Paint(null, null, null, null, null, null));
        Map<String, Paint> labels = new LinkedHashMap<>();
        labels.put("0", new Paint("#FFFFFF", null, true, null, null, 10));
        labels.put("x", new Paint(null, null, null, null, null, 100));
        labels.put("1", new Paint(null, null, null, null, null, null));
        Format dirty = new Format(
                "comic",
                99,
                5,
                30,
                "dots",
                "#12345",
                "#abcdef",
                "left",
                "left",
                "many",
                true,
                null,
                null,
                null,
                "blue",
                "#FF0000",
                null,
                null,
                parts,
                Map.of("num", new Paint(null, null, null, null, 1, 500)),
                measures,
                null,
                null,
                labels);

        Format clean = SbpReportFormat.clean(dirty);

        assertThat(clean.font()).isNull();
        assertThat(List.of(clean.size(), clean.titleSize(), clean.rowH())).containsExactly(20, 12, 30);
        assertThat(clean.grid()).isNull();
        assertThat(clean.gridColor()).isNull();
        assertThat(clean.sepColor()).isEqualTo("#ABCDEF");
        assertThat(clean.align()).isNull();
        assertThat(clean.headAlign()).isEqualTo("left");
        assertThat(clean.dec()).isNull();
        assertThat(clean.zeroColor()).isNull();
        assertThat(clean.negColor()).isEqualTo("#FF0000");
        // A part has its colours alone; an empty fill says "no fill" and is kept.
        assertThat(clean.parts()).containsOnlyKeys("grand", "group");
        assertThat(clean.part("grand")).isEqualTo(new Paint("#DCE6F5", null, true, null, null, null));
        assertThat(clean.part("group").fill()).isEmpty();
        assertThat(clean.kind("num")).isEqualTo(new Paint(null, null, null, null, 1, null));
        assertThat(clean.measures()).containsOnlyKeys("m:TEST|sum|1");
        assertThat(clean.measure("m:TEST|sum|1")).isEqualTo(new Paint(null, null, null, null, 2, 600));
        assertThat(clean.labelW()).containsOnlyKeys("0");
        assertThat(clean.labelColumn(0)).isEqualTo(new Paint(null, null, null, null, null, 40));
        assertThat(SbpReportFormat.clean(null)).isEqualTo(Format.EMPTY);
        assertThat(SbpReportFormat.clean(null).empty()).isTrue();
    }

    @Test
    @DisplayName("правка одного отчёта ложится поверх вида организации: настройка за настройкой, цвет за цветом")
    void aReportIsLaidOverTheOrganization() {
        Format own = new Format(
                null,
                16,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "2",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Map.of(
                        "grand",
                        new Paint("#FFF2CC", null, null, true, null, null),
                        "group",
                        new Paint("", null, false, null, null, null)),
                null,
                Map.of("m:TEST|sum|1", new Paint(null, null, null, null, 1, 150)),
                null,
                null,
                null);

        Format laid = SbpReportFormat.over(SbpReportFormats.standard(), own);

        assertThat(List.of(laid.size(), laid.rowH())).containsExactly(16, 30);
        assertThat(laid.dec()).isEqualTo("2");
        assertThat(laid.part("grand")).isEqualTo(new Paint("#FFF2CC", null, true, true, null, null));
        assertThat(laid.part("group")).isEqualTo(new Paint("", null, false, null, null, null));
        assertThat(laid.part("head")).isEqualTo(SbpReportFormats.standard().part("head"));
        assertThat(laid.measure("m:TEST|sum|1")).isEqualTo(new Paint(null, null, null, null, 1, 150));
        // Nothing changed — the format of the organization as it is.
        assertThat(SbpReportFormat.over(SbpReportFormats.standard(), Format.EMPTY))
                .isEqualTo(SbpReportFormats.standard());
        // A format made whole takes the settings it lacks and the parts it does not name, and nothing inside a part.
        Format whole = SbpReportFormats.whole(own);
        assertThat(whole.font()).isEqualTo("std");
        assertThat(whole.part("grand")).isEqualTo(new Paint("#FFF2CC", null, null, true, null, null));
        assertThat(whole.part("head")).isEqualTo(SbpReportFormats.standard().part("head"));
        assertThat(whole.kind("pct")).isEqualTo(Paint.NONE);
    }

    @Test
    @DisplayName("показатель в виде назван тем, что он есть, без языка: мера, счёт по разрезу, отношение двух")
    void aValueIsNamedByWhatItIs() {
        List<Value> values = List.of(
                new Value("measure", "TEST plan", null, null, null, null, null, null),
                new Value("measure", "TEST fact", "avg", 1000, null, null, null, null),
                new Value("level", null, "count", null, "2", null, null, null),
                new Value("level", null, null, null, "2:7", null, null, null),
                new Value("ratio", null, null, null, null, 1, 0, true),
                new Value("ratio", null, null, null, null, 0, 9, false),
                new Value("ratio", null, null, null, null, 4, 0, null));

        assertThat(SbpReportFormat.valueKeys(values))
                .containsExactly(
                        "m:TEST plan|sum|1",
                        "m:TEST fact|avg|1000",
                        "l:2|count",
                        "l:2:7|uniq",
                        "r:m:TEST fact|avg|1000/m:TEST plan|sum|1|%",
                        "r:m:TEST plan|sum|1/?",
                        "r:?/m:TEST plan|sum|1");
        assertThat(SbpReportFormat.valueKeys(null)).isEmpty();
    }

    // ---- the order of the rules

    @Test
    @DisplayName(
            "порядок правил общий: вид строки → вид показателя → показатель → группа колонок → колонка-итог → строка-подытог → «не из справочника» → отдельная строка")
    void theRulesGoInOneOrder() {
        Form form = form("twocols");
        Result result = SbpReportLookTest.build(form);
        List<String> keys = SbpReportFormat.valueKeys(form.spec().values());
        String firstCut = part(result.cols().getFirst(), 0);
        Map<String, Paint> parts =
                new LinkedHashMap<>(SbpReportFormats.standard().parts());
        parts.put("row", fill("#111111"));
        parts.put("subcol", fill("#555555"));
        parts.put("totalcol", fill("#666666"));
        Format format = with(
                parts,
                Map.of("num", new Paint("#222222", "#222222", null, null, null, null)),
                Map.of(keys.getFirst(), fill("#333333")),
                Map.of(firstCut, fill("#444444")),
                Map.of());
        SbpReportLook look = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS, format);
        Row grand = look.rows().getFirst();
        Row plain = look.rows().get(1);
        int sub = firstWhere(look.cols(), Col::sub);
        int total = look.cols().size() - 1;

        // An ordinary row: its kind, over it the kind of the value, the value, the group of the column.
        assertThat(look.cellPaint(plain, 0, 0).fill()).isEqualTo("#444444");
        assertThat(look.cellPaint(plain, 0, 0).color()).isEqualTo("#222222");
        // The second value is not the painted one: the kind of the value stands, the group over it.
        assertThat(look.cellPaint(plain, 0, 1).fill()).isEqualTo("#444444");
        assertThat(look.cellPaint(plain, sub, 0).fill()).isEqualTo("#555555");
        assertThat(look.cellPaint(plain, total, 0).fill()).isEqualTo("#666666");
        assertThat(look.cellPaint(plain, total, 2).fill()).isEqualTo("#666666");
        // The row of the total stands over the columns.
        assertThat(look.cellPaint(grand, sub, 0).fill()).isEqualTo("#DCE6F5");
        assertThat(look.cellPaint(grand, total, 0).bold()).isTrue();
        // The row itself stands over everything; a fill that says "none" takes the fill away.
        Format own = with(parts, format.kinds(), format.measures(), format.groups(), Map.of(plain.key(), fill("")));
        SbpReportLook owned = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS, own);
        assertThat(owned.cellPaint(owned.rows().get(1), sub, 0).fillHex()).isNull();
        assertThat(owned.cellPaint(owned.rows().get(2), sub, 0).fill()).isEqualTo("#555555");
        assertThat(owned.labelPaint(owned.rows().get(1)).fillHex()).isNull();
        assertThat(owned.labelPaint(owned.rows().get(2)).fill()).isEqualTo("#111111");
    }

    @Test
    @DisplayName(
            "строки «не указано / пусто / нет в справочнике» красятся поверх подытога, отдельная строка — поверх них")
    void theRowsOfWhatIsNotInABookStandOverSubtotals() {
        Form form = form("miss");
        Result result = SbpReportLookTest.build(form);
        SbpReportLook std = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS);
        Row missGroup = std.rows().stream()
                .filter(row -> row.miss() && row.kind().equals(SbpReportLook.ROW_GROUP))
                .findFirst()
                .orElseThrow();
        Row missNested = std.rows().stream()
                .filter(row -> row.miss() && row.kind().equals(SbpReportLook.ROW_NESTED))
                .findFirst()
                .orElseThrow();

        assertThat(std.cellPaint(missGroup, 0, 0)).isEqualTo(new Paint("#F3F6FA", "#8A5A00", true, true, null, null));
        assertThat(std.labelPaint(missNested)).isEqualTo(new Paint(null, "#8A5A00", null, true, null, null));

        Format own = with(
                SbpReportFormats.standard().parts(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(missGroup.key(), new Paint("#FFF2CC", "#1F4E79", false, false, null, null)));
        SbpReportLook owned = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS, own);
        Row same = owned.rows().get(std.rows().indexOf(missGroup));
        assertThat(owned.cellPaint(same, 0, 0)).isEqualTo(new Paint("#FFF2CC", "#1F4E79", false, false, null, null));
        assertThat(owned.labelPaint(same)).isEqualTo(new Paint("#FFF2CC", "#1F4E79", false, false, null, null));
    }

    @Test
    @DisplayName("число знаков: у показателя, иначе у его вида, иначе у числа — общее; «как есть» — до двух знаков")
    void theDecimalsComeFromTheFormat() {
        Form form = form("aggs");
        Result result = SbpReportLookTest.build(form);
        List<String> keys = SbpReportFormat.valueKeys(form.spec().values());
        SbpReportLook std = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS);
        int number = firstKind(std, "num");
        int count = firstKind(std, "cnt");
        int percent = firstKind(std, "pct");
        int ratio = firstKind(std, "ratio");
        assertThat(List.of(std.decimals(count), std.decimals(percent), std.decimals(ratio)))
                .containsExactly(0, 1, 2);

        Format format = scalar(
                with(
                        SbpReportFormats.standard().parts(),
                        Map.of("cnt", dec(1), "pct", dec(0)),
                        Map.of(keys.get(number), dec(2), keys.get(percent), dec(2)),
                        Map.of(),
                        Map.of()),
                "1");
        SbpReportLook look = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS, format);
        assertThat(look.decimals(number)).as("the value itself").isEqualTo(2);
        assertThat(look.decimals(percent)).as("the value over its kind").isEqualTo(2);
        assertThat(look.decimals(count)).as("the kind").isEqualTo(1);
        assertThat(look.decimals(ratio))
                .as("a ratio is not a number: the setting of the report is not its")
                .isEqualTo(2);
        int other = number + 1;
        assertThat(std.kind(other)).isEqualTo("num");
        assertThat(look.decimals(other))
                .as("a number: the setting of the whole report")
                .isEqualTo(1);

        SbpReportLook asIs = SbpSavedReportViews.look(
                result, form.spec(), SbpReportLookTest.TEXTS, scalar(SbpReportFormats.standard(), "asis"));
        assertThat(asIs.decimals(number)).isEqualTo(SbpReportLook.AS_IS);
        assertThat(asIs.decimals(count)).isZero();
        assertThat(SbpReportSizes.numberText(12.5, "num", SbpReportLook.AS_IS)).isEqualTo("12.5");
        assertThat(SbpReportSizes.numberText(1234.0, "num", SbpReportLook.AS_IS))
                .isEqualTo("1 234");
        assertThat(SbpReportSizes.numberText(7.129, "pct", SbpReportLook.AS_IS)).isEqualTo("7.13 %");
        assertThat(SbpReportExcel.numberFormat(false, SbpReportLook.AS_IS, true))
                .isEqualTo("#,##0.##;[Red]-#,##0.##");
        assertThat(SbpReportExcel.numberFormat(true, SbpReportLook.AS_IS, true)).isEqualTo("0.##%");
        assertThat(SbpReportExcel.numberFormat(false, 1, false)).isEqualTo("#,##0.0");
    }

    // ---- Excel in every format

    @Test
    @DisplayName(
            "Excel: каждый из трёх готовых видов на 13 формах — стиль каждой ячейки равен своему счёту теста; числа от вида не зависят")
    void excelOfEveryPresetOnEveryForm() throws Exception {
        int checked = 0;
        for (Form form : SbpReportLookTest.forms()) {
            Map<String, Double> standard = null;
            for (Preset preset : SbpReportFormats.presets()) {
                Sheet sheet = write(form, preset.id(), preset.format());
                checked += sheet.check();
                Map<String, Double> numbers = sheet.numbers();
                if (standard == null) {
                    standard = numbers;
                }
                assertThat(numbers)
                        .as(form.id() + " in " + preset.id() + ": the numbers")
                        .isEqualTo(standard);
            }
        }
        assertThat(checked).isGreaterThan(5000);
    }

    @Test
    @DisplayName(
            "Excel: вид с правкой каждого рода — общие настройки, части, вид показателя, показатель, группа колонок, строка, ширины")
    void excelOfAChangedFormatOnEveryForm() throws Exception {
        int checked = 0;
        for (Form form : SbpReportLookTest.forms()) {
            Sheet standard = write(form, STD, SbpReportFormats.standard());
            Sheet changed = write(form, "changed", changed(form));
            checked += changed.check();
            assertThat(changed.numbers()).as(form.id() + ": the numbers").isEqualTo(standard.numbers());
            // The widths a format sets are written as they are: the first column of labels and the first value.
            assertThat(changed.xlsx.widths().getFirst()).as(form.id()).isCloseTo((222 - 5) / 7d, within(CLOSE));
            assertThat(changed.xlsx.widths().get(changed.look.labelCols()))
                    .as(form.id())
                    .isCloseTo((150 - 5) / 7d, within(CLOSE));
        }
        assertThat(checked).isGreaterThan(2000);
    }

    @Test
    @DisplayName("Excel: правка одного отчёта поверх вида организации — остальное как в виде организации")
    void excelOfAReportOverTheOrganization() throws Exception {
        for (Form form : SbpReportLookTest.forms()) {
            String key = SbpReportFormat.valueKeys(form.spec().values()).getFirst();
            Format own = new Format(
                    null,
                    12,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    Map.of("grand", fill("#FFF2CC")),
                    null,
                    Map.of(key, new Paint(null, "#1F4E79", null, true, 2, null)),
                    null,
                    null,
                    null);
            Format inForce = SbpReportFormat.over(preset(SB), SbpReportFormat.clean(own));

            Sheet sheet = write(form, "sb-own", inForce);
            sheet.check();

            int body = sheet.bodyTop();
            Style total = sheet.xlsx.cell("A" + (body + 1)).style();
            assertThat(total.fill()).as(form.id() + ": the fill of this report").isEqualTo("FFF2CC");
            assertThat(total.bold())
                    .as(form.id() + ": the bold of the organization")
                    .isTrue();
            assertThat(total.font()).as(form.id()).isEqualTo("Calibri");
            assertThat(total.size()).as(form.id() + ": the size of this report").isEqualTo(9);
            Style value = sheet.xlsx
                    .cell(SbpReportLookTest.letters(sheet.look.labelCols()) + (body + 2))
                    .style();
            assertThat(value.italic()).as(form.id()).isTrue();
            assertThat(value.format()).as(form.id()).startsWith("#,##0.00").doesNotContain("0.0%");
            assertThat(value.align())
                    .as(form.id() + ": the place of the organization")
                    .isEqualTo("center");
            assertThat(value.top().style())
                    .as(form.id() + ": the lines of the organization")
                    .isEqualTo("thin");
        }
    }

    @Test
    @DisplayName("Excel: вид «Стандартный», отданный с экрана целиком, даёт тот же лист, что и без вида")
    void theStandardFormatHandedOverWritesTheSameSheet() throws Exception {
        Format handed = SbpReportFormats.whole(SbpReportFormat.clean(JsonMapper.shared()
                .readValue(JsonMapper.shared().writeValueAsString(SbpReportFormats.standard()), Format.class)));
        assertThat(handed).isEqualTo(SbpReportFormats.standard());
        for (Form form : SbpReportLookTest.forms()) {
            Result result = SbpReportLookTest.build(form);
            byte[] plain = SbpReportExcel.write(
                    result, SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS), "TEST", "TEST");
            byte[] same = SbpReportExcel.write(
                    result,
                    SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS, handed),
                    "TEST",
                    "TEST");
            Path one = folder.resolve("plain-" + form.id() + ".xlsx");
            Path other = folder.resolve("handed-" + form.id() + ".xlsx");
            Files.write(one, plain);
            Files.write(other, same);
            SbpXlsxSheet first = SbpXlsxSheet.read(one);
            SbpXlsxSheet second = SbpXlsxSheet.read(other);
            assertThat(second.cells()).as(form.id()).isEqualTo(first.cells());
            assertThat(second.widths()).as(form.id()).isEqualTo(first.widths());
            assertThat(second.merges()).as(form.id()).containsExactlyInAnyOrderElementsOf(first.merges());
        }
    }

    // ---- a sheet against the count of the test

    /** A form written to Excel in a format, with what the test needs to count it over. */
    private record Sheet(Form form, String name, Format format, Result result, SbpReportLook look, SbpXlsxSheet xlsx) {

        int headTop() {
            return 1 + (subLine() ? 1 : 0);
        }

        int bodyTop() {
            return headTop() + look.headRows();
        }

        boolean subLine() {
            return !Boolean.FALSE.equals(format.showSub())
                    && !result.periodLine().isEmpty();
        }

        /** The numbers of the sheet by their places in the table: the row from the total, the column. */
        Map<String, Double> numbers() {
            Map<String, Double> numbers = new LinkedHashMap<>();
            for (int at = 0; at < look.rows().size(); at++) {
                for (int column = look.labelCols(); column < look.width(); column++) {
                    Double number = xlsx.cell(SbpReportLookTest.letters(column) + (bodyTop() + at + 1))
                            .number();
                    if (number != null) {
                        numbers.put(at + ":" + column, number);
                    }
                }
            }
            return numbers;
        }

        /** Checks every cell of the sheet; answers how many cells it checked. */
        int check() {
            String what = form.id() + " in " + name + ": ";
            List<String> keys = SbpReportFormat.valueKeys(form.spec().values());
            double size = points(format.size());
            String font = Map.of("std", "Calibri", "calibri", "Calibri", "arial", "Arial", "times", "Times New Roman")
                    .get(format.font());
            int checked = 0;

            // The title and the line of the periods under it.
            Cell title = xlsx.cell("A1");
            assertThat(title.text()).as(what + "title").isEqualTo("TEST " + form.id());
            expect(
                    what + "title",
                    title.style(),
                    fold(format.part("title")),
                    font,
                    points(format.titleSize()),
                    "General",
                    "left");
            assertThat(xlsx.height(1)).as(what + "title").isCloseTo(points(format.titleSize()) * 1.7, within(CLOSE));
            if (subLine()) {
                Cell sub = xlsx.cell("A2");
                assertThat(sub.text()).as(what + "sub").isEqualTo(result.periodLine());
                expect(what + "sub", sub.style(), fold(format.part("sub")), font, size, "General", "left");
                assertThat(xlsx.height(2)).as(what + "sub").isCloseTo(size * 1.8, within(CLOSE));
            } else {
                assertThat(xlsx.cell("A2").text())
                        .as(what + "no line of periods")
                        .isNotEqualTo(result.periodLine());
            }
            checked += 2;

            // The head.
            int labels = look.labelCols();
            boolean full = "full".equals(format.grid());
            String grid = hex(format.gridColor());
            String separator = hex(format.sepColor());
            for (HeadCell cell : look.head()) {
                boolean label = cell.type() == HeadType.LABEL;
                boolean first = !label && cell.at() > 0 && (cell.type() == HeadType.GROUP || cell.value() == 0);
                boolean last = label && cell.at() == labels - 1;
                String align = label || cell.upper()
                        ? "left"
                        : cell.type() == HeadType.GROUP ? format.headAlign() : format.align();
                Paint paint = fold(format.part(cell.type() == HeadType.VALUE ? "head2" : "head"));
                String ref = SbpReportLookTest.letters(cell.col()) + (headTop() + cell.row() + 1);
                Cell written = xlsx.cell(ref);
                String text = Boolean.TRUE.equals(format.upper()) ? cell.text().toUpperCase(Locale.ROOT) : cell.text();
                assertThat(written.text()).as(what + "head " + ref).isEqualTo(text.isEmpty() ? null : text);
                expect(what + "head " + ref, written.style(), paint, font, size, "General", align);
                assertThat(written.style().wrap()).as(what + "head " + ref).isTrue();
                edges(
                        what + "head " + ref,
                        written.style(),
                        full,
                        grid,
                        separator,
                        first,
                        last,
                        first && heavy(cell.at()));
                checked++;
            }

            // The rows.
            assertThat(xlsx.frozenCols())
                    .as(what + "labels in place")
                    .isEqualTo(look.sizes().frozenLabels());
            int kept = bodyTop() + (Boolean.FALSE.equals(format.stickyTotal()) ? 0 : 1);
            assertThat(xlsx.frozenRows()).as(what + "head in place").isEqualTo(kept);
            boolean wrapLabels = Boolean.TRUE.equals(format.wrapLabels());
            boolean red = redOf(format.negColor());
            List<String> above = null;
            for (int at = 0; at < look.rows().size(); at++) {
                Row row = look.rows().get(at);
                int line = bodyTop() + at + 1;
                boolean top =
                        row.kind().equals(SbpReportLook.ROW_GRAND) || row.kind().equals(SbpReportLook.ROW_GROUP);
                String rowPart = row.kind().equals(SbpReportLook.ROW_PLAIN) ? "row" : row.kind();
                Paint labelPaint = fold(
                        format.part("label"),
                        format.part(rowPart),
                        row.miss() ? format.part("miss") : null,
                        format.row(row.key()));
                for (int col = 0; col < labels; col++) {
                    String ref = SbpReportLookTest.letters(col) + line;
                    Cell written = xlsx.cell(ref);
                    String text = top ? (col == 0 ? row.labels().getFirst() : "") : shown(row.labels(), above, col);
                    assertThat(written.text()).as(what + "label " + ref).isEqualTo(text.isEmpty() ? null : text);
                    expect(what + "label " + ref, written.style(), labelPaint, font, size, "General", "left");
                    assertThat(written.style().wrap()).as(what + "label " + ref).isEqualTo(wrapLabels && !top);
                    boolean indented = col == 0 && row.kind().equals(SbpReportLook.ROW_NESTED);
                    assertThat(written.style().indent())
                            .as(what + "label " + ref)
                            .isEqualTo(indented ? 2 : 0);
                    edges(
                            what + "label " + ref,
                            written.style(),
                            full,
                            grid,
                            separator,
                            false,
                            col == labels - 1,
                            false);
                    checked++;
                }
                above = top ? null : row.labels();
                if (!wrapLabels || top) {
                    assertThat(xlsx.height(line)).as(what + "row " + line).isCloseTo(format.rowH() * PT, within(CLOSE));
                } else {
                    assertThat(xlsx.height(line))
                            .as(what + "row " + line)
                            .isGreaterThanOrEqualTo(format.rowH() * PT - CLOSE);
                }
                int column = labels;
                for (int col = 0; col < look.cols().size(); col++) {
                    Col tableCol = look.cols().get(col);
                    for (int vi = 0; vi < look.valueCount(); vi++, column++) {
                        String ref = SbpReportLookTest.letters(column) + line;
                        Cell written = xlsx.cell(ref);
                        Double value = row.cells().get(col).get(vi);
                        String kind = result.kinds().get(vi);
                        List<Paint> layers = new ArrayList<>();
                        if (!top) {
                            layers.add(format.part(rowPart));
                        }
                        layers.add(format.kind(kind));
                        layers.add(format.measure(keys.get(vi)));
                        for (String cut : cuts(tableCol)) {
                            layers.add(format.group(cut));
                        }
                        if (tableCol.sub()) {
                            layers.add(format.part("subcol"));
                        } else if (tableCol.key().equals(TOTAL) && form.cols().size() > 0) {
                            layers.add(format.part("totalcol"));
                        }
                        if (top) {
                            layers.add(format.part(rowPart));
                        }
                        if (row.miss()) {
                            layers.add(format.part("miss"));
                        }
                        layers.add(format.row(row.key()));
                        Paint paint = fold(layers.toArray(Paint[]::new));
                        if (value != null && value == 0 && paint.color() == null) {
                            paint = new Paint(
                                    paint.fill(), format.zeroColor(), paint.bold(), paint.italic(), null, null);
                        }
                        boolean percent = kind.equals("pct");
                        String number = numberFormat(percent, decimals(kind, keys.get(vi), vi), red);
                        expect(what + "number " + ref, written.style(), paint, font, size, number, format.align());
                        boolean first = vi == 0 && col > 0;
                        edges(
                                what + "number " + ref,
                                written.style(),
                                full,
                                grid,
                                separator,
                                first,
                                false,
                                first && heavy(col));
                        if (value == null) {
                            assertThat(written.number())
                                    .as(what + "number " + ref)
                                    .isNull();
                        } else {
                            double wanted = percent ? value / 100 : value;
                            assertThat(written.number())
                                    .as(what + "number " + ref)
                                    .isNotNull()
                                    .isCloseTo(wanted, within(Math.abs(wanted) * 1e-14));
                        }
                        checked++;
                    }
                }
            }
            return checked;
        }

        /** The label of a row in a column of labels: written once while the rows repeat it, unless repeated. */
        private String shown(List<String> labels, @Nullable List<String> above, int col) {
            if (Boolean.TRUE.equals(format.repeat()) || above == null || col == labels.size() - 1) {
                return labels.get(col);
            }
            for (int at = 0; at <= col; at++) {
                if (!above.get(at).equals(labels.get(at))) {
                    return labels.get(col);
                }
            }
            return "";
        }

        /** The decimals of a value, counted by the test: the value, else its kind, else the report, else by what it is. */
        private int decimals(String kind, String key, int vi) {
            Integer own = format.measure(key).dec();
            Integer byKind = format.kind(kind).dec();
            if (own != null) {
                return own;
            }
            if (byKind != null) {
                return byKind;
            }
            String asked = kind.equals("num") ? format.dec() : "auto";
            if (asked.equals("asis")) {
                return -1;
            }
            if (!asked.equals("auto")) {
                return Integer.parseInt(asked);
            }
            return switch (kind) {
                case "cnt" -> 0;
                case "pct" -> 1;
                case "ratio" -> 2;
                default -> whole(vi) ? 0 : 2;
            };
        }

        private boolean whole(int vi) {
            for (Row row : look.rows()) {
                for (List<@Nullable Double> cell : row.cells()) {
                    Double value = cell.get(vi);
                    if (value != null && Math.abs(value - Math.rint(value)) >= 1e-9) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** The column of the table starts the columns of another first cut. */
        private boolean heavy(int col) {
            if (form.cols().size() < 2 || col == 0) {
                return false;
            }
            Col here = look.cols().get(col);
            return here.key().equals(TOTAL)
                    || !part(here, 0).equals(part(look.cols().get(col - 1), 0));
        }
    }

    private static List<String> cuts(Col col) {
        if (col.key().equals(TOTAL)) {
            return List.of();
        }
        List<String> all = List.of(col.key().split(SEP, -1));
        return col.sub() ? all.subList(0, 1) : all;
    }

    private static String part(Col col, int cut) {
        return col.key().split(SEP, -1)[cut];
    }

    /** The format of a number as the prototype writes it. */
    private static String numberFormat(boolean percent, int decimals, boolean red) {
        String tail = switch (decimals) {
            case -1 -> ".##";
            case 0 -> "";
            case 1 -> ".0";
            default -> ".00";
        };
        if (percent) {
            return "0" + tail + "%";
        }
        return red ? "#,##0" + tail + ";[Red]-#,##0" + tail : "#,##0" + tail;
    }

    private static boolean redOf(String color) {
        int r = Integer.parseInt(color.substring(1, 3), 16);
        int g = Integer.parseInt(color.substring(3, 5), 16);
        int b = Integer.parseInt(color.substring(5, 7), 16);
        return r > 150 && g < 110 && b < 110;
    }

    /** A size of the screen in points, to a half of a point. */
    private static double points(int px) {
        return Math.round(px * PT * 2) / 2d;
    }

    private static String hex(String color) {
        return color.substring(1);
    }

    /** The paints laid one over another, the first under: what a later one says stands. */
    private static Paint fold(@Nullable Paint... layers) {
        String fill = null;
        String color = null;
        Boolean bold = null;
        Boolean italic = null;
        for (Paint layer : layers) {
            if (layer == null) {
                continue;
            }
            fill = layer.fill() != null ? layer.fill() : fill;
            color = layer.color() != null ? layer.color() : color;
            bold = layer.bold() != null ? layer.bold() : bold;
            italic = layer.italic() != null ? layer.italic() : italic;
        }
        return new Paint(fill, color, bold, italic, null, null);
    }

    private static void expect(
            String what, Style style, Paint paint, String font, double size, String format, String align) {
        assertThat(style.fill())
                .as(what + ": fill")
                .isEqualTo(paint.fill() == null || paint.fill().isEmpty() ? null : hex(paint.fill()));
        assertThat(style.color())
                .as(what + ": colour")
                .isEqualTo(paint.color() == null ? "000000" : hex(paint.color()));
        assertThat(style.bold()).as(what + ": bold").isEqualTo(Boolean.TRUE.equals(paint.bold()));
        assertThat(style.italic()).as(what + ": italic").isEqualTo(Boolean.TRUE.equals(paint.italic()));
        assertThat(style.font()).as(what + ": font").isEqualTo(font);
        assertThat(style.size()).as(what + ": size").isCloseTo(size, within(CLOSE));
        assertThat(style.format()).as(what + ": format").isEqualTo(format);
        assertThat(style.align()).as(what + ": place").isEqualTo(align);
    }

    private static void edges(
            String what,
            Style style,
            boolean full,
            String grid,
            String separator,
            boolean first,
            boolean last,
            boolean heavy) {
        assertThat(style.bottom()).as(what + ": line under").isEqualTo(new Edge("thin", grid));
        if (full) {
            assertThat(style.top()).as(what + ": line above").isEqualTo(new Edge("thin", grid));
            assertThat(style.left()).as(what + ": line left").isEqualTo(new Edge("thin", first ? separator : grid));
            assertThat(style.right()).as(what + ": line right").isEqualTo(new Edge("thin", last ? separator : grid));
            return;
        }
        assertThat(style.top()).as(what + ": line above").isEqualTo(Edge.NONE);
        assertThat(style.left())
                .as(what + ": line left")
                .isEqualTo(first ? new Edge(heavy ? "medium" : "thin", separator) : Edge.NONE);
        assertThat(style.right()).as(what + ": line right").isEqualTo(last ? new Edge("thin", separator) : Edge.NONE);
    }

    // ---- the formats of the test

    private static Format preset(String id) {
        Format format = SbpReportFormats.preset(id);
        assertThat(format).as(id).isNotNull();
        return format;
    }

    private static Form form(String id) {
        return SbpReportLookTest.forms().stream()
                .filter(one -> one.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static Paint fill(String color) {
        return new Paint(color, null, null, null, null, null);
    }

    private static Paint dec(int decimals) {
        return new Paint(null, null, null, null, decimals, null);
    }

    /** The standard format with other parts, kinds, values, groups and rows. */
    private static Format with(
            Map<String, Paint> parts,
            Map<String, Paint> kinds,
            Map<String, Paint> measures,
            Map<String, Paint> groups,
            Map<String, Paint> rows) {
        Format std = SbpReportFormats.standard();
        return new Format(
                std.font(),
                std.size(),
                std.titleSize(),
                std.rowH(),
                std.grid(),
                std.gridColor(),
                std.sepColor(),
                std.align(),
                std.headAlign(),
                std.dec(),
                std.upper(),
                std.wrap(),
                std.showSub(),
                std.stickyTotal(),
                std.zeroColor(),
                std.negColor(),
                std.repeat(),
                std.wrapLabels(),
                parts,
                kinds,
                measures,
                groups,
                rows,
                Map.of());
    }

    /** A format with other decimals of the numbers. */
    private static Format scalar(Format format, String decimals) {
        return new Format(
                format.font(),
                format.size(),
                format.titleSize(),
                format.rowH(),
                format.grid(),
                format.gridColor(),
                format.sepColor(),
                format.align(),
                format.headAlign(),
                decimals,
                format.upper(),
                format.wrap(),
                format.showSub(),
                format.stickyTotal(),
                format.zeroColor(),
                format.negColor(),
                format.repeat(),
                format.wrapLabels(),
                format.parts(),
                format.kinds(),
                format.measures(),
                format.groups(),
                format.rows(),
                format.labelW());
    }

    /**
     * The standard format with a change of every kind in it: the settings of the whole table, the parts, a kind of
     * values, the first value, the first cut of the columns, a row and a group of rows, the widths.
     */
    private static Format changed(Form form) {
        Result result = SbpReportLookTest.build(form);
        SbpReportLook std = SbpSavedReportViews.look(result, form.spec(), SbpReportLookTest.TEXTS);
        List<String> keys = SbpReportFormat.valueKeys(form.spec().values());
        Map<String, Paint> parts = new LinkedHashMap<>();
        parts.put("title", new Paint(null, "#1F4E79", true, true, null, null));
        parts.put("sub", new Paint(null, "#C00000", null, true, null, null));
        parts.put("head", new Paint("#FFF2CC", "#111827", false, null, null, null));
        parts.put("head2", new Paint("#E2F0D9", null, true, true, null, null));
        parts.put("grand", new Paint("", null, true, true, null, null));
        parts.put("group", new Paint("#DEEBF7", "#1F4E79", false, null, null, null));
        parts.put("nested", new Paint("#FBE5D6", null, null, null, null, null));
        parts.put("row", new Paint(null, null, null, true, null, null));
        parts.put("miss", new Paint("#FDE2E2", "#C00000", null, false, null, null));
        parts.put("label", new Paint(null, "#6D28D9", true, null, null, null));
        parts.put("totalcol", new Paint(null, "#1E6B3A", null, null, null, null));
        parts.put("subcol", new Paint("#E2F0D9", null, false, null, null, null));
        Map<String, Paint> kinds = new LinkedHashMap<>();
        kinds.put("num", new Paint(null, "#667085", null, null, null, null));
        kinds.put("cnt", new Paint("#D9F2EE", null, null, null, 1, null));
        kinds.put("pct", new Paint(null, null, true, null, 2, null));
        kinds.put("ratio", new Paint(null, null, null, null, 0, null));
        Map<String, Paint> measures = Map.of(keys.getFirst(), new Paint("#FFFF00", null, null, null, 0, 150));
        Map<String, Paint> groups = new LinkedHashMap<>();
        Col first = result.cols().getFirst();
        if (!first.key().equals(TOTAL)) {
            groups.put(part(first, 0), new Paint("#F8CBAD", null, null, true, null, null));
        }
        Map<String, Paint> rows = new LinkedHashMap<>();
        rows.put(std.rows().get(1).key(), new Paint("#DBDBDB", "#111827", true, false, null, null));
        rows.put(std.rows().getLast().key(), new Paint(null, "#6D28D9", null, null, null, null));
        return new Format(
                "times",
                16,
                24,
                40,
                "full",
                "#112233",
                "#445566",
                "center",
                "left",
                "1",
                true,
                false,
                false,
                false,
                "#777777",
                "#000080",
                true,
                true,
                parts,
                kinds,
                measures,
                groups,
                rows,
                Map.of("0", new Paint(null, null, null, null, null, 222)));
    }

    private static int firstKind(SbpReportLook look, String kind) {
        for (int vi = 0; vi < look.valueCount(); vi++) {
            if (look.kind(vi).equals(kind)) {
                return vi;
            }
        }
        throw new AssertionError("The form has no value of the kind " + kind);
    }

    private static <T> int firstWhere(List<T> list, java.util.function.Predicate<T> test) {
        for (int at = 0; at < list.size(); at++) {
            if (test.test(list.get(at))) {
                return at;
            }
        }
        throw new AssertionError("Nothing of the kind in the list");
    }

    /**
     * Writes a form to Excel in a format — into the folder named by {@code sbp.format.out} when it is given, with a
     * description of the table beside the file for the check against the prototype — and reads the file back.
     */
    private static Sheet write(Form form, String name, Format format) throws Exception {
        Result result = SbpReportLookTest.build(form);
        Spec spec = form.spec();
        SbpReportLook look = SbpSavedReportViews.look(result, spec, SbpReportLookTest.TEXTS, format);
        String out = System.getProperty("sbp.format.out");
        Path dir = out == null ? folder : Files.createDirectories(Path.of(out));
        Path file = dir.resolve("TEST-" + name + "-" + form.id() + ".xlsx");
        Files.write(file, SbpReportExcel.write(result, look, "TEST " + form.id(), "TEST"));
        if (out != null) {
            int[] widths = look.sizes().columnWidths();
            Map<String, Object> described = new LinkedHashMap<>();
            described.put("title", "TEST " + form.id());
            described.put("sub", result.periodLine());
            described.put("rows", form.rows().size());
            described.put("cols", form.cols().size());
            described.put("subRows", !Boolean.FALSE.equals(spec.subRows()));
            described.put("format", format);
            described.put("keys", SbpReportFormat.valueKeys(spec.values()));
            described.put("values", result.values());
            described.put("shortValues", result.shortValues());
            described.put("kinds", result.kinds());
            described.put("rowHeads", result.rowHeads());
            described.put("lines", result.lines());
            described.put("tableCols", result.cols());
            described.put("widths", widths);
            described.put("headHeights", look.sizes().headHeights(widths));
            described.put(
                    "rowHeights",
                    look.rows().stream()
                            .map(row -> look.sizes().rowHeight(row, widths))
                            .toList());
            described.put("frozen", look.sizes().frozenLabels());
            Files.writeString(
                    dir.resolve("TEST-" + name + "-" + form.id() + ".json"),
                    JsonMapper.shared().writeValueAsString(described));
        }
        return new Sheet(form, name, format, result, look, SbpXlsxSheet.read(file));
    }
}
