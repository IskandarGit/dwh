package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.smartup24.cms.instance.config.idempotency.IdempotencyFilter;
import com.smartup24.cms.instance.kauth.api.KauthPref;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/** HTTP check of the reference book API {@code /api/v1/sbp/refs}: only TEST data. */
class SbpRefControllerTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/refs";
    private static final String PASSWORD = "StrongPassword2026!";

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
        suffix = rnd();
        adminLogin = "sbp-admin-" + suffix;
        readerLogin = "sbp-reader-" + suffix;
        createUser(adminLogin, "chief_admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName("«Банк» и «Филиал» со ссылкой: код добивается нулями, двойник кода и двойник строки отклоняются")
    void bankAndBranchScenario() throws Exception {
        Session admin = login(adminLogin);
        long bank = createRef(admin, refBody("TEST Банк " + suffix, 5, true, List.of()));
        long branch = createRef(
                admin,
                refBody(
                        "TEST Филиал " + suffix,
                        10,
                        false,
                        List.of(column("Банк", "ref", bank), textColumn("Город", 50))));
        var branchCard = sendGet(admin, BASE + "/" + branch, 200);
        String bankCol = String.valueOf((Object) read(branchCard, "$.columns[0].id"));
        String cityCol = String.valueOf((Object) read(branchCard, "$.columns[1].id"));

        var row = send(admin, post(BASE + "/" + bank + "/rows"), rowBody("14", "TEST банк А", Map.of()));
        assertThat(row.getStatus()).isEqualTo(201);
        assertThat((String) read(row, "$.code")).isEqualTo("00014");
        assertThat(row.getHeader("Location")).endsWith("/rows/" + read(row, "$.id"));

        var sameCode = send(admin, post(BASE + "/" + bank + "/rows"), rowBody("014", "TEST банк Б", Map.of()));
        assertInvalid(sameCode, "error.sbp.row_invalid", "error.sbp.row_code_taken");
        assertThat((String) read(sameCode, "$.errors[0].message")).isEqualTo("Код «00014» уже есть в справочнике");

        var linked = send(
                admin,
                post(BASE + "/" + branch + "/rows"),
                rowBody("F1", "TEST филиал 1", Map.of(bankCol, "00014", cityCol, "TEST город")));
        assertThat(linked.getStatus()).isEqualTo(201);
        assertThat((String) read(linked, "$.labels['" + bankCol + "']")).isEqualTo("TEST банк А");

        var noSuchBank = send(
                admin, post(BASE + "/" + branch + "/rows"), rowBody("F2", "TEST филиал 2", Map.of(bankCol, "99999")));
        assertInvalid(noSuchBank, "error.sbp.row_invalid", "error.sbp.val_ref_missing");

        var twin = send(
                admin,
                post(BASE + "/" + branch + "/rows"),
                rowBody("F3", " TEST филиал 1 ", Map.of(bankCol, "00014", cityCol, "TEST город")));
        assertInvalid(twin, "error.sbp.row_invalid", "error.sbp.row_twin");

        var otherCity = send(
                admin,
                post(BASE + "/" + branch + "/rows"),
                rowBody("F3", "TEST филиал 1", Map.of(bankCol, "00014", cityCol, "TEST город 2")));
        assertThat(otherCity.getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("второй пользователь видит справочники и строки, но не меняет их")
    void secondUserSeesButDoesNotChange() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Банк " + suffix;
        long bank = createRef(admin, refBody(name, 5, true, List.of()));
        assertThat(send(admin, post(BASE + "/" + bank + "/rows"), rowBody("1", "TEST банк А", Map.of()))
                        .getStatus())
                .isEqualTo(201);

        Session reader = login(readerLogin);
        List<String> names = read(sendGet(reader, BASE, 200), "$.items[*].name");
        assertThat(names).contains(name);
        var rows = sendGet(reader, BASE + "/" + bank + "/rows", 200);
        assertThat((List<String>) read(rows, "$.items[*].code")).containsExactly("00001");
        assertThat((Integer) read(rows, "$.totalEstimated")).isEqualTo(1);

        assertThat(send(reader, post(BASE), refBody("TEST чужой " + suffix, 5, false, List.of()))
                        .getStatus())
                .isEqualTo(403);
        assertThat(send(reader, post(BASE + "/" + bank + "/rows"), rowBody("2", "TEST", Map.of()))
                        .getStatus())
                .isEqualTo(403);
        assertThat(send(reader, post(BASE + "/" + bank + "/archive"), null).getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get(BASE)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("версия записи: строку меняют от её версии — без неё 428, с устаревшей 409 и строка прежняя")
    void rowNamesItsRevision() throws Exception {
        Session admin = login(adminLogin);
        long ref = createRef(admin, refBody("TEST Версии строк " + suffix, 5, false, List.of()));
        var created = send(admin, post(BASE + "/" + ref + "/rows"), rowBody("A", "TEST первая", Map.of()));
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        Number rowId = read(created, "$.id");
        long revision = ((Number) read(created, "$.revision")).longValue();
        String url = BASE + "/" + ref + "/rows/" + rowId;

        assertThat(send(
                                admin,
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url),
                                rowBody("A", "TEST без версии", Map.of()))
                        .getStatus())
                .as("no revision named")
                .isEqualTo(428);
        var saved = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
                        .header("If-Match", "\"" + revision + "\""),
                rowBody("A", "TEST вторая", Map.of()));
        assertThat(saved.getStatus()).as(saved.getContentAsString()).isEqualTo(200);
        assertThat(((Number) read(saved, "$.revision")).longValue()).isGreaterThan(revision);

        var stale = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
                        .header("If-Match", "\"" + revision + "\""),
                rowBody("A", "TEST третья", Map.of()));
        assertThat(stale.getStatus()).as("the row has moved on").isEqualTo(409);
        assertThat((String) read(sendGet(admin, BASE + "/" + ref + "/rows", 200), "$.items[0].name"))
                .as("a refused change changes nothing")
                .isEqualTo("TEST вторая");
    }

    @Test
    @DisplayName("колонку не удаляют — скрывают: значения остаются и возвращаются вместе с колонкой")
    void columnIsHiddenNotDeleted() throws Exception {
        Session admin = login(adminLogin);
        long ref = createRef(admin, refBody("TEST Города " + suffix, 5, false, List.of(textColumn("Область", 50))));
        var card = sendGet(admin, BASE + "/" + ref, 200);
        Number colId = read(card, "$.columns[0].id");
        String col = String.valueOf(colId);
        assertThat(send(
                                admin,
                                post(BASE + "/" + ref + "/rows"),
                                rowBody("A", "TEST город", Map.of(col, "TEST область")))
                        .getStatus())
                .isEqualTo(201);

        Map<String, Object> hide =
                refBody("TEST Города " + suffix, 5, false, List.of(existing(colId, "Область", true)));
        hide.put("lockVersion", read(card, "$.lockVersion"));
        var hidden = send(admin, put(BASE + "/" + ref), hide);
        assertThat(hidden.getStatus()).as(hidden.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(hidden, "$.columns[0].hidden")).isTrue();
        assertThat((Boolean) read(hidden, "$.columns[0].hasData")).isTrue();

        // A row saved while the column is hidden keeps the hidden value.
        Number rowId = read(sendGet(admin, BASE + "/" + ref + "/rows", 200), "$.items[0].id");
        assertThat(send(admin, put(BASE + "/" + ref + "/rows/" + rowId), rowBody("A", "TEST город 2", Map.of()))
                        .getStatus())
                .isEqualTo(200);

        Map<String, Object> back =
                refBody("TEST Города " + suffix, 5, false, List.of(existing(colId, "Область", false)));
        back.put("lockVersion", read(hidden, "$.lockVersion"));
        var shown = send(admin, put(BASE + "/" + ref), back);
        assertThat(shown.getStatus()).as(shown.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(shown, "$.columns[0].hidden")).isFalse();
        var rows = sendGet(admin, BASE + "/" + ref + "/rows", 200);
        assertThat((String) read(rows, "$.items[0].vals['" + col + "']")).isEqualTo("TEST область");

        var stale = send(admin, put(BASE + "/" + ref), back);
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat((String) read(stale, "$.messageKey")).isEqualTo("error.sbp.stale_version");
    }

    @Test
    @DisplayName("справочник не удаляют — он уходит в архив; пока на него ссылаются, в архив нельзя")
    void refGoesToArchive() throws Exception {
        Session admin = login(adminLogin);
        String bankName = "TEST Банк " + suffix;
        long bank = createRef(admin, refBody(bankName, 5, true, List.of()));
        long branch =
                createRef(admin, refBody("TEST Филиал " + suffix, 10, false, List.of(column("Банк", "ref", bank))));

        var refused = send(admin, post(BASE + "/" + bank + "/archive"), null);
        assertThat(refused.getStatus()).isEqualTo(409);
        assertThat((String) read(refused, "$.messageKey")).isEqualTo("error.sbp.ref_in_use");

        assertThat(send(admin, post(BASE + "/" + branch + "/archive"), null).getStatus())
                .isEqualTo(204);
        assertThat(send(admin, post(BASE + "/" + bank + "/archive"), null).getStatus())
                .isEqualTo(204);
        assertThat((List<String>) read(sendGet(admin, BASE, 200), "$.items[*].name"))
                .doesNotContain(bankName);
        assertThat((List<String>) read(sendGet(admin, BASE + "?archived=true", 200), "$.items[*].name"))
                .contains(bankName);
        assertThat(jdbc.sql("select count(*) from sbp_refs where id = :id")
                        .param("id", bank)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);

        var changeArchived = send(admin, post(BASE + "/" + bank + "/rows"), rowBody("1", "TEST", Map.of()));
        assertThat(changeArchived.getStatus()).isEqualTo(409);
        assertThat((String) read(changeArchived, "$.messageKey")).isEqualTo("error.sbp.ref_archived");

        // The name of an archived book is free; while a live book holds it, the archived one does not come back.
        long second = createRef(admin, refBody(bankName, 5, true, List.of()));
        assertInvalid(
                send(admin, post(BASE + "/" + bank + "/restore"), null),
                "error.sbp.ref_invalid",
                "error.sbp.ref_name_taken");
        assertThat(send(admin, post(BASE + "/" + second + "/archive"), null).getStatus())
                .isEqualTo(204);
        var restored = send(admin, post(BASE + "/" + bank + "/restore"), null);
        assertThat(restored.getStatus()).isEqualTo(200);
        assertThat((Boolean) read(restored, "$.archived")).isFalse();
    }

    @Test
    @DisplayName("ссылки: смена кода переписывает ссылки, строку со ссылками удалить нельзя")
    void linksFollowTheCode() throws Exception {
        Session admin = login(adminLogin);
        long bank = createRef(admin, refBody("TEST Банк " + suffix, 5, true, List.of()));
        long branch =
                createRef(admin, refBody("TEST Филиал " + suffix, 10, false, List.of(column("Банк", "ref", bank))));
        String bankCol = String.valueOf((Object) read(sendGet(admin, BASE + "/" + branch, 200), "$.columns[0].id"));
        var bankRow = send(admin, post(BASE + "/" + bank + "/rows"), rowBody("14", "TEST банк А", Map.of()));
        Number bankRowId = read(bankRow, "$.id");
        assertThat(send(admin, post(BASE + "/" + branch + "/rows"), rowBody("F1", "TEST филиал", Map.of(bankCol, "14")))
                        .getStatus())
                .as("the code of a link is the stored code, so «14» is not found")
                .isEqualTo(422);
        assertThat(send(
                                admin,
                                post(BASE + "/" + branch + "/rows"),
                                rowBody("F1", "TEST филиал", Map.of(bankCol, "00014")))
                        .getStatus())
                .isEqualTo(201);

        var inUse = send(admin, delete(BASE + "/" + bank + "/rows/" + bankRowId), null);
        assertThat(inUse.getStatus()).isEqualTo(409);
        assertThat((String) read(inUse, "$.messageKey")).isEqualTo("error.sbp.row_in_use");

        assertThat(send(admin, put(BASE + "/" + bank + "/rows/" + bankRowId), rowBody("15", "TEST банк А", Map.of()))
                        .getStatus())
                .isEqualTo(200);
        var branchRows = sendGet(admin, BASE + "/" + branch + "/rows", 200);
        assertThat((String) read(branchRows, "$.items[0].vals['" + bankCol + "']"))
                .isEqualTo("00015");
        assertThat((String) read(branchRows, "$.items[0].labels['" + bankCol + "']"))
                .isEqualTo("TEST банк А");

        Number branchRowId = read(branchRows, "$.items[0].id");
        assertThat(send(admin, delete(BASE + "/" + branch + "/rows/" + branchRowId), null)
                        .getStatus())
                .isEqualTo(204);
        assertThat(send(admin, delete(BASE + "/" + bank + "/rows/" + bankRowId), null)
                        .getStatus())
                .isEqualTo(204);
    }

    @Test
    @DisplayName("проверки структуры и значений: все причины разом, как на экране")
    void structureAndValueChecks() throws Exception {
        Session admin = login(adminLogin);
        String name = "TEST Проверки " + suffix;
        Map<String, Object> bad = refBody("", 0, false, List.of(textColumn("Код", 50), column("", "money", null)));
        bad.put("nameLen", 5000);
        var invalid = send(admin, post(BASE), bad);
        assertThat(invalid.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(invalid, "$.errors[*].messageKey"))
                .containsExactly(
                        "error.sbp.ref_name_required",
                        "error.sbp.code_len_range",
                        "error.sbp.name_len_range",
                        "error.sbp.col_name_duplicate",
                        "error.sbp.col_name_required",
                        "error.sbp.col_type_required");

        Map<String, Object> choice = column("Вид", "choice", null);
        choice.put("choices", List.of("TEST а", " TEST б "));
        Map<String, Object> required = textColumn("Примечание", 5);
        required.put("required", true);
        long ref = createRef(
                admin,
                refBody(
                        name,
                        3,
                        false,
                        List.of(
                                choice,
                                required,
                                column("Сумма", "number", null),
                                column("День", "date", null),
                                column("Да", "bool", null))));
        assertInvalid(
                send(admin, post(BASE), refBody(name, 3, false, List.of())),
                "error.sbp.ref_invalid",
                "error.sbp.ref_name_taken");

        var card = sendGet(admin, BASE + "/" + ref, 200);
        List<Number> ids = read(card, "$.columns[*].id");
        Map<String, Object> vals = new LinkedHashMap<>();
        vals.put(String.valueOf(ids.get(0)), "TEST в");
        vals.put(String.valueOf(ids.get(1)), "TEST длинное");
        vals.put(String.valueOf(ids.get(2)), "двенадцать");
        vals.put(String.valueOf(ids.get(3)), "2026-02-30");
        var badRow = send(admin, post(BASE + "/" + ref + "/rows"), rowBody("ABCD", "", vals));
        assertThat(badRow.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(badRow, "$.errors[*].messageKey"))
                .containsExactly(
                        "error.sbp.row_code_too_long",
                        "error.sbp.row_name_required",
                        "error.sbp.val_not_in_choices",
                        "error.sbp.val_too_long",
                        "error.sbp.val_not_number",
                        "error.sbp.val_not_date");

        vals.put(String.valueOf(ids.get(0)), "TEST б");
        vals.put(String.valueOf(ids.get(1)), "TEST");
        vals.put(String.valueOf(ids.get(2)), "12,5");
        vals.put(String.valueOf(ids.get(3)), "2026-02-28");
        vals.put(String.valueOf(ids.get(4)), false);
        var good = send(admin, post(BASE + "/" + ref + "/rows"), rowBody("ABC", "TEST строка", vals));
        assertThat(good.getStatus()).as(good.getContentAsString()).isEqualTo(201);
        assertThat(((Number) read(good, "$.vals['" + ids.get(2) + "']")).doubleValue())
                .isEqualTo(12.5);
        assertThat((Boolean) read(good, "$.vals['" + ids.get(4) + "']")).isFalse();
        assertInvalid(
                send(admin, post(BASE + "/" + ref + "/rows"), rowBody("AB", "TEST 2", Map.of())),
                "error.sbp.row_invalid",
                "error.sbp.val_required");

        // The code length may not go below the longest code; the kind of a column with values may not change.
        Map<String, Object> shrink = refBody(name, 2, false, List.of(existing(ids.get(2), "Сумма", false)));
        shrink.put("lockVersion", read(card, "$.lockVersion"));
        ((Map<String, Object>) ((List<Object>) shrink.get("columns")).get(0)).put("type", "date");
        var refused = send(admin, put(BASE + "/" + ref), shrink);
        assertThat(refused.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(refused, "$.errors[*].messageKey"))
                .containsExactly("error.sbp.code_len_too_short", "error.sbp.col_type_locked");
    }

    @Test
    @DisplayName("строки: поиск по коду, названию и значениям, страницы без повторов")
    void rowsSearchAndPages() throws Exception {
        Session admin = login(adminLogin);
        long ref = createRef(admin, refBody("TEST Список " + suffix, 5, true, List.of(textColumn("Город", 50))));
        String col = String.valueOf((Object) read(sendGet(admin, BASE + "/" + ref, 200), "$.columns[0].id"));
        for (int i = 1; i <= 5; i++) {
            Map<String, Object> vals = Map.of(col, i == 3 ? "TEST Самарканд" : "TEST город " + i);
            assertThat(send(
                                    admin,
                                    post(BASE + "/" + ref + "/rows"),
                                    rowBody(String.valueOf(i), "TEST строка " + i, vals))
                            .getStatus())
                    .isEqualTo(201);
        }
        String rows = BASE + "/" + ref + "/rows";
        assertThat((List<String>) read(sendGet(admin, get(rows).param("q", "самарканд"), 200), "$.items[*].code"))
                .containsExactly("00003");
        assertThat((List<String>) read(sendGet(admin, get(rows).param("q", "0004"), 200), "$.items[*].code"))
                .containsExactly("00004");

        List<String> seen = new ArrayList<>();
        String cursor = null;
        for (int guard = 0; guard < 10; guard++) {
            var request = get(rows).param("limit", "2");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            var page = sendGet(admin, request, 200);
            seen.addAll((List<String>) read(page, "$.items[*].code"));
            assertThat((Integer) read(page, "$.totalEstimated")).isEqualTo(5);
            if (!(Boolean) read(page, "$.hasMore")) {
                break;
            }
            cursor = read(page, "$.nextCursor");
        }
        assertThat(seen).containsExactly("00005", "00004", "00003", "00002", "00001");
        sendGet(admin, get(rows).param("limit", "5000"), 422);
        sendGet(admin, BASE + "/-1/rows", 404);
    }

    @Test
    @DisplayName("строка без своего названия: принимается, когда название складывается из колонки «Тип»")
    void rowNamedByItsColumns() throws Exception {
        Session admin = login(adminLogin);
        long ref = createRef(
                admin,
                refBody("TEST Офисы " + suffix, 5, false, List.of(textColumn("Тип", 50), textColumn("Город", 50))));
        List<Number> ids = read(sendGet(admin, BASE + "/" + ref, 200), "$.columns[*].id");
        String type = String.valueOf(ids.get(0));
        String city = String.valueOf(ids.get(1));
        String rows = BASE + "/" + ref + "/rows";

        assertThat(send(admin, post(rows), rowBody("1", "", Map.of(type, "TEST головной офис")))
                        .getStatus())
                .isEqualTo(201);
        // The other column gives no name: the row stays without one.
        var nameless = send(admin, post(rows), rowBody("2", "", Map.of(city, "TEST город")));
        assertThat(nameless.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(nameless, "$.errors[*].messageKey"))
                .containsExactly("error.sbp.row_name_required");
        // Two rows without a name and with the same values are twins.
        var twin = send(admin, post(rows), rowBody("3", " ", Map.of(type, "TEST головной офис")));
        assertThat(twin.getStatus()).isEqualTo(422);
        assertThat((List<String>) read(twin, "$.errors[*].messageKey")).containsExactly("error.sbp.row_twin");
    }

    private long createRef(Session s, Map<String, Object> body) throws Exception {
        var created = send(s, post(BASE), body);
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        return ((Number) read(created, "$.id")).longValue();
    }

    private static Map<String, Object> refBody(String name, int codeLen, boolean codePad, List<Object> columns) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("descr", "TEST");
        body.put("codeLen", codeLen);
        body.put("codePad", codePad);
        body.put("nameLen", 200);
        body.put("columns", columns);
        return body;
    }

    private static Map<String, Object> column(String name, String type, Long targetRefId) {
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", name);
        column.put("type", type);
        column.put("targetRefId", targetRefId);
        return column;
    }

    private static Map<String, Object> textColumn(String name, int len) {
        Map<String, Object> column = column(name, "text", null);
        column.put("textLen", len);
        return column;
    }

    private static Map<String, Object> existing(Number id, String name, boolean hidden) {
        Map<String, Object> column = textColumn(name, 50);
        column.put("id", id);
        column.put("hidden", hidden);
        return column;
    }

    private static Map<String, Object> rowBody(String code, String name, Map<String, Object> vals) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("vals", vals);
        return body;
    }

    private static void assertInvalid(MockHttpServletResponse response, String key, String fieldKey) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat((String) read(response, "$.messageKey")).isEqualTo(key);
        assertThat((List<String>) read(response, "$.errors[*].messageKey")).contains(fieldKey);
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
        var response = mvc.perform(post("/api/v1/auth/login")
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

    private MockHttpServletResponse sendGet(Session s, String url, int expectedStatus) throws Exception {
        return sendGet(s, get(url), expectedStatus);
    }

    private MockHttpServletResponse sendGet(Session s, MockHttpServletRequestBuilder request, int expectedStatus)
            throws Exception {
        var response =
                mvc.perform(request.cookie(s.session(), s.csrf())).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expectedStatus);
        return response;
    }

    private static <T> T read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), path);
    }

    private static String json(Object value) {
        return new ObjectMapper().writeValueAsString(value);
    }

    private static String rnd() {
        return UUID.randomUUID().toString().substring(0, 8).toLowerCase(Locale.ROOT);
    }
}
