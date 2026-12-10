package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.smartup24.cms.instance.config.idempotency.IdempotencyFilter;
import com.smartup24.cms.instance.kauth.api.KauthPref;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/**
 * HTTP check of the composite columns of a reference book: a person builds one of other columns, the program
 * keeps the ready text in the row and fills it anew when a name the row reads is changed. Only TEST data.
 */
class SbpRefCompositeTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/refs";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private MdUserService users;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private SbpRefRepository refRepository;

    private MockMvc mvc;
    private String adminLogin;
    private String suffix;

    private record Session(Cookie session, Cookie csrf) {}

    @BeforeEach
    void setUp() {
        DefaultMockMvcBuilder builder = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity());
        IdempotencyFilter idempotency =
                wac.getBeanProvider(IdempotencyFilter.class).getIfAvailable();
        if (idempotency != null) {
            builder.addFilters(idempotency);
        }
        mvc = builder.build();
        suffix = UUID.randomUUID().toString().substring(0, 8).toLowerCase(Locale.ROOT);
        adminLogin = "sbp-admin-" + suffix;
        createUser(adminLogin, "chief_admin");
    }

    @Test
    @DisplayName(
            "составная колонка: человек выбирает части и порядок; готовое значение лежит в строке — у строки из листа Excel и у строки, набранной руками")
    void compositeColumnIsBuiltAndKeptInTheRow() throws Exception {
        Session admin = login(adminLogin);
        long place = places(admin);
        long region = createRef(
                admin,
                "TEST Вилоят " + suffix,
                4,
                false,
                List.of(
                        keyed(column("Суффикс", "text", null, null), "new-1"),
                        keyed(column("Топоним (код)", "ref", place, null), "new-2"),
                        composite("Полное название", null, List.of("new-2", "new-1"))));
        var card = sendGet(admin, BASE + "/" + region);
        String suffixCol = colId(card, 0);
        String placeCol = colId(card, 1);
        String fullCol = colId(card, 2);
        assertThat((String) read(card, "$.columns[2].type")).isEqualTo("composite");
        assertThat((List<String>) read(card, "$.columns[2].parts"))
                .as("the parts in the order picked, by the ids the new columns got")
                .containsExactly(placeCol, suffixCol);
        assertThat((List<String>) read(card, "$.columns[0].parts")).isEmpty();

        byte[] sheet = workbook(
                List.of("Код", "Суффикс", "Топоним (код)"),
                List.of(
                        List.of(1703, "вилояти", "001"),
                        List.of(1730, "", "002"),
                        List.of(1799, "вилояти", ""),
                        List.of(1798, "", ""),
                        List.of(1797, "вилояти", "009")));
        Map<String, String> mapping = new LinkedHashMap<>();
        mapping.put("codeColumn", "0");
        mapping.put("columns", suffixCol + ":1," + placeCol + ":2");
        var done = upload(admin, BASE + "/" + region + "/import", sheet, mapping);
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(done, "$.added")).isEqualTo(3);
        assertThat((List<Integer>) read(done, "$.refused[*].rowNo")).containsExactly(6, 7);
        assertThat((List<String>) read(done, "$.refused[*].reasons[0].messageKey"))
                .as("nothing to build a name of — refused; a link to no row — refused")
                .containsExactly("error.sbp.row_name_required", "error.sbp.val_ref_missing");

        var rows = sendGet(admin, BASE + "/" + region + "/rows");
        assertThat(cell(rows, "1703", "name")).isEqualTo("");
        assertThat(value(rows, "1703", fullCol)).isEqualTo("TEST Андижон вилояти");
        assertThat(value(rows, "1730", fullCol))
                .as("an empty part is passed by")
                .isEqualTo("TEST Асака");
        assertThat(value(rows, "1799", fullCol)).isEqualTo("вилояти");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1703')].labels['" + placeCol + "']"))
                .containsExactly("TEST Андижон");
        assertThat(stored(region, "1703", fullCol))
                .as("the ready text lies in the row itself")
                .isEqualTo("TEST Андижон вилояти");

        Map<String, Object> typed = new LinkedHashMap<>();
        typed.put(placeCol, "001");
        typed.put(fullCol, "TEST набрано руками");
        var byHand = send(admin, post(BASE + "/" + region + "/rows"), row("1726", "", typed));
        assertThat(byHand.getStatus()).as(byHand.getContentAsString()).isEqualTo(201);
        assertThat((String) read(byHand, "$.vals['" + fullCol + "']"))
                .as("the program builds the text; what a person sent for the column is not taken")
                .isEqualTo("TEST Андижон");
        var named = send(
                admin, post(BASE + "/" + region + "/rows"), row("1727", "TEST Тошкент", Map.of(suffixCol, "шаҳри")));
        assertThat(named.getStatus()).as(named.getContentAsString()).isEqualTo(201);
        assertThat((String) read(named, "$.vals['" + fullCol + "']")).isEqualTo("шаҳри");
        var bare = send(admin, post(BASE + "/" + region + "/rows"), row("1728", "", Map.of()));
        assertThat(bare.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(bare, "$.errors[*].messageKey")).contains("error.sbp.row_name_required");

        var found = mvc.perform(get(BASE + "/" + region + "/rows")
                        .param("q", "Андижон вилояти")
                        .cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat((List<String>) read(found, "$.items[*].code"))
                .as("the search of rows finds a row by its composite column")
                .containsExactly("1703");

        var mapped = upload(
                admin,
                BASE + "/" + region + "/import",
                workbook(List.of("Код", "Полное название"), List.of(List.of(1731, "TEST из листа"))),
                Map.of("codeColumn", "0", "columns", fullCol + ":1"));
        assertRefused(mapped, "error.sbp.import_mapping_invalid");
    }

    @Test
    @DisplayName(
            "правка названия в справочнике, на который ссылаются, меняет значение у зависимых строк — и дальше по цепочке; смена кода значение не меняет")
    void renamingAReferencedRowRenamesItsReaders() throws Exception {
        Session admin = login(adminLogin);
        long place = places(admin);
        long region = createRef(
                admin,
                "TEST Вилоят " + suffix,
                4,
                false,
                List.of(
                        keyed(column("Суффикс", "text", null, null), "new-1"),
                        keyed(column("Топоним (код)", "ref", place, null), "new-2"),
                        composite("Полное название", null, List.of("new-2", "new-1"))));
        var regionCard = sendGet(admin, BASE + "/" + region);
        String regionSuffix = colId(regionCard, 0);
        String regionPlace = colId(regionCard, 1);
        String regionFull = colId(regionCard, 2);
        Map<String, Object> andijan = new LinkedHashMap<>();
        andijan.put(regionSuffix, "вилояти");
        andijan.put(regionPlace, "001");
        var regionRow = send(admin, post(BASE + "/" + region + "/rows"), row("1703", "", andijan));
        assertThat(regionRow.getStatus()).as(regionRow.getContentAsString()).isEqualTo(201);
        long regionRowId = ((Number) read(regionRow, "$.id")).longValue();

        long district = createRef(
                admin,
                "TEST Туман " + suffix,
                7,
                false,
                List.of(
                        keyed(column("Суффикс", "text", null, null), "new-1"),
                        keyed(column("Топоним (код)", "ref", place, null), "new-2"),
                        keyed(column("Вилоят (код)", "ref", region, null), "new-3"),
                        composite("Полное название", null, List.of("new-2", "new-1", "new-3"))));
        var districtCard = sendGet(admin, BASE + "/" + district);
        String districtRegion = colId(districtCard, 2);
        String districtFull = colId(districtCard, 3);
        Map<String, Object> asaka = new LinkedHashMap<>();
        asaka.put(colId(districtCard, 0), "тумани");
        asaka.put(colId(districtCard, 1), "002");
        asaka.put(districtRegion, "1703");
        var districtRow = send(admin, post(BASE + "/" + district + "/rows"), row("1703202", "", asaka));
        assertThat(districtRow.getStatus()).as(districtRow.getContentAsString()).isEqualTo(201);
        assertThat((String) read(districtRow, "$.vals['" + districtFull + "']"))
                .as("a link gives the name its row goes by — here the composite column of the region")
                .isEqualTo("TEST Асака тумани TEST Андижон вилояти");
        assertThat((String) read(districtRow, "$.labels['" + districtRegion + "']"))
                .isEqualTo("TEST Андижон вилояти");

        long andijanId = rowId(place, "001");
        var renamed = send(admin, put(BASE + "/" + place + "/rows/" + andijanId), row("001", "TEST Андижан", Map.of()));
        assertThat(renamed.getStatus()).as(renamed.getContentAsString()).isEqualTo(200);
        assertThat(stored(region, "1703", regionFull))
                .as("the row that reads the renamed one follows")
                .isEqualTo("TEST Андижан вилояти");
        assertThat(stored(district, "1703202", districtFull))
                .as("and so does the row that reads that one")
                .isEqualTo("TEST Асака тумани TEST Андижан вилояти");

        long asakaId = rowId(place, "002");
        send(admin, put(BASE + "/" + place + "/rows/" + asakaId), row("002", "TEST Асака шаҳар", Map.of()));
        assertThat(stored(district, "1703202", districtFull)).isEqualTo("TEST Асака шаҳар тумани TEST Андижан вилояти");
        assertThat(stored(region, "1703", regionFull))
                .as("a row that does not read the renamed one stays")
                .isEqualTo("TEST Андижан вилояти");

        var ownName =
                send(admin, put(BASE + "/" + region + "/rows/" + regionRowId), row("1703", "TEST Водий", andijan));
        assertThat(ownName.getStatus()).as(ownName.getContentAsString()).isEqualTo(200);
        assertThat(stored(district, "1703202", districtFull))
                .as("a row that got a name of its own is read by it — with its suffix, as reports call the row")
                .isEqualTo("TEST Асака шаҳар тумани TEST Водий вилояти");

        var recoded = send(admin, put(BASE + "/" + place + "/rows/" + andijanId), row("010", "TEST Андижан", Map.of()));
        assertThat(recoded.getStatus()).as(recoded.getContentAsString()).isEqualTo(200);
        assertThat(stored(region, "1703", regionPlace)).isEqualTo("010");
        assertThat(stored(region, "1703", regionFull))
                .as("another code of the row behind the link is no other name")
                .isEqualTo("TEST Андижан вилояти");
    }

    @Test
    @DisplayName(
            "составная колонка в уже заполненном справочнике: добавили — строки получили значение; поменяли части — пересчитано; скрыли и вернули — зависимые строки идут следом")
    void compositeColumnAddedToAFilledBook() throws Exception {
        Session admin = login(adminLogin);
        long place = places(admin);
        String regionName = "TEST Вилоят " + suffix;
        long region = createRef(
                admin,
                regionName,
                4,
                false,
                List.of(column("Суффикс", "text", null, null), column("Топоним (код)", "ref", place, null)));
        var card = sendGet(admin, BASE + "/" + region);
        String suffixCol = colId(card, 0);
        String placeCol = colId(card, 1);
        Map<String, Object> andijan = new LinkedHashMap<>();
        andijan.put(suffixCol, "вилояти");
        andijan.put(placeCol, "001");
        send(admin, post(BASE + "/" + region + "/rows"), row("1703", "", andijan));
        Map<String, Object> city = new LinkedHashMap<>();
        city.put(suffixCol, "шаҳри");
        city.put(placeCol, "002");
        send(admin, post(BASE + "/" + region + "/rows"), row("1726", "TEST Тошкент", city));

        long district = createRef(
                admin,
                "TEST Туман " + suffix,
                7,
                false,
                List.of(
                        keyed(column("Суффикс", "text", null, null), "new-1"),
                        keyed(column("Вилоят (код)", "ref", region, null), "new-2"),
                        composite("Полное название", null, List.of("new-2", "new-1"))));
        var districtCard = sendGet(admin, BASE + "/" + district);
        String districtFull = colId(districtCard, 2);
        Map<String, Object> inAndijan = new LinkedHashMap<>();
        inAndijan.put(colId(districtCard, 0), "тумани");
        inAndijan.put(colId(districtCard, 1), "1703");
        send(admin, post(BASE + "/" + district + "/rows"), row("1703202", "", inAndijan));
        assertThat(stored(district, "1703202", districtFull))
                .as("the region has no composite column yet: it is read by its suffix alone, as reports call it")
                .isEqualTo("Вилояти тумани");

        List<Map<String, Object>> columns = new ArrayList<>();
        columns.add(saved(card, 0));
        columns.add(saved(card, 1));
        columns.add(composite("Полное название", null, List.of(placeCol, suffixCol)));
        var added = send(admin, put(BASE + "/" + region), book(regionName, lockVersion(admin, region), columns));
        assertThat(added.getStatus()).as(added.getContentAsString()).isEqualTo(200);
        String fullCol = colId(added, 2);
        assertThat(stored(region, "1703", fullCol))
                .as("the rows the book already held are filled")
                .isEqualTo("TEST Андижон вилояти");
        assertThat(stored(region, "1726", fullCol)).isEqualTo("TEST Асака шаҳри");
        assertThat((Boolean) read(added, "$.columns[2].hasData")).isTrue();
        assertThat(stored(district, "1703202", districtFull))
                .as("the rows of another book that read the named rows follow")
                .isEqualTo("TEST Андижон вилояти тумани");

        columns.set(2, composite("Полное название", Long.valueOf(fullCol), List.of("code", suffixCol, "name")));
        var changed = send(admin, put(BASE + "/" + region), book(regionName, lockVersion(admin, region), columns));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat(stored(region, "1703", fullCol))
                .as("other parts in another order: the code and the name of the row are parts too")
                .isEqualTo("1703 вилояти");
        assertThat(stored(region, "1726", fullCol)).isEqualTo("1726 шаҳри TEST Тошкент");
        assertThat(stored(district, "1703202", districtFull)).isEqualTo("1703 вилояти тумани");

        Map<String, Object> asText = new LinkedHashMap<>(column("Полное название", "text", null, null));
        asText.put("id", Long.valueOf(fullCol));
        var retyped = send(
                admin,
                put(BASE + "/" + region),
                book(regionName, lockVersion(admin, region), List.of(saved(card, 0), saved(card, 1), asText)));
        assertThat(retyped.getStatus()).as(retyped.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(retyped, "$.errors[*].messageKey")).contains("error.sbp.col_type_locked");

        Map<String, Object> hiddenFull = new LinkedHashMap<>(columns.get(2));
        hiddenFull.put("hidden", true);
        var hidden = send(
                admin,
                put(BASE + "/" + region),
                book(regionName, lockVersion(admin, region), List.of(saved(card, 0), saved(card, 1), hiddenFull)));
        assertThat(hidden.getStatus()).as(hidden.getContentAsString()).isEqualTo(200);
        assertThat(stored(region, "1703", fullCol))
                .as("the values of a hidden column stay in the rows")
                .isEqualTo("1703 вилояти");
        assertThat(stored(district, "1703202", districtFull))
                .as("a hidden composite column names no row: the region is read by its suffix again")
                .isEqualTo("Вилояти тумани");

        var back = send(admin, put(BASE + "/" + region), book(regionName, lockVersion(admin, region), columns));
        assertThat(back.getStatus()).as(back.getContentAsString()).isEqualTo(200);
        assertThat(stored(district, "1703202", districtFull)).isEqualTo("1703 вилояти тумани");
    }

    @Test
    @DisplayName(
            "составная колонка проверяется: без частей, из неизвестной, скрытой, «да / нет», другой составной или самой себя — отказ с причиной; число и дата входят как на экране")
    void compositeColumnIsChecked() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Товар " + suffix;
        assertColumnRefused(admin, name, List.of(composite("Полное", null, List.of())), "error.sbp.col_parts_required");
        assertColumnRefused(
                admin, name, List.of(composite("Полное", null, List.of("77777777"))), "error.sbp.col_part_invalid");
        assertColumnRefused(
                admin,
                name,
                List.of(
                        keyed(column("Есть", "bool", null, null), "new-1"),
                        composite("Полное", null, List.of("new-1"))),
                "error.sbp.col_part_invalid");
        assertColumnRefused(
                admin,
                name,
                List.of(
                        keyed(composite("Первая", null, List.of("code")), "new-1"),
                        composite("Вторая", null, List.of("new-1"))),
                "error.sbp.col_part_invalid");
        assertColumnRefused(
                admin,
                name,
                List.of(keyed(composite("Сама", null, List.of("new-1", "code")), "new-1")),
                "error.sbp.col_part_invalid");
        assertColumnRefused(
                admin,
                name,
                List.of(
                        keyed(column("Первый", "text", null, null), "new-1"),
                        keyed(column("Второй", "text", null, null), "new-1"),
                        composite("Полное", null, List.of("new-1"))),
                "error.sbp.col_part_invalid");

        Map<String, Object> built = composite("Полное", null, List.of("code", "new-1", "new-2", "name"));
        built.put("required", true);
        long goods = createRef(
                admin,
                name,
                4,
                false,
                List.of(
                        keyed(column("Вес", "number", null, null), "new-1"),
                        keyed(column("Дата", "date", null, null), "new-2"),
                        built));
        var card = sendGet(admin, BASE + "/" + goods);
        assertThat((Boolean) read(card, "$.columns[2].required"))
                .as("the program fills the column: it is never \"required\"")
                .isFalse();
        Map<String, Object> vals = new LinkedHashMap<>();
        vals.put(colId(card, 0), "12,50");
        vals.put(colId(card, 1), "2026-01-31");
        var row = send(admin, post(BASE + "/" + goods + "/rows"), row("A1", "TEST гравий", vals));
        assertThat(row.getStatus()).as(row.getContentAsString()).isEqualTo(201);
        assertThat((String) read(row, "$.vals['" + colId(card, 2) + "']")).isEqualTo("A1 12.5 31.01.2026 TEST гравий");

        Map<String, Object> hiddenPart = saved(card, 0);
        hiddenPart.put("hidden", true);
        Map<String, Object> stillListed = composite(
                "Полное", Long.valueOf(colId(card, 2)), List.of("code", colId(card, 0), colId(card, 1), "name"));
        var hidden = send(
                admin,
                put(BASE + "/" + goods),
                book(name, lockVersion(admin, goods), List.of(hiddenPart, saved(card, 1), stillListed)));
        assertThat(hidden.getStatus()).as(hidden.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(hidden, "$.errors[*].messageKey"))
                .as("a column a composite one is built of is not hidden while it is a part")
                .contains("error.sbp.col_part_invalid");
    }

    @Test
    @DisplayName(
            "ссылка строки на саму себя названия не даёт: строка без своего названия с такой ссылкой не принимается, а со ссылкой на другую строку — принимается")
    void linkToItselfNamesNoRow() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Звено " + suffix;
        long unit = createRef(admin, name, 4, false, List.of());
        List<Map<String, Object>> columns = List.of(
                keyed(column("Верхнее звено", "ref", unit, null), "new-1"),
                composite("Название по верхнему", null, List.of("new-1")));
        var changed = send(admin, put(BASE + "/" + unit), book(name, lockVersion(admin, unit), columns));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        String up = colId(changed, 0);
        String rows = BASE + "/" + unit + "/rows";
        var head = send(admin, post(rows), row("1", "TEST верхнее звено", Map.of()));
        assertThat(head.getStatus()).as(head.getContentAsString()).isEqualTo(201);

        var itself = send(admin, post(rows), row("2", "", Map.of(up, "2")));
        assertThat(itself.getStatus()).as(itself.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(itself, "$.errors[*].messageKey")).contains("error.sbp.row_name_required");

        var other = send(admin, post(rows), row("3", "", Map.of(up, "1")));
        assertThat(other.getStatus()).as(other.getContentAsString()).isEqualTo(201);
        assertThat((String) read(other, "$.vals['" + colId(changed, 1) + "']"))
                .as("the row goes by the name of the row its link points at")
                .isEqualTo("TEST верхнее звено");

        var headItself =
                send(admin, put(rows + "/" + rowId(unit, "1")), row("1", "TEST верхнее звено", Map.of(up, "1")));
        assertThat(headItself.getStatus()).as(headItself.getContentAsString()).isEqualTo(200);
        assertThat((String) read(headItself, "$.vals['" + colId(changed, 1) + "']"))
                .as("a row that points at itself reads its own name")
                .isEqualTo("TEST верхнее звено");
    }

    @Test
    @DisplayName(
            "строки без названий, которые читают друг друга по кругу, не растут; длинная цепочка строк получает новое название вся")
    void rowsThatReadEachOtherDoNotGrow() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Круг " + suffix;
        long unit = createRef(admin, name, 4, false, List.of());
        List<Map<String, Object>> columns = List.of(
                keyed(column("Суффикс", "text", null, null), "new-1"),
                keyed(column("Верхний", "ref", unit, null), "new-2"),
                composite("Полное", null, List.of("new-2", "new-1")));
        var changed = send(admin, put(BASE + "/" + unit), book(name, lockVersion(admin, unit), columns));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        String tail = colId(changed, 0);
        String up = colId(changed, 1);
        String full = colId(changed, 2);
        String rows = BASE + "/" + unit + "/rows";
        assertThat(send(admin, post(rows), row("1", "", Map.of(tail, "sy"))).getStatus())
                .isEqualTo(201);
        assertThat(send(admin, post(rows), row("2", "", Map.of(tail, "sx", up, "1")))
                        .getStatus())
                .isEqualTo(201);
        assertThat(stored(unit, "2", full)).isEqualTo("sy sx");

        var circle = send(admin, put(rows + "/" + rowId(unit, "1")), row("1", "", Map.of(tail, "sy", up, "2")));
        assertThat(circle.getStatus()).as(circle.getContentAsString()).isEqualTo(200);
        assertThat(stored(unit, "1", full))
                .as("the row met again on the way to itself gives nothing: the text is built of what people typed")
                .isEqualTo("sx sy");
        assertThat(stored(unit, "2", full)).isEqualTo("sy sx");
        for (String next : List.of("sx2", "sx3")) {
            var edited = send(admin, put(rows + "/" + rowId(unit, "2")), row("2", "", Map.of(tail, next, up, "1")));
            assertThat(edited.getStatus()).as(edited.getContentAsString()).isEqualTo(200);
            assertThat(stored(unit, "2", full))
                    .as("another edit inside the circle adds nothing to the text")
                    .isEqualTo("sy " + next);
            assertThat(stored(unit, "1", full)).isEqualTo(next + " sy");
        }

        // A circle through a row with a name of its own: met again, it gives the name reports call it by.
        assertThat(send(admin, post(rows), row("200", "TEST Андижон", Map.of(tail, "вилояти")))
                        .getStatus())
                .isEqualTo(201);
        assertThat(send(admin, post(rows), row("201", "", Map.of(tail, "y", up, "200")))
                        .getStatus())
                .isEqualTo(201);
        var named = send(
                admin,
                put(rows + "/" + rowId(unit, "200")),
                row("200", "TEST Андижон", Map.of(tail, "вилояти", up, "201")));
        assertThat(named.getStatus()).as(named.getContentAsString()).isEqualTo(200);
        assertThat(stored(unit, "201", full)).isEqualTo("TEST Андижон вилояти y");
        assertThat(stored(unit, "200", full)).isEqualTo("TEST Андижон вилояти y вилояти");

        var selfLink = send(
                admin,
                put(rows + "/" + rowId(unit, "200")),
                row("200", "TEST Андижон", Map.of(tail, "вилояти", up, "200")));
        assertThat(selfLink.getStatus()).as(selfLink.getContentAsString()).isEqualTo(200);
        assertThat(stored(unit, "200", full))
                .as("a row that points at itself reads its own name: the suffix is not said twice")
                .isEqualTo("TEST Андижон вилояти");

        // A chain of twelve rows, each one read by the next.
        assertThat(send(admin, post(rows), row("100", "TEST R", Map.of())).getStatus())
                .isEqualTo(201);
        for (int i = 101; i <= 111; i++) {
            Map<String, Object> vals = Map.of(tail, "s" + i, up, Integer.toString(i - 1));
            assertThat(send(admin, post(rows), row(Integer.toString(i), "", vals))
                            .getStatus())
                    .isEqualTo(201);
        }
        String chain = "s101 s102 s103 s104 s105 s106 s107 s108 s109 s110 s111";
        assertThat(stored(unit, "111", full)).isEqualTo("TEST R " + chain);
        var renamed = send(admin, put(rows + "/" + rowId(unit, "100")), row("100", "TEST Q", Map.of()));
        assertThat(renamed.getStatus()).as(renamed.getContentAsString()).isEqualTo(200);
        assertThat(stored(unit, "111", full))
                .as("the last row of the chain follows the first one, however long the chain")
                .isEqualTo("TEST Q " + chain);
    }

    @Test
    @DisplayName(
            "ссылка читает название строки таким, каким его дают отчёты: строка, названная по типу, даёт свой тип; правка типа меняет текст у читающих строк")
    void linkReadsTheNameReportsCallTheRowBy() throws Exception {
        Session admin = login(adminLogin);
        long office = createRef(admin, "TEST Офис " + suffix, 4, false, List.of(column("Тип", "text", null, null)));
        String type = colId(sendGet(admin, BASE + "/" + office), 0);
        String offices = BASE + "/" + office + "/rows";
        assertThat(send(admin, post(offices), row("10", "", Map.of(type, "Головной офис")))
                        .getStatus())
                .isEqualTo(201);
        assertThat(send(admin, post(offices), row("20", "TEST Филиал", Map.of(type, "филиал")))
                        .getStatus())
                .isEqualTo(201);
        long account = createRef(
                admin,
                "TEST Счёт " + suffix,
                4,
                false,
                List.of(
                        keyed(column("Офис", "ref", office, null), "new-1"),
                        composite("Полное", null, List.of("code", "new-1"))));
        var card = sendGet(admin, BASE + "/" + account);
        String link = colId(card, 0);
        String full = colId(card, 1);
        String accounts = BASE + "/" + account + "/rows";
        var head = send(admin, post(accounts), row("1", "TEST счёт головного офиса", Map.of(link, "10")));
        assertThat(head.getStatus()).as(head.getContentAsString()).isEqualTo(201);
        assertThat((String) read(head, "$.vals['" + full + "']"))
                .as("a row without a name of its own is named by its type, as in reports")
                .isEqualTo("1 Головной офис");
        var branch = send(admin, post(accounts), row("2", "TEST счёт филиала", Map.of(link, "20")));
        assertThat((String) read(branch, "$.vals['" + full + "']")).isEqualTo("2 TEST Филиал филиал");

        var retyped =
                send(admin, put(offices + "/" + rowId(office, "10")), row("10", "", Map.of(type, "Главный офис")));
        assertThat(retyped.getStatus()).as(retyped.getContentAsString()).isEqualTo(200);
        assertThat(stored(account, "1", full))
                .as("the type changed — the row is read by another name, its readers follow")
                .isEqualTo("1 Главный офис");
        assertThat(stored(account, "2", full)).isEqualTo("2 TEST Филиал филиал");
    }

    @Test
    @DisplayName(
            "пересчёт программой меняет только составные колонки: число строки остаётся как ввели, а его текст одинаков при сохранении и при пересчёте; в листе без названий одинаковые строки не принимаются")
    void refillTouchesTheCompositeColumnsOnly() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Груз " + suffix;
        long goods = createRef(
                admin,
                name,
                4,
                false,
                List.of(
                        keyed(column("Вес", "number", null, null), "new-1"),
                        composite("Полное", null, List.of("new-1"))));
        var card = sendGet(admin, BASE + "/" + goods);
        String weight = colId(card, 0);
        String full = colId(card, 1);
        var row = send(
                admin,
                post(BASE + "/" + goods + "/rows"),
                row("A1", "TEST щебень", Map.of(weight, "12345678901234.567")));
        assertThat(row.getStatus()).as(row.getContentAsString()).isEqualTo(201);
        String text = read(row, "$.vals['" + full + "']");
        Map<String, Object> wider = composite("Полное", Long.valueOf(full), List.of(weight, "code"));
        var changed = send(
                admin, put(BASE + "/" + goods), book(name, lockVersion(admin, goods), List.of(saved(card, 0), wider)));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat(stored(goods, "A1", full))
                .as("the number reads the same when the row is saved and when the program fills it anew")
                .isEqualTo(text + " A1");
        assertThat(stored(goods, "A1", weight))
                .as("the number a person typed is not rewritten by the program")
                .isEqualTo("12345678901234.567");

        long place = places(admin);
        long district = createRef(
                admin,
                "TEST Туман " + suffix,
                7,
                false,
                List.of(
                        keyed(column("Суффикс", "text", null, null), "new-1"),
                        keyed(column("Топоним (код)", "ref", place, null), "new-2"),
                        composite("Полное название", null, List.of("new-2", "new-1"))));
        var districtCard = sendGet(admin, BASE + "/" + district);
        byte[] file = workbook(
                List.of("Суффикс", "Топоним (код)"),
                List.of(List.of("тумани", "001"), List.of("тумани", "001"), List.of("шаҳри", "001")));
        Map<String, String> mapping = Map.of("columns", colId(districtCard, 0) + ":0," + colId(districtCard, 1) + ":1");
        var loaded = upload(admin, BASE + "/" + district + "/import", file, mapping);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(loaded, "$.added")).isEqualTo(2);
        assertThat((List<String>) read(loaded, "$.refused[*].reasons[0].messageKey"))
                .as("the second row of the sheet differs from the first by the code alone")
                .containsExactly("error.sbp.row_twin");
    }

    @Test
    @DisplayName(
            "пока справочники меняет другая работа, правка ждёт, а не дождавшись — получает понятный отказ «повторите», а не ошибку сервера")
    void changeThatCannotWaitIsRefusedClearly() throws Exception {
        Session admin = login(adminLogin);
        long place = places(admin);
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread other = new Thread(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            refRepository.lockWrites();
            held.countDown();
            try {
                release.await(90, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }));
        other.start();
        try {
            assertThat(held.await(60, TimeUnit.SECONDS)).isTrue();
            var refused = send(admin, post(BASE + "/" + place + "/rows"), row("003", "TEST Марҳамат", Map.of()));
            assertThat(refused.getStatus()).as(refused.getContentAsString()).isEqualTo(409);
            assertThat((String) read(refused, "$.messageKey")).isEqualTo("error.sbp.refs_busy");
        } finally {
            release.countDown();
            other.join();
        }
        var stored = send(admin, post(BASE + "/" + place + "/rows"), row("004", "TEST Шаҳрихон", Map.of()));
        assertThat(stored.getStatus())
                .as("the other work has ended: the next change goes through")
                .isEqualTo(201);
    }

    // --- what the tests of the composite columns share

    /** The book the others point at: two rows with names of their own. */
    private long places(Session admin) throws Exception {
        long place = createRef(admin, "TEST Топоним " + suffix, 3, true, List.of());
        for (List<String> one : List.of(List.of("001", "TEST Андижон"), List.of("002", "TEST Асака"))) {
            var added = send(admin, post(BASE + "/" + place + "/rows"), row(one.get(0), one.get(1), Map.of()));
            assertThat(added.getStatus()).as(added.getContentAsString()).isEqualTo(201);
        }
        return place;
    }

    private static Map<String, Object> row(String code, String name, Map<String, Object> vals) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("code", code);
        row.put("name", name);
        row.put("vals", vals);
        return row;
    }

    /** A new column with the word a composite column of the same request lists it by. */
    private static Map<String, Object> keyed(Map<String, Object> column, String key) {
        column.put("key", key);
        return column;
    }

    private static Map<String, Object> composite(String name, Long id, List<String> parts) {
        Map<String, Object> column = column(name, "composite", null, null);
        if (id != null) {
            column.put("id", id);
        }
        column.put("parts", parts);
        return column;
    }

    /** A column of a book as the screen sends it back unchanged. */
    private static Map<String, Object> saved(MockHttpServletResponse card, int index) throws Exception {
        Map<String, Object> read = read(card, "$.columns[" + index + "]");
        Map<String, Object> column = new LinkedHashMap<>(read);
        column.remove("hasData");
        return column;
    }

    private static Map<String, Object> book(String name, int lockVersion, List<Map<String, Object>> columns) {
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", name);
        book.put("descr", "TEST");
        book.put("codeLen", 4);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("lockVersion", lockVersion);
        book.put("columns", columns);
        return book;
    }

    private int lockVersion(Session admin, long refId) throws Exception {
        return read(sendGet(admin, BASE + "/" + refId), "$.lockVersion");
    }

    private static String colId(MockHttpServletResponse card, int index) throws Exception {
        return String.valueOf((Number) read(card, "$.columns[" + index + "].id"));
    }

    private static String cell(MockHttpServletResponse rows, String code, String field) throws Exception {
        List<String> found = read(rows, "$.items[?(@.code == '" + code + "')]." + field);
        assertThat(found).as(code + " " + field).hasSize(1);
        return found.getFirst();
    }

    private static String value(MockHttpServletResponse rows, String code, String colId) throws Exception {
        return cell(rows, code, "vals['" + colId + "']");
    }

    /** The value of a column as the row holds it in the database. */
    private String stored(long refId, String code, String colId) {
        return jdbc.sql("select vals ->> :key from sbp_ref_rows where ref_id = :ref and code = :code")
                .param("key", colId)
                .param("ref", refId)
                .param("code", code)
                .query(String.class)
                .single();
    }

    private long rowId(long refId, String code) {
        return jdbc.sql("select id from sbp_ref_rows where ref_id = :ref and code = :code")
                .param("ref", refId)
                .param("code", code)
                .query(Long.class)
                .single();
    }

    private void assertColumnRefused(Session admin, String name, List<Map<String, Object>> columns, String key)
            throws Exception {
        Map<String, Object> body = book(name, 0, columns);
        body.remove("lockVersion");
        var response = send(admin, post(BASE), body);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(response, "$.errors[*].messageKey")).contains(key);
    }

    // --- helpers

    /** A workbook of two sheets: the first with an empty first row, the header and the rows; the second empty. */
    private static byte[] workbook(List<String> header, List<List<Object>> rows) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = new Workbook(out, "sbp-test", "1.0");
        {
            Worksheet sheet = book.newWorksheet("TEST лист");
            for (int c = 0; c < header.size(); c++) {
                sheet.value(1, c, header.get(c));
            }
            for (int r = 0; r < rows.size(); r++) {
                for (int c = 0; c < rows.get(r).size(); c++) {
                    Object value = rows.get(r).get(c);
                    if (value instanceof Number number) {
                        sheet.value(r + 2, c, number);
                    } else if (!String.valueOf(value).isEmpty()) {
                        sheet.value(r + 2, c, String.valueOf(value));
                    }
                }
            }
            book.newWorksheet("TEST второй");
        }
        book.finish();
        return out.toByteArray();
    }

    private MockHttpServletResponse upload(Session s, String url, byte[] file, Map<String, String> params)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request =
                multipart(url).file(new MockMultipartFile("file", "TEST.xlsx", XLSX, file));
        params.forEach(request::param);
        request.cookie(s.session(), s.csrf()).header("X-XSRF-TOKEN", s.csrf().getValue());
        var response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isNotEqualTo(500);
        return response;
    }

    private long createRef(Session s, String name, int codeLen, boolean codePad, List<Map<String, Object>> columns)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("descr", "TEST");
        body.put("codeLen", codeLen);
        body.put("codePad", codePad);
        body.put("nameLen", 100);
        body.put("columns", columns);
        var response = send(s, post(BASE), body);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return ((Number) read(response, "$.id")).longValue();
    }

    private static Map<String, Object> column(String name, String type, Long targetRefId, Boolean required) {
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", name);
        column.put("type", type);
        if ("text".equals(type)) {
            column.put("textLen", 50);
        }
        column.put("targetRefId", targetRefId);
        column.put("required", Boolean.TRUE.equals(required));
        return column;
    }

    private static void assertRefused(MockHttpServletResponse response, String key) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat((String) read(response, "$.messageKey")).isEqualTo(key);
    }

    private void createUser(String login, String role) {
        Long systemId = jdbc.sql("select id from md_users where login = 'system'")
                .query(Long.class)
                .single();
        Long roleId = jdbc.sql("select id from md_roles where pcode = :role")
                .param("role", role)
                .query(Long.class)
                .single();
        users.createUser(
                "TEST " + login,
                login,
                login + "@test.local",
                null,
                PASSWORD,
                null,
                "ru",
                "UTC",
                null,
                Map.of(),
                false,
                false,
                List.of(roleId),
                systemId);
    }

    private Session login(String login) throws Exception {
        var response = mvc.perform(SbpTestRequests.signIn()
                        .contentType("application/json")
                        .content(json(Map.of("login", login, "password", PASSWORD, "deviceInfo", "test"))))
                .andReturn()
                .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        Cookie session = response.getCookie(KauthPref.SESSION_COOKIE_NAME);
        assertThat(session).as("session cookie").isNotNull();
        Cookie csrf = response.getCookie("XSRF-TOKEN");
        if (csrf == null) {
            var handshake = mvc.perform(get("/api/v1/auth/me").cookie(session))
                    .andReturn()
                    .getResponse();
            assertThat(handshake.getStatus()).isEqualTo(200);
            csrf = handshake.getCookie("XSRF-TOKEN");
        }
        assertThat(csrf).as("XSRF-TOKEN cookie").isNotNull();
        return new Session(session, csrf);
    }

    /** A PUT from the revision the record has now, as a screen that has just read it sends. */
    private MockHttpServletRequestBuilder put(String url) {
        return SbpTestRequests.put(jdbc, url);
    }

    private MockHttpServletResponse send(Session s, MockHttpServletRequestBuilder request, Object body)
            throws Exception {
        request.cookie(s.session(), s.csrf()).header("X-XSRF-TOKEN", s.csrf().getValue());
        if (body != null) {
            request.contentType("application/json").content(json(body));
        }
        var response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isNotEqualTo(500);
        return response;
    }

    private MockHttpServletResponse sendGet(Session s, String url) throws Exception {
        var response =
                mvc.perform(get(url).cookie(s.session(), s.csrf())).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response;
    }

    private static <T> T read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(StandardCharsets.UTF_8), path);
    }

    private static String json(Object value) {
        return new ObjectMapper().writeValueAsString(value);
    }
}
