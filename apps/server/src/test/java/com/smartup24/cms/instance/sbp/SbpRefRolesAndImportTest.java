package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.smartup24.cms.instance.config.idempotency.IdempotencyFilter;
import com.smartup24.cms.instance.kauth.api.KauthPref;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/** HTTP check of the roles of a reference book and of loading an Excel sheet into it: only TEST data. */
class SbpRefRolesAndImportTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/refs";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private MdUserService users;

    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private String adminLogin;
    private String readerLogin;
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
        readerLogin = "sbp-reader-" + suffix;
        createUser(adminLogin, "chief_admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName("версия записи: роль меняют от версии справочника — без неё 428, с устаревшей 409")
    void rolesNameTheRevisionOfTheBook() throws Exception {
        Session admin = login(adminLogin);
        long bank = createRef(admin, "TEST Банк версий " + suffix, 5, true, List.of());
        String roles = BASE + "/" + bank + "/roles";
        Number revision = read(sendGet(admin, BASE + "/" + bank), "$.lockVersion");

        assertThat(send(
                                admin,
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(roles + "/0"),
                                Map.of("name", "TEST плательщик"))
                        .getStatus())
                .as("no revision named")
                .isEqualTo(428);
        var renamed = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(roles + "/0")
                        .header("If-Match", "\"" + revision + "\""),
                Map.of("name", "TEST плательщик"));
        assertThat(renamed.getStatus()).as(renamed.getContentAsString()).isEqualTo(200);
        assertThat(((Number) read(renamed, "$.lockVersion")).longValue())
                .as("a change of a role moves the revision of the book on")
                .isGreaterThan(revision.longValue());

        var stale = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(roles)
                        .header("If-Match", "\"" + revision + "\""),
                Map.of("enabled", true));
        assertThat(stale.getStatus()).as("the book has moved on").isEqualTo(409);
        assertThat((Boolean) read(sendGet(admin, BASE + "/" + bank), "$.rolesOn"))
                .as("a refused change changes nothing")
                .isFalse();
    }

    @Test
    @DisplayName("одна кнопка «Сохранить»: название справочника и роли уходят одним запросом — всё или ничего")
    void rolesAreSavedWithTheBook() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Район " + suffix;
        long book = createRef(admin, name, 5, true, List.of());
        String url = BASE + "/" + book;
        Number added = read(send(admin, post(url + "/roles"), Map.of("name", "TEST где выдан")), "$.roles[1].id");
        Number kept = read(send(admin, post(url + "/roles"), Map.of("name", "TEST лишняя")), "$.roles[2].id");
        Number revision = read(sendGet(admin, url), "$.lockVersion");

        var saved = send(
                admin,
                put(url),
                bookWithRoles(
                        name + " новый",
                        revision,
                        true,
                        "TEST район офиса",
                        List.of(role(added, "TEST район выдачи"), role(null, " TEST район заёмщика "))));
        assertThat(saved.getStatus()).as(saved.getContentAsString()).isEqualTo(200);
        assertThat((String) read(saved, "$.name")).isEqualTo(name + " новый");
        assertThat((List<String>) read(saved, "$.roles[*].name"))
                .as("the main role is renamed, the added one too, a new one comes, the one left out goes")
                .containsExactly("TEST район офиса", "TEST район выдачи", "TEST район заёмщика");
        assertThat((Integer) read(saved, "$.roles[1].id")).isEqualTo(added.intValue());
        assertThat(((Number) read(saved, "$.lockVersion")).longValue())
                .as("one save moves the revision of the book on once")
                .isEqualTo(revision.longValue() + 1);
        Number next = read(saved, "$.lockVersion");
        assertThat(kept).isNotNull();

        var taken = send(
                admin,
                put(url),
                bookWithRoles(
                        name + " третий",
                        next,
                        true,
                        "TEST район офиса",
                        List.of(role(added, "TEST район выдачи"), role(null, "test  РАЙОН офиса"))));
        assertInvalid(taken, "error.sbp.role_name_taken");
        assertInvalid(
                send(admin, put(url), bookWithRoles(name, next, true, "", List.of(role(added, " ")))),
                "error.sbp.role_name_required");
        var after = sendGet(admin, url);
        assertThat((String) read(after, "$.name"))
                .as("a refused save changes nothing: neither the name of the book nor its roles")
                .isEqualTo(name + " новый");
        assertThat((List<?>) read(after, "$.roles")).hasSize(3);
        assertThat(((Number) read(after, "$.lockVersion")).longValue()).isEqualTo(next.longValue());

        var stale = send(admin, put(url), bookWithRoles(name, revision, false, "", List.of()));
        assertThat(stale.getStatus()).as("the book has moved on").isEqualTo(409);
        assertThat((List<?>) read(sendGet(admin, url), "$.roles")).hasSize(3);

        var off = send(
                admin,
                put(url),
                bookWithRoles(name + " новый", next, false, "", List.of(role(added, "TEST район выдачи"))));
        assertThat(off.getStatus()).as(off.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(off, "$.rolesOn")).isFalse();
        assertThat((List<String>) read(off, "$.roles[*].name")).containsExactly("", "TEST район выдачи");

        var plain = new LinkedHashMap<String, Object>(
                bookWithRoles(name + " без ролей", read(off, "$.lockVersion"), true, "x", List.of()));
        plain.remove("roles");
        var untouched = send(admin, put(url), plain);
        assertThat(untouched.getStatus()).as(untouched.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(untouched, "$.roles[*].name"))
                .as("a request without roles leaves the roles as they are")
                .containsExactly("", "TEST район выдачи");
    }

    private static Map<String, Object> role(Number id, String name) {
        Map<String, Object> role = new LinkedHashMap<>();
        role.put("id", id);
        role.put("name", name);
        return role;
    }

    private static Map<String, Object> bookWithRoles(
            String name, Number lockVersion, boolean enabled, String mainName, List<Map<String, Object>> added) {
        Map<String, Object> roles = new LinkedHashMap<>();
        roles.put("enabled", enabled);
        roles.put("mainName", mainName);
        roles.put("added", added);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("descr", "");
        body.put("codeLen", 5);
        body.put("codePad", true);
        body.put("nameLen", 100);
        body.put("lockVersion", lockVersion);
        body.put("columns", List.of());
        body.put("roles", roles);
        return body;
    }

    @Test
    @DisplayName("роли: первая — основная, добавить, переименовать, удалить; имя уникально; выключатель")
    void rolesOfBook() throws Exception {
        Session admin = login(adminLogin);
        long bank = createRef(admin, "TEST Банк " + suffix, 5, true, List.of());
        String roles = BASE + "/" + bank + "/roles";

        var fresh = sendGet(admin, BASE + "/" + bank);
        assertThat((Boolean) read(fresh, "$.rolesOn")).isFalse();
        assertThat((List<?>) read(fresh, "$.roles")).hasSize(1);
        assertThat((Boolean) read(fresh, "$.roles[0].main")).isTrue();
        assertThat((String) read(fresh, "$.roles[0].name")).isEmpty();

        Number beforeRole = read(fresh, "$.lockVersion");
        var added = send(admin, post(roles), Map.of("name", " TEST получатель "));
        assertThat(added.getStatus()).as(added.getContentAsString()).isEqualTo(201);
        assertThat(((Number) read(added, "$.lockVersion")).longValue())
                .as("a role added moves the revision of the book on: a screen that read it before is told so")
                .isGreaterThan(beforeRole.longValue());
        assertThat((Boolean) read(added, "$.rolesOn"))
                .as("adding a role switches roles on")
                .isTrue();
        assertThat((String) read(added, "$.roles[1].name")).isEqualTo("TEST получатель");
        Number roleId = read(added, "$.roles[1].id");

        assertInvalid(send(admin, post(roles), Map.of("name", "test  ПОЛУЧАТЕЛЬ")), "error.sbp.role_name_taken");
        assertInvalid(send(admin, post(roles), Map.of("name", " ")), "error.sbp.role_name_required");
        assertInvalid(send(admin, post(roles), Map.of("name", "T".repeat(61))), "error.sbp.role_name_too_long");
        assertInvalid(send(admin, put(roles + "/0"), Map.of("name", "TEST получатель")), "error.sbp.role_name_taken");

        var main = send(admin, put(roles + "/0"), Map.of("name", "TEST плательщик"));
        assertThat((String) read(main, "$.roles[0].name")).isEqualTo("TEST плательщик");
        assertInvalid(
                send(admin, put(roles + "/" + roleId), Map.of("name", "TEST плательщик")), "error.sbp.role_name_taken");
        var renamed = send(admin, put(roles + "/" + roleId), Map.of("name", "TEST посредник"));
        assertThat((String) read(renamed, "$.roles[1].name")).isEqualTo("TEST посредник");
        var mainEmptied = send(admin, put(roles + "/0"), Map.of("name", ""));
        assertThat((String) read(mainEmptied, "$.roles[0].name")).isEmpty();

        var off = send(admin, put(roles), Map.of("enabled", false));
        assertThat((Boolean) read(off, "$.rolesOn")).isFalse();
        assertThat((List<?>) read(off, "$.roles"))
                .as("switching off keeps the roles")
                .hasSize(2);

        Session reader = login(readerLogin);
        assertThat(send(reader, post(roles), Map.of("name", "TEST чужая")).getStatus())
                .isEqualTo(403);
        assertThat(send(reader, delete(roles + "/" + roleId), null).getStatus()).isEqualTo(403);
        assertThat((List<?>) read(sendGet(reader, BASE + "/" + bank), "$.roles"))
                .hasSize(2);

        assertThat(send(admin, delete(roles + "/0"), null).getStatus()).isEqualTo(409);
        assertThat(send(admin, delete(roles + "/999999999"), null).getStatus()).isEqualTo(404);
        Number beforeRemoval = read(sendGet(admin, BASE + "/" + bank), "$.lockVersion");
        var removed = send(admin, delete(roles + "/" + roleId), null);
        assertThat(removed.getStatus()).as(removed.getContentAsString()).isEqualTo(200);
        assertThat(((Number) read(removed, "$.lockVersion")).longValue())
                .as("a role removed moves the revision of the book on")
                .isGreaterThan(beforeRemoval.longValue());
        assertThat((List<?>) read(removed, "$.roles")).hasSize(1);
    }

    @Test
    @DisplayName("лист Excel: строка либо загружена, либо отклонена с причиной; колонка листа становится колонкой")
    void sheetFillsBook() throws Exception {
        Session admin = login(adminLogin);
        long region = createRef(admin, "TEST Регион " + suffix, 3, false, List.of());
        assertThat(send(admin, post(BASE + "/" + region + "/rows"), Map.of("code", "R1", "name", "TEST регион 1"))
                        .getStatus())
                .isEqualTo(201);
        long bank = createRef(
                admin,
                "TEST Банк " + suffix,
                5,
                true,
                List.of(column("Регион", "ref", region, null), column("Открыт", "date", null, null)));
        var card = sendGet(admin, BASE + "/" + bank);
        Number regionCol = read(card, "$.columns[0].id");
        Number openedCol = read(card, "$.columns[1].id");

        byte[] file = workbook(
                List.of("Код банка", "Банк", "Регион", "Открыт", "Город"),
                List.of(
                        List.of(14, "TEST банк А", "R1", "31.01.2026", "TEST город 1"),
                        List.of("014", "TEST банк Б", "R1", "", ""),
                        List.of("", "TEST без кода", "", "", ""),
                        List.of("123456", "TEST длинный код", "", "", ""),
                        List.of(15, "TEST банк В", "R9", "", ""),
                        List.of(16, "TEST банк Г", "", "не дата", ""),
                        List.of(17, "TEST банк Д", "", "", "TEST город 2")));

        var preview = upload(admin, BASE + "/" + bank + "/import/preview", file, Map.of());
        assertThat(preview.getStatus()).as(preview.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(preview, "$.sheets")).containsExactly("TEST лист", "TEST второй");
        assertThat((String) read(preview, "$.sheet")).isEqualTo("TEST лист");
        assertThat((Integer) read(preview, "$.headerRow")).isEqualTo(2);
        assertThat((Integer) read(preview, "$.rowCount")).isEqualTo(7);
        assertThat((List<String>) read(preview, "$.columns[*].name"))
                .containsExactly("Код банка", "Банк", "Регион", "Открыт", "Город");
        assertThat((String) read(preview, "$.columns[0].samples[0]")).isEqualTo("14");

        Map<String, String> mapping = new LinkedHashMap<>();
        mapping.put("sheet", "TEST лист");
        mapping.put("codeColumn", "0");
        mapping.put("nameColumn", "1");
        mapping.put("columns", regionCol + ":2," + openedCol + ":3");
        mapping.put("newColumns", "4");
        var done = upload(admin, BASE + "/" + bank + "/import", file, mapping);
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(done, "$.added")).isEqualTo(2);
        assertThat((Integer) read(done, "$.refusedCount")).isEqualTo(5);
        assertThat((List<Integer>) read(done, "$.refused[*].rowNo")).containsExactly(4, 5, 6, 7, 8);
        assertThat((List<String>) read(done, "$.refused[*].reasons[0].messageKey"))
                .containsExactly(
                        "error.sbp.row_code_taken",
                        "error.sbp.row_code_required",
                        "error.sbp.row_code_too_long",
                        "error.sbp.val_ref_missing",
                        "error.sbp.val_not_date");
        assertThat((String) read(done, "$.refused[0].reasons[0].params.code")).isEqualTo("00014");
        assertThat((Integer) read(done, "$.ref.rowCount")).isEqualTo(2);
        assertThat((List<String>) read(done, "$.ref.columns[*].name")).containsExactly("Регион", "Открыт", "Город");
        Number cityCol = read(done, "$.ref.columns[2].id");

        var rows = sendGet(admin, BASE + "/" + bank + "/rows");
        assertThat((List<String>) read(rows, "$.items[*].code")).containsExactlyInAnyOrder("00014", "00017");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '00014')].vals['" + openedCol + "']"))
                .containsExactly("2026-01-31");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '00014')].labels['" + regionCol + "']"))
                .containsExactly("TEST регион 1");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '00017')].vals['" + cityCol + "']"))
                .containsExactly("TEST город 2");

        var again = upload(admin, BASE + "/" + bank + "/import", file, Map.of("codeColumn", "0", "nameColumn", "1"));
        assertThat((Integer) read(again, "$.added"))
                .as("the same sheet twice adds only what was refused for a value")
                .isEqualTo(2);
        assertThat((Integer) read(again, "$.refusedCount")).isEqualTo(5);
    }

    @Test
    @DisplayName(
            "лист Excel без колонки «Название»: строка принята, если у неё заполнена ссылка или суффикс; её подпись в списке — название строки по ссылке плюс свой суффикс")
    void sheetWithoutNames() throws Exception {
        Session admin = login(adminLogin);
        long place = createRef(admin, "TEST Топоним " + suffix, 3, true, List.of());
        byte[] placeFile =
                workbook(List.of("Код", "Название"), List.of(List.of(1, "TEST Андижон"), List.of(2, "TEST Асака")));
        var places =
                upload(admin, BASE + "/" + place + "/import", placeFile, Map.of("codeColumn", "0", "nameColumn", "1"));
        assertThat((Integer) read(places, "$.added"))
                .as(places.getContentAsString())
                .isEqualTo(2);

        long region = createRef(
                admin,
                "TEST Вилоят " + suffix,
                4,
                false,
                List.of(column("Суффикс", "text", null, null), column("Топоним (код)", "ref", place, null)));
        var card = sendGet(admin, BASE + "/" + region);
        Number suffixCol = read(card, "$.columns[0].id");
        Number placeCol = read(card, "$.columns[1].id");
        byte[] regionFile = workbook(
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
        var done = upload(admin, BASE + "/" + region + "/import", regionFile, mapping);
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(done, "$.added")).isEqualTo(3);
        assertThat((List<Integer>) read(done, "$.refused[*].rowNo")).containsExactly(6, 7);
        assertThat((List<String>) read(done, "$.refused[*].reasons[0].messageKey"))
                .as("no name, no link and no suffix — refused; a link to no row — refused")
                .containsExactly("error.sbp.row_name_required", "error.sbp.val_ref_missing");

        var rows = sendGet(admin, BASE + "/" + region + "/rows");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1703')].name"))
                .containsExactly("");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1703')].label"))
                .containsExactly("TEST Андижон вилояти");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1703')].labels['" + placeCol + "']"))
                .containsExactly("TEST Андижон");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1730')].label"))
                .as("a link alone names the row")
                .containsExactly("TEST Асака");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1799')].label"))
                .as("a suffix alone names the row")
                .containsExactly("Вилояти");

        var byHand = send(
                admin,
                post(BASE + "/" + region + "/rows"),
                Map.of("code", "1726", "name", "", "vals", Map.of(String.valueOf(placeCol), "001")));
        assertThat(byHand.getStatus()).as(byHand.getContentAsString()).isEqualTo(201);
        assertThat((String) read(byHand, "$.label")).isEqualTo("TEST Андижон");
        var bare = send(admin, post(BASE + "/" + region + "/rows"), Map.of("code", "1727", "name", ""));
        assertThat(bare.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(bare, "$.errors[*].messageKey")).contains("error.sbp.row_name_required");
    }

    @Test
    @DisplayName(
            "лист Excel без колонки «Код»: код строки программа ставит сама — следующий порядковый номер; отклонённая строка номера не занимает")
    void sheetWithoutCodes() throws Exception {
        Session admin = login(adminLogin);
        long place = createRef(admin, "TEST Топоним " + suffix, 3, true, List.of());
        byte[] named =
                workbook(List.of("Код", "Название"), List.of(List.of(7, "TEST Андижон"), List.of("A1", "TEST Асака")));
        upload(admin, BASE + "/" + place + "/import", named, Map.of("codeColumn", "0", "nameColumn", "1"));
        byte[] unnumbered = workbook(
                List.of("Название", "Заметка"),
                List.of(
                        List.of("TEST Наманган", ""),
                        List.of("", "TEST строка без названия"),
                        List.of("TEST Фарғона", "")));
        var more = upload(admin, BASE + "/" + place + "/import", unnumbered, Map.of("nameColumn", "0"));
        assertThat(more.getStatus()).as(more.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(more, "$.added")).isEqualTo(2);
        assertThat((List<String>) read(more, "$.refused[*].reasons[0].messageKey"))
                .containsExactly("error.sbp.row_name_required");
        var placeRows = sendGet(admin, BASE + "/" + place + "/rows");
        assertThat((List<String>) read(placeRows, "$.items[*].code"))
                .as("after the largest number 007, padded as the book says; the refused row took no number")
                .containsExactlyInAnyOrder("007", "0A1", "008", "009");
        assertThat((List<String>) read(placeRows, "$.items[?(@.code == '009')].name"))
                .containsExactly("TEST Фарғона");

        long district = createRef(
                admin,
                "TEST Туман " + suffix,
                7,
                false,
                List.of(column("Суффикс", "text", null, null), column("Топоним (код)", "ref", place, null)));
        var card = sendGet(admin, BASE + "/" + district);
        Number suffixCol = read(card, "$.columns[0].id");
        Number placeCol = read(card, "$.columns[1].id");
        byte[] file = workbook(
                List.of("Суффикс", "Топоним (код)"), List.of(List.of("тумани", "007"), List.of("шаҳри", "008")));
        Map<String, String> mapping = Map.of("columns", suffixCol + ":0," + placeCol + ":1");
        var first = upload(admin, BASE + "/" + district + "/import", file, mapping);
        assertThat(first.getStatus()).as(first.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(first, "$.added")).isEqualTo(2);
        var rows = sendGet(admin, BASE + "/" + district + "/rows");
        assertThat((List<String>) read(rows, "$.items[*].code"))
                .as("an empty book is numbered from 1")
                .containsExactlyInAnyOrder("1", "2");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1')].label")).containsExactly("TEST Андижон тумани");

        var again = upload(admin, BASE + "/" + district + "/import", file, mapping);
        assertThat((Integer) read(again, "$.added"))
                .as("the same sheet twice: the rows differ from the loaded ones by the code alone")
                .isEqualTo(0);
        assertThat((List<String>) read(again, "$.refused[*].reasons[0].messageKey"))
                .containsExactly("error.sbp.row_twin", "error.sbp.row_twin");
        byte[] next = workbook(List.of("Суффикс", "Топоним (код)"), List.of(List.of("тумани", "009")));
        upload(admin, BASE + "/" + district + "/import", next, mapping);
        assertThat((List<String>) read(sendGet(admin, BASE + "/" + district + "/rows"), "$.items[*].code"))
                .containsExactlyInAnyOrder("1", "2", "3");
    }

    @Test
    @DisplayName("лист Excel: не тот файл, нет листа, неверное назначение колонок, чужой пользователь — отказ целиком")
    void sheetRefusedWhole() throws Exception {
        Session admin = login(adminLogin);
        long bank =
                createRef(admin, "TEST Банк " + suffix, 5, true, List.of(column("Город", "text", null, Boolean.TRUE)));
        String url = BASE + "/" + bank + "/import";
        byte[] file = workbook(List.of("Код", "Название"), List.of(List.of(1, "TEST банк")));
        Map<String, String> codeAndName = Map.of("codeColumn", "0", "nameColumn", "1");

        assertRefused(
                upload(admin, url, "TEST not a workbook".getBytes(StandardCharsets.UTF_8), codeAndName),
                "error.sbp.import_unreadable");
        assertRefused(upload(admin, url, new byte[0], codeAndName), "error.sbp.import_file_required");
        Map<String, String> noSheet = new LinkedHashMap<>(codeAndName);
        noSheet.put("sheet", "TEST нет такого");
        assertRefused(upload(admin, url, file, noSheet), "error.sbp.import_sheet_missing");
        assertRefused(
                upload(admin, url, file, Map.of("codeColumn", "0", "nameColumn", "0")),
                "error.sbp.import_mapping_invalid");
        assertRefused(
                upload(admin, url, file, Map.of("codeColumn", "0", "nameColumn", "7")),
                "error.sbp.import_mapping_invalid");
        assertRefused(
                upload(admin, url, file, Map.of("codeColumn", "x", "nameColumn", "1")),
                "error.sbp.import_mapping_invalid");
        assertRefused(upload(admin, url, file, Map.of("codeColumn", "0")), "error.sbp.import_required_unmapped");
        assertRefused(upload(admin, url, file, codeAndName), "error.sbp.import_required_unmapped");
        Map<String, String> emptySheet = new LinkedHashMap<>(codeAndName);
        emptySheet.put("sheet", "TEST второй");
        assertRefused(upload(admin, url, file, emptySheet), "error.sbp.import_no_rows");

        Session reader = login(readerLogin);
        assertThat(upload(reader, url, file, codeAndName).getStatus()).isEqualTo(403);
        assertThat(upload(reader, url + "/preview", file, Map.of()).getStatus()).isEqualTo(403);
        assertThat((Integer) read(sendGet(admin, BASE + "/" + bank), "$.rowCount"))
                .isZero();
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

    @Test
    @DisplayName(
            "ссылка строки на саму себя названия не даёт: строка без своего названия с такой ссылкой не принимается, а со ссылкой на другую строку — принимается")
    void linkToItselfNamesNoRow() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Звено " + suffix;
        long unit = createRef(admin, name, 4, false, List.of());
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", name);
        book.put("descr", "TEST");
        book.put("codeLen", 4);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("lockVersion", read(sendGet(admin, BASE + "/" + unit), "$.lockVersion"));
        book.put("columns", List.of(column("Верхнее звено", "ref", unit, null)));
        var changed = send(admin, put(BASE + "/" + unit), book);
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        String up = String.valueOf((Number) read(changed, "$.columns[0].id"));
        String rows = BASE + "/" + unit + "/rows";
        var head = send(admin, post(rows), Map.of("code", "1", "name", "TEST верхнее звено"));
        assertThat(head.getStatus()).as(head.getContentAsString()).isEqualTo(201);

        var itself = send(admin, post(rows), Map.of("code", "2", "name", "", "vals", Map.of(up, "2")));
        assertThat(itself.getStatus()).as(itself.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(itself, "$.errors[*].messageKey")).contains("error.sbp.row_name_required");

        var other = send(admin, post(rows), Map.of("code", "3", "name", "", "vals", Map.of(up, "1")));
        assertThat(other.getStatus()).as(other.getContentAsString()).isEqualTo(201);
        assertThat((String) read(other, "$.label"))
                .as("the row goes by the name of the row its link points at")
                .isEqualTo("TEST верхнее звено");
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

    private static void assertInvalid(MockHttpServletResponse response, String fieldKey) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat((String) read(response, "$.messageKey")).isEqualTo("error.sbp.role_invalid");
        assertThat((List<String>) read(response, "$.errors[*].messageKey")).contains(fieldKey);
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
