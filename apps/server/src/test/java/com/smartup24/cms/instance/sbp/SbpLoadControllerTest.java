package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.smartup24.cms.instance.config.idempotency.IdempotencyFilter;
import com.smartup24.cms.instance.kauth.api.KauthPref;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.mf.service.MfFileService;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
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
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/** HTTP check of the first steps of a data load: the file, the sheet, the header. Only TEST data. */
class SbpLoadControllerTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/loads";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MAIN = "TEST свод";
    private static final String NUMBERS = "TEST числа";
    private static final String EMPTY = "TEST пустой";

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private MdUserService users;

    @Autowired
    private MfFileService files;

    @Autowired
    private JdbcClient jdbc;

    private MockMvc mvc;
    private String adminLogin;
    private String readerLogin;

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
        String suffix = UUID.randomUUID().toString().substring(0, 8).toLowerCase(Locale.ROOT);
        adminLogin = "sbp-load-admin-" + suffix;
        readerLogin = "sbp-load-reader-" + suffix;
        createUser(adminLogin, "chief_admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName("файл принят: первый лист выбран, шапка в две строки с объединениями найдена, колонки названы")
    void fileSheetHeader() throws Exception {
        Session admin = login(adminLogin);
        byte[] file = workbook();

        var created = upload(admin, "TEST свод.xlsx", file);
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        long id = ((Number) read(created, "$.id")).longValue();
        assertThat((String) read(created, "$.status")).isEqualTo("draft");
        assertThat((String) read(created, "$.fileName")).isEqualTo("TEST свод.xlsx");
        assertThat((List<String>) read(created, "$.sheets")).containsExactly(MAIN, NUMBERS, EMPTY);
        assertThat((String) read(created, "$.sheet")).isEqualTo(MAIN);
        assertThat((String) read(created, "$.sheetView.header.firstCell")).isEqualTo("A3");
        assertThat((Integer) read(created, "$.sheetView.header.lastRow")).isEqualTo(4);
        assertThat((String) read(created, "$.sheetView.guess.firstCell")).isEqualTo("A3");
        assertThat((Integer) read(created, "$.sheetView.lastRow")).isEqualTo(7);
        assertThat((Integer) read(created, "$.sheetView.dataRows")).isEqualTo(3);
        assertThat((List<String>) read(created, "$.sheetView.columns[*].name"))
                .containsExactly("Т/р", "Филиал", "План / сони", "План / суммаси", "Сана", "");
        assertThat((List<String>) read(created, "$.sheetView.columns[*].letters"))
                .containsExactly("A", "B", "C", "D", "E", "G");
        assertThat((List<String>) read(created, "$.sheetView.columns[1].examples"))
                .containsExactly("TEST филиал 1", "TEST филиал 2");
        assertThat((List<String>) read(created, "$.sheetView.columns[4].examples"))
                .as("a date cell is shown as a day")
                .containsExactly("01.05.2026");
        assertThat((Integer) read(created, "$.sheetView.columns[5].filled")).isEqualTo(1);
        assertThat((List<String>) read(created, "$.sheetView.grid.rows[*].kind"))
                .containsExactly("skip", "skip", "header", "header", "data", "data", "data");
        assertThat((String) read(created, "$.sheetView.grid.rows[3].cells[0]"))
                .as("a merged cell shows its text in its whole area")
                .isEqualTo("Т/р");
        assertThat((Integer) read(created, "$.sheetView.grid.moreRows")).isZero();

        var again = sendGet(admin, BASE + "/" + id);
        assertThat((String) read(again, "$.sheetView.header.firstCell")).isEqualTo("A3");
        assertThat((List<String>) read(again, "$.sheetView.columns[*].name")).hasSize(6);
        var list = sendGet(admin, BASE);
        assertThat((List<Integer>) read(list, "$.items[*].id")).contains((int) id);
        assertThat((List<String>) read(list, "$.items[?(@.id == " + id + ")].sheet"))
                .containsExactly(MAIN);
    }

    @Test
    @DisplayName("исходный файл лежит в хранилище как пришёл")
    void fileIsKeptAsItCame() throws Exception {
        Session admin = login(adminLogin);
        byte[] file = workbook();
        long id = ((Number) read(upload(admin, "TEST.xlsx", file), "$.id")).longValue();
        send(admin, put(BASE + "/" + id + "/header"), Map.of("firstCell", "B3", "lastRow", 3));

        UUID fileId = jdbc.sql("select file_id from sbp_loads where id = :id")
                .param("id", id)
                .query(UUID.class)
                .single();
        String sha = jdbc.sql("select file_sha256 from sbp_loads where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        assertThat(sha).isEqualToIgnoringCase(expected);
        try (var stored = files.downloadFile(fileId)) {
            assertThat(stored.inputStream().readAllBytes()).isEqualTo(file);
        }
    }

    @Test
    @DisplayName("лист: другой лист, пустой лист — отказ с причиной, лист без слов — шапка не найдена")
    void sheets() throws Exception {
        Session admin = login(adminLogin);
        long id = ((Number) read(upload(admin, "TEST.xlsx", workbook()), "$.id")).longValue();
        String sheetUrl = BASE + "/" + id + "/sheet";

        assertRefused(send(admin, put(sheetUrl), Map.of("sheet", EMPTY)), "error.sbp.load_sheet_empty");
        assertRefused(send(admin, put(sheetUrl), Map.of("sheet", "TEST нет такого")), "error.sbp.load_sheet_missing");
        assertThat((String) read(sendGet(admin, BASE + "/" + id), "$.sheet"))
                .as("a refused sheet changes nothing")
                .isEqualTo(MAIN);

        var numbers = send(admin, put(sheetUrl), Map.of("sheet", NUMBERS));
        assertThat(numbers.getStatus()).as(numbers.getContentAsString()).isEqualTo(200);
        assertThat((String) read(numbers, "$.sheet")).isEqualTo(NUMBERS);
        assertThat((Map<String, Object>) read(numbers, "$.sheetView"))
                .as("no header is set and the program finds none")
                .doesNotContainKeys("header", "guess");
        assertThat((List<?>) read(numbers, "$.sheetView.columns")).isEmpty();
        assertThat((List<String>) read(numbers, "$.sheetView.grid.rows[*].kind")).containsExactly("data", "data");
        // A person may still say the first row is the header: numbers are names then (years, months).
        var byHand = send(admin, put(BASE + "/" + id + "/header"), Map.of("firstCell", "A1", "lastRow", 1));
        assertThat(byHand.getStatus()).as(byHand.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(byHand, "$.sheetView.columns[*].name")).containsExactly("1", "2");
        assertThat((Integer) read(byHand, "$.sheetView.dataRows")).isEqualTo(1);
    }

    @Test
    @DisplayName("шапку поправили руками: колонки пересчитаны; неверное место шапки — отказ с причиной")
    void headerByHand() throws Exception {
        Session admin = login(adminLogin);
        long id = ((Number) read(upload(admin, "TEST.xlsx", workbook()), "$.id")).longValue();
        String url = BASE + "/" + id + "/header";

        assertRefused(send(admin, put(url), Map.of("firstCell", "3B", "lastRow", 4)), "error.sbp.load_header_cell_invalid");
        assertRefused(send(admin, put(url), Map.of("firstCell", "", "lastRow", 4)), "error.sbp.load_header_cell_invalid");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A3", "lastRow", 2)), "error.sbp.load_header_last_row_invalid");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A3")), "error.sbp.load_header_last_row_invalid");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A3", "lastRow", 30)), "error.sbp.load_header_too_tall");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A600", "lastRow", 600)), "error.sbp.load_header_too_low");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A9", "lastRow", 9)), "error.sbp.load_header_outside");
        assertRefused(send(admin, put(url), Map.of("firstCell", "Z3", "lastRow", 4)), "error.sbp.load_header_outside");
        assertRefused(send(admin, put(url), Map.of("firstCell", "F1", "lastRow", 1)), "error.sbp.load_header_no_names");
        assertThat((String) read(sendGet(admin, BASE + "/" + id), "$.sheetView.header.firstCell"))
                .as("a refused header changes nothing")
                .isEqualTo("A3");

        // The first cell typed with a Cyrillic letter that looks like the Latin one, in lower case.
        var moved = send(admin, put(url), Map.of("firstCell", " в4 ", "lastRow", 4));
        assertThat(moved.getStatus()).as(moved.getContentAsString()).isEqualTo(200);
        assertThat((String) read(moved, "$.sheetView.header.firstCell")).isEqualTo("B4");
        assertThat((String) read(moved, "$.sheetView.guess.firstCell")).isEqualTo("A3");
        assertThat((List<String>) read(moved, "$.sheetView.columns[*].letters"))
                .containsExactly("B", "C", "D", "E", "G");
        assertThat((List<String>) read(moved, "$.sheetView.columns[*].name"))
                .as("the text of a merged cell holds for its whole area")
                .containsExactly("Филиал", "сони", "суммаси", "Сана", "");
        assertThat((String) read(sendGet(admin, BASE + "/" + id), "$.sheetView.header.firstCell"))
                .isEqualTo("B4");
    }

    @Test
    @DisplayName("файл не принят: не выбран, не xlsx, не читается — отказ с причиной, черновика нет")
    void fileRefused() throws Exception {
        Session admin = login(adminLogin);
        long before = count();

        assertRefused(upload(admin, "TEST.xlsx", new byte[0]), "error.sbp.load_file_required");
        assertRefused(upload(admin, "TEST.xls", workbook()), "error.sbp.load_not_xlsx");
        assertRefused(
                upload(admin, "TEST.xlsx", "TEST not a workbook".getBytes(StandardCharsets.UTF_8)),
                "error.sbp.load_unreadable");
        assertThat(count()).isEqualTo(before);
    }

    @Test
    @DisplayName("права: без права правки — только просмотр; удаление черновика")
    void rightsAndDelete() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);
        long id = ((Number) read(upload(admin, "TEST.xlsx", workbook()), "$.id")).longValue();

        assertThat(upload(reader, "TEST.xlsx", workbook()).getStatus()).isEqualTo(403);
        assertThat(send(reader, put(BASE + "/" + id + "/sheet"), Map.of("sheet", NUMBERS)).getStatus())
                .isEqualTo(403);
        assertThat(send(reader, put(BASE + "/" + id + "/header"), Map.of("firstCell", "A3", "lastRow", 3))
                        .getStatus())
                .isEqualTo(403);
        assertThat(send(reader, delete(BASE + "/" + id), null).getStatus()).isEqualTo(403);
        assertThat((String) read(sendGet(reader, BASE + "/" + id), "$.sheet")).isEqualTo(MAIN);
        sendGet(reader, BASE);

        assertThat(send(admin, delete(BASE + "/" + id), null).getStatus()).isEqualTo(204);
        var gone = mvc.perform(get(BASE + "/" + id).cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat(gone.getStatus()).isEqualTo(404);
        assertThat((String) read(gone, "$.messageKey")).isEqualTo("error.sbp.load_not_found");
    }

    // --- helpers

    /**
     * Three sheets. "TEST свод": a title, a date stamp, a header of two rows with merged cells (A3:A4, B3:B4,
     * C3:D3, E3:E4), three rows of data, and a stray value in column G without a name. "TEST числа": numbers only.
     * "TEST пустой": nothing.
     */
    private static byte[] workbook() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = new Workbook(out, "sbp-test", "1.0");
        Worksheet main = book.newWorksheet(MAIN);
        main.value(0, 0, "TEST свод за месяц");
        main.value(1, 4, "01.05.2026 ҳолатига");
        main.value(2, 0, "Т/р");
        main.value(2, 1, "Филиал");
        main.value(2, 2, "План");
        main.value(2, 4, "Сана");
        main.value(3, 2, "сони");
        main.value(3, 3, "суммаси");
        main.range(2, 0, 3, 0).merge();
        main.range(2, 1, 3, 1).merge();
        main.range(2, 2, 2, 3).merge();
        main.range(2, 4, 3, 4).merge();
        for (int row = 0; row < 3; row++) {
            main.value(4 + row, 0, row + 1);
            main.value(4 + row, 1, "TEST филиал " + (row == 2 ? 1 : row + 1));
            main.value(4 + row, 2, 10 * (row + 1));
            main.value(4 + row, 3, 1000.5 * (row + 1));
            main.value(4 + row, 4, java.time.LocalDate.of(2026, 5, 1));
            main.style(4 + row, 4).format("dd.MM.yyyy").set();
        }
        main.value(5, 6, "TEST хвост");
        Worksheet numbers = book.newWorksheet(NUMBERS);
        numbers.value(0, 0, 1);
        numbers.value(0, 1, 2);
        numbers.value(1, 0, 3);
        numbers.value(1, 1, 4);
        book.newWorksheet(EMPTY);
        book.finish();
        return out.toByteArray();
    }

    private long count() {
        return jdbc.sql("select count(*) from sbp_loads").query(Long.class).single();
    }

    private MockHttpServletResponse upload(Session s, String name, byte[] file) throws Exception {
        var request = multipart(BASE).file(new MockMultipartFile("file", name, XLSX, file));
        request.cookie(s.session(), s.csrf()).header("X-XSRF-TOKEN", s.csrf().getValue());
        var response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isNotEqualTo(500);
        return response;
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
