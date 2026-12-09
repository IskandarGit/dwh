package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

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
import java.util.ArrayList;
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

/**
 * HTTP check of a data load: the file, the sheet, the header, the columns, the check of the rows and the loading.
 * Only TEST data.
 */
class SbpLoadControllerTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/loads";
    private static final String REFS = "/api/v1/sbp/refs";
    private static final String REPORTS = "/api/v1/sbp/reports";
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
        String expected =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        assertThat(sha).isEqualToIgnoringCase(expected);
        try (var stored = files.downloadFile(fileId)) {
            assertThat(stored.inputStream().readAllBytes()).isEqualTo(file);
        }
    }

    @Test
    @DisplayName("версия записи: правка без версии — 428, с устаревшей — 409 и ничего не меняет, с текущей — проходит")
    void changesNameTheRevision() throws Exception {
        Session admin = login(adminLogin);
        var uploaded = upload(admin, "TEST.xlsx", workbook());
        long id = ((Number) read(uploaded, "$.id")).longValue();
        long revision = ((Number) read(uploaded, "$.revision")).longValue();
        assertThat(uploaded.getHeader("ETag")).isEqualTo("\"" + revision + "\"");
        String sheetUrl = BASE + "/" + id + "/sheet";

        assertThat(send(
                                admin,
                                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(sheetUrl),
                                Map.of("sheet", NUMBERS))
                        .getStatus())
                .as("no revision named")
                .isEqualTo(428);

        var first = send(admin, plainPut(sheetUrl, revision), Map.of("sheet", NUMBERS));
        assertThat(first.getStatus()).as(first.getContentAsString()).isEqualTo(200);
        long moved = ((Number) read(first, "$.revision")).longValue();
        assertThat(moved).as("a change moves the revision on").isGreaterThan(revision);

        // The second screen still holds what it read before the first one saved.
        assertThat(send(admin, plainPut(sheetUrl, revision), Map.of("sheet", MAIN))
                        .getStatus())
                .as("a change from a revision that is no longer the load's")
                .isEqualTo(409);
        assertThat((String) read(sendGet(admin, BASE + "/" + id), "$.sheet"))
                .as("a refused change changes nothing")
                .isEqualTo(NUMBERS);

        var again = send(admin, plainPut(sheetUrl, moved), Map.of("sheet", MAIN));
        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(200);
        // The header and the columns of the sheet are changed from the revision of the load as well.
        assertThat(send(admin, plainPut(BASE + "/" + id + "/header", moved), Map.of("firstCell", "A3", "lastRow", 4))
                        .getStatus())
                .isEqualTo(409);
        assertThat(send(admin, plainPut(BASE + "/" + id + "/columns", moved), Map.of("columns", List.of()))
                        .getStatus())
                .isEqualTo(409);
        var columns = sendGet(admin, BASE + "/" + id + "/columns");
        assertThat(((Number) read(columns, "$.revision")).longValue())
                .as("every view of the load carries its revision")
                .isEqualTo(((Number) read(again, "$.revision")).longValue());
    }

    @Test
    @DisplayName(
            "версия записи: «Загрузить», сброс колонок и снятие ключа файла — без версии 428, с устаревшей 409 и ничего не меняют")
    void loadingResettingAndClearingNameTheRevision() throws Exception {
        Session admin = login(adminLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long zones = book(admin, "Зона (TEST " + suffix + ")");
        row(admin, zones, "Z1" + suffix, "TEST зона 1");
        // A header of its own: the memory of columns this load leaves does not reach the files of other tests.
        long id = ((Number) read(upload(admin, "TEST.xlsx", workbook("Мера " + suffix)), "$.id")).longValue();
        String url = BASE + "/" + id;
        var hidden =
                send(admin, put(url + "/columns"), Map.of("columns", List.of(Map.of("letters", "B", "hidden", true))));
        assertThat(hidden.getStatus()).as(hidden.getContentAsString()).isEqualTo(200);
        long seen = ((Number) read(sendGet(admin, url + "/check"), "$.revision")).longValue();

        // Another person changes the columns after the first one read the check.
        var other =
                send(admin, put(url + "/columns"), Map.of("columns", List.of(Map.of("letters", "B", "hidden", false))));
        assertThat(other.getStatus()).as(other.getContentAsString()).isEqualTo(200);
        long moved = ((Number) read(other, "$.revision")).longValue();

        assertThat(send(admin, plain("POST", url + "/load", null), null).getStatus())
                .as("loading names no revision")
                .isEqualTo(428);
        assertThat(send(admin, plain("POST", url + "/load", seen), null).getStatus())
                .as("the rows are not loaded by columns the person did not see")
                .isEqualTo(409);
        assertThat((String) read(sendGet(admin, url), "$.status")).isEqualTo("draft");

        assertThat(send(admin, plain("DELETE", url + "/columns", null), null).getStatus())
                .as("the reset names no revision")
                .isEqualTo(428);
        assertThat(send(admin, plain("DELETE", url + "/columns", seen), null).getStatus())
                .isEqualTo(409);
        assertThat((Boolean) read(sendGet(admin, url + "/columns"), "$.changed"))
                .as("a refused reset keeps what a person left in the columns")
                .isTrue();
        var reset = send(admin, plain("DELETE", url + "/columns", moved), null);
        assertThat(reset.getStatus()).as(reset.getContentAsString()).isEqualTo(200);
        assertThat(((Number) read(reset, "$.revision")).longValue())
                .as("a reset moves the revision on")
                .isGreaterThan(moved);

        var loaded = send(admin, post(url + "/load?lang=ru"), null);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        var set = send(admin, put(url + "/keys/" + zones), Map.of("code", "Z1" + suffix));
        assertThat(set.getStatus()).as(set.getContentAsString()).isEqualTo(200);
        long withKey = ((Number) read(set, "$.revision")).longValue();

        assertThat(send(admin, plain("DELETE", url + "/keys/" + zones, null), null)
                        .getStatus())
                .as("taking a key away names no revision")
                .isEqualTo(428);
        assertThat(send(admin, plain("DELETE", url + "/keys/" + zones, withKey - 1), null)
                        .getStatus())
                .isEqualTo(409);
        assertThat((List<String>) read(sendGet(admin, url + "/card"), "$.keys[*].code"))
                .as("a refused change keeps the key")
                .containsExactly("Z1" + suffix);
        var cleared = send(admin, plain("DELETE", url + "/keys/" + zones, withKey), null);
        assertThat(cleared.getStatus()).as(cleared.getContentAsString()).isEqualTo(200);
        long without = ((Number) read(cleared, "$.revision")).longValue();
        assertThat(without).as("a key taken away moves the revision on").isGreaterThan(withKey);
        // A screen that counted its report before the key was taken away does not put the key back unknowingly.
        assertThat(send(admin, plainPut(url + "/keys/" + zones, withKey), Map.of("code", "Z1" + suffix))
                        .getStatus())
                .isEqualTo(409);
        assertThat((List<Object>) read(sendGet(admin, url + "/card"), "$.keys")).isEmpty();
    }

    @Test
    @DisplayName("память колонок хранит настройку человека, но не значения файла")
    void columnMemoryKeepsNoValuesOfTheFile() throws Exception {
        Session admin = login(adminLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long id = ((Number) read(upload(admin, "TEST.xlsx", workbook("Мера " + suffix)), "$.id")).longValue();
        String url = BASE + "/" + id;
        var named = send(
                admin,
                put(url + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "C", "name", "TEST имя " + suffix))));
        assertThat(named.getStatus()).as(named.getContentAsString()).isEqualTo(200);
        assertThat(send(admin, post(url + "/load?lang=ru"), null).getStatus()).isEqualTo(201);

        String kept = jdbc.sql("select columns::text from sbp_column_memos where columns::text like :mark")
                .param("mark", "%TEST имя " + suffix + "%")
                .query(String.class)
                .single();
        Long withValues = jdbc.sql("select count(*) from sbp_column_memos memo, jsonb_array_elements(memo.columns) col"
                        + " where memo.columns::text like :mark and jsonb_array_length(col -> 'examples') > 0")
                .param("mark", "%TEST имя " + suffix + "%")
                .query(Long.class)
                .single();
        assertThat(kept).as("what a person set in the columns is remembered").contains("TEST имя " + suffix);
        assertThat(withValues)
                .as("no value of the file is kept in the memory of columns")
                .isZero();
    }

    /** A request from a revision the test names itself; null — none named. */
    private static MockHttpServletRequestBuilder plain(String method, String url, Long revision) {
        MockHttpServletRequestBuilder request = "POST".equals(method)
                ? org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                : org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url);
        return revision == null ? request : request.header("If-Match", "\"" + revision + "\"");
    }

    /** A PUT from a revision the test names itself. */
    private static MockHttpServletRequestBuilder plainPut(String url, long revision) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
                .header("If-Match", "\"" + revision + "\"");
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
        assertThat((List<String>) read(numbers, "$.sheetView.grid.rows[*].kind"))
                .containsExactly("data", "data");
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

        assertRefused(
                send(admin, put(url), Map.of("firstCell", "3B", "lastRow", 4)), "error.sbp.load_header_cell_invalid");
        assertRefused(
                send(admin, put(url), Map.of("firstCell", "", "lastRow", 4)), "error.sbp.load_header_cell_invalid");
        assertRefused(
                send(admin, put(url), Map.of("firstCell", "A3", "lastRow", 2)),
                "error.sbp.load_header_last_row_invalid");
        assertRefused(send(admin, put(url), Map.of("firstCell", "A3")), "error.sbp.load_header_last_row_invalid");
        assertRefused(
                send(admin, put(url), Map.of("firstCell", "A3", "lastRow", 30)), "error.sbp.load_header_too_tall");
        assertRefused(
                send(admin, put(url), Map.of("firstCell", "A600", "lastRow", 600)), "error.sbp.load_header_too_low");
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
        assertThat(send(reader, put(BASE + "/" + id + "/sheet"), Map.of("sheet", NUMBERS))
                        .getStatus())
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

    @Test
    @DisplayName("что в каждой колонке: догадка по шапке, значениям и справочнику, итог по числам, правки и сброс")
    void columnsOfSheet() throws Exception {
        Session admin = login(adminLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", "Филиал (TEST " + suffix + ")");
        book.put("descr", "TEST");
        book.put("codeLen", 5);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("columns", List.of());
        var made = send(admin, post(REFS), book);
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
        long bookId = ((Number) read(made, "$.id")).longValue();
        for (int row = 1; row <= 2; row++) {
            var added = send(
                    admin,
                    post(REFS + "/" + bookId + "/rows"),
                    Map.of("code", "F" + row, "name", "TEST филиал " + row, "vals", Map.of()));
            assertThat(added.getStatus()).as(added.getContentAsString()).isEqualTo(201);
        }
        long id = ((Number) read(upload(admin, "TEST свод.xlsx", workbook()), "$.id")).longValue();
        String url = BASE + "/" + id + "/columns";
        String link = "ref:" + bookId;

        var guess = sendGet(admin, url);
        assertThat((Boolean) read(guess, "$.changed")).isFalse();
        assertThat((List<String>) read(guess, "$.columns[*].letters")).containsExactly("A", "B", "C", "D", "E", "G");
        assertThat((List<String>) read(guess, "$.columns[*].role"))
                .as("text, a link by the name of the book, two numbers by the word of measure, a date")
                .containsExactly("text", link, "num", "num", "date", "text");
        assertThat((String) read(guess, "$.columns[1].by"))
                .as("the values are names of the rows of the book")
                .isEqualTo("name");
        assertThat((String) read(guess, "$.columns[1].empty"))
                .as("a link of a new file loads the rows with an empty cell until a person says otherwise")
                .isEqualTo("load");
        assertThat((Boolean) read(guess, "$.columns[1].req")).isFalse();
        assertThat((String) read(guess, "$.columns[1].fb")).isEmpty();
        assertThat((Boolean) read(guess, "$.columns[5].hidden"))
                .as("a column with no name in the header is not loaded")
                .isTrue();
        assertThat((String) read(guess, "$.columns[5].junk.code")).isEqualTo("no_name");
        assertThat((Integer) read(guess, "$.dataRows")).isEqualTo(3);
        assertThat((List<Integer>) read(guess, "$.totals[*].rowNo"))
                .as("the last row equals the sum of the two above it in both numbers")
                .containsExactly(7);
        assertThat((String) read(guess, "$.totals[0].why.kind")).isEqualTo("above");
        assertThat((Integer) read(guess, "$.totals[0].why.from")).isEqualTo(5);
        assertThat((Integer) read(guess, "$.totals[0].why.to")).isEqualTo(6);
        assertThat((List<Object>) read(guess, "$.cuts")).isEmpty();
        assertThat((Integer) read(guess, "$.empty.B")).isZero();
        assertThat((List<Integer>) read(guess, "$.books[?(@.id == " + bookId + ")].id"))
                .hasSize(1);

        var changed = send(
                admin,
                put(url),
                Map.of(
                        "columns",
                        List.of(
                                Map.of("letters", "A", "hidden", true),
                                Map.of("letters", "C", "unit", 1000),
                                Map.of("letters", "D", "name", "  TEST   сумма "),
                                Map.of("letters", "B", "by", "code", "req", false))));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(changed, "$.changed")).isTrue();
        assertThat((Boolean) read(changed, "$.columns[0].hidden")).isTrue();
        assertThat((Integer) read(changed, "$.columns[2].unit")).isEqualTo(1000);
        assertThat((String) read(changed, "$.columns[3].name")).isEqualTo("TEST сумма");
        assertThat((String) read(changed, "$.columns[3].fileName")).isEqualTo("План / суммаси");
        assertThat((String) read(changed, "$.columns[1].by")).isEqualTo("code");
        assertThat((Boolean) read(changed, "$.columns[1].req")).isFalse();
        var kept = sendGet(admin, url);
        assertThat((String) read(kept, "$.columns[3].name"))
                .as("the change is kept")
                .isEqualTo("TEST сумма");

        var skip = send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "B", "empty", "skip"))));
        assertThat(skip.getStatus()).as(skip.getContentAsString()).isEqualTo(200);
        assertThat((String) read(skip, "$.columns[1].empty")).isEqualTo("skip");
        assertThat((Boolean) read(skip, "$.columns[1].req")).isTrue();
        var spare = send(
                admin,
                put(url),
                Map.of("columns", List.of(Map.of("letters", "B", "empty", "spare", "fb", "D", "fbBy", "name"))));
        assertThat(spare.getStatus()).as(spare.getContentAsString()).isEqualTo(200);
        assertThat((String) read(spare, "$.columns[1].empty")).isEqualTo("spare");
        assertThat((String) read(spare, "$.columns[1].fb"))
                .as("any other column of the file may be the spare one: a person knows the file")
                .isEqualTo("D");
        assertThat((String) read(spare, "$.columns[1].fbBy")).isEqualTo("name");
        var load = send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "B", "empty", "load"))));
        assertThat((String) read(load, "$.columns[1].empty")).isEqualTo("load");
        assertThat((String) read(load, "$.columns[1].fb"))
                .as("the first two choices leave no spare column")
                .isEmpty();
        assertThat((Boolean) read(load, "$.columns[1].req")).isFalse();
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "B", "empty", "maybe")))),
                "error.sbp.load_column_setting_invalid");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "B", "fbBy", "kind:gone")))),
                "error.sbp.load_column_setting_invalid");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "C", "empty", "skip")))),
                "error.sbp.load_column_not_link");

        var second = send(
                admin, put(url), Map.of("columns", List.of(Map.of("letters", "A", "hidden", false, "role", link))));
        assertThat((List<Object>) read(second, "$.conflicts"))
                .as("two columns that point at one book under one name are one field: nothing to refuse")
                .isEmpty();
        assertThat((String) read(second, "$.columns[0].by"))
                .as("a new link gets its settings by the values of the file")
                .isEqualTo("code");

        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "A", "role", "ref:999999999")))),
                "error.sbp.load_column_role_invalid");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "C", "role", "calc")))),
                "error.sbp.load_column_role_invalid");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "C", "by", "code")))),
                "error.sbp.load_column_not_link");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "B", "fb", "ZZ")))),
                "error.sbp.load_column_setting_invalid");
        assertRefused(
                send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "ZZ", "hidden", true)))),
                "error.sbp.load_column_unknown");
        assertRefused(send(admin, put(url), Map.of("cut", 2)), "error.sbp.load_cut_invalid");
        assertThat(send(login(readerLogin), put(url), Map.of("cut", 1)).getStatus())
                .as("a reader does not change a load")
                .isEqualTo(403);

        var reset = send(admin, delete(url), null);
        assertThat(reset.getStatus()).as(reset.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(reset, "$.changed")).isFalse();
        assertThat((List<String>) read(reset, "$.columns[*].role"))
                .containsExactly("text", link, "num", "num", "date", "text");

        send(admin, put(url), Map.of("columns", List.of(Map.of("letters", "A", "hidden", true))));
        var moved = send(admin, put(BASE + "/" + id + "/header"), Map.of("firstCell", "B3", "lastRow", 4));
        assertThat(moved.getStatus()).as(moved.getContentAsString()).isEqualTo(200);
        var after = sendGet(admin, url);
        assertThat((Boolean) read(after, "$.changed"))
                .as("what was said of the columns was said of another header")
                .isFalse();
        assertThat((List<String>) read(after, "$.columns[*].letters")).containsExactly("B", "C", "D", "E", "G");

        assertThat(send(admin, post(REFS + "/" + bookId + "/archive"), null).getStatus())
                .as("the book of this check is put away, so that it does not take part in other guesses")
                .isLessThan(300);
    }

    // --- helpers

    /**
     * Three sheets. {@link #MAIN}: a title, a date stamp, a header of two rows with merged cells (A3:A4, B3:B4,
     * C3:D3, E3:E4), three rows of data, and a stray value in column G without a name. {@link #NUMBERS}: numbers
     * only. {@link #EMPTY}: nothing.
     */
    @Test
    @DisplayName(
            "проверка и загрузка: отклонённая строка с причиной, период, Excel, загрузка, пересчёт после правки справочника")
    void checkAndLoad() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", "Отделение (TEST " + suffix + ")");
        book.put("descr", "TEST");
        book.put("codeLen", 5);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("columns", List.of());
        var made = send(admin, post(REFS), book);
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
        long bookId = ((Number) read(made, "$.id")).longValue();
        var first = send(
                admin,
                post(REFS + "/" + bookId + "/rows"),
                Map.of("code", "F1", "name", "TEST филиал 1", "vals", Map.of()));
        assertThat(first.getStatus()).as(first.getContentAsString()).isEqualTo(201);
        long id = ((Number) read(upload(admin, "TEST свод.xlsx", workbook("План " + suffix)), "$.id")).longValue();
        String url = BASE + "/" + id;
        var asLink = send(
                admin,
                put(url + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "B", "role", "ref:" + bookId, "by", "name"))));
        assertThat(asLink.getStatus()).as(asLink.getContentAsString()).isEqualTo(200);

        var check = sendGet(admin, url + "/check?lang=ru");
        assertThat((String) read(check, "$.status")).isEqualTo("draft");
        assertThat((Integer) read(check, "$.read"))
                .as("two rows of data and the row of totals")
                .isEqualTo(3);
        assertThat((Integer) read(check, "$.loaded")).isEqualTo(1);
        assertThat((Integer) read(check, "$.rejectedCount")).isEqualTo(1);
        assertThat((List<Integer>) read(check, "$.rejected[*].rowNo")).containsExactly(6);
        assertThat((String) read(check, "$.rejected[0].why")).isEqualTo("not_found");
        assertThat((String) read(check, "$.rejected[0].col")).isEqualTo("B");
        assertThat((String) read(check, "$.rejected[0].text"))
                .as("the reason in words names the value, the book and the column")
                .contains("TEST филиал 2", "Отделение (TEST " + suffix + ")", "B «Филиал»");
        assertThat((List<String>) read(check, "$.rejected[0].keys[*].letters")).containsExactly("B");
        assertThat((List<String>) read(check, "$.links[0].missing[*].code")).containsExactly("TEST филиал 2");
        assertThat((Integer) read(check, "$.links[0].missingRows")).isEqualTo(1);
        assertThat((Integer) read(check, "$.links[0].found")).isEqualTo(1);
        assertThat((List<Integer>) read(check, "$.totals[*].rowNo")).containsExactly(7);
        assertThat((Integer) read(check, "$.totalCheck.rowNo")).isEqualTo(7);
        assertThat((Integer) read(check, "$.totalCheck.bad"))
                .as("the total of the file equals the sum of all the rows of data, loaded and not")
                .isZero();
        assertThat((List<String>) read(check, "$.totalCheck.cols[*].col")).containsExactly("C", "D");
        assertThat((List<String>) read(check, "$.period.options[*].source"))
                .as("the header names no month: the date column, then the day of loading")
                .containsExactly("E", "load");
        assertThat((String) read(check, "$.period.selected")).isEqualTo("E");

        var period = send(admin, put(url + "/period"), Map.of("source", "load"));
        assertThat(period.getStatus()).as(period.getContentAsString()).isEqualTo(200);
        assertThat((String) read(period, "$.period.selected")).isEqualTo("load");
        assertRefused(send(admin, put(url + "/period"), Map.of("source", "C")), "error.sbp.load_period_invalid");

        var excel = mvc.perform(get(url + "/rejected?lang=ru").cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat(excel.getStatus()).isEqualTo(200);
        assertThat(excel.getContentType()).isEqualTo(XLSX);
        assertThat(excel.getContentAsByteArray()).as("a zip of an xlsx file").startsWith((byte) 'P', (byte) 'K');

        assertThat(send(reader, post(url + "/load"), null).getStatus())
                .as("a reader checks but does not load")
                .isEqualTo(403);
        assertThat(sendGet(reader, url + "/check").getStatus()).isEqualTo(200);

        var loaded = send(admin, post(url + "/load?lang=ru"), null);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        assertThat((String) read(loaded, "$.status")).isEqualTo("loaded");
        assertThat((Integer) read(loaded, "$.loaded")).isEqualTo(1);
        assertThat((Integer) read(loaded, "$.rejectedCount")).isEqualTo(1);
        assertThat((String) read(loaded, "$.period.selected")).isEqualTo("load");
        assertThat(jdbc.sql("select count(*) from sbp_load_rows where load_id = :id")
                        .param("id", id)
                        .query(Long.class)
                        .single())
                .as("every row under the header is kept, the row of totals too")
                .isEqualTo(3);
        assertThat(jdbc.sql(
                                "select count(*) from sbp_loads where id = :id and file_id is null and loaded_at is not null")
                        .param("id", id)
                        .query(Long.class)
                        .single())
                .as("the file is let go once the rows are kept")
                .isEqualTo(1);

        assertRefused(send(admin, post(url + "/load"), null), "error.sbp.load_already_loaded");
        assertRefused(
                send(admin, put(url + "/columns"), Map.of("columns", List.of(Map.of("letters", "B", "role", "text")))),
                "error.sbp.load_already_loaded");
        var opened = sendGet(admin, url);
        assertThat((String) read(opened, "$.status")).isEqualTo("loaded");
        assertThat(opened.getContentAsString())
                .as("the file is gone: the sheet is no longer shown")
                .doesNotContain("sheetView");
        assertThat((List<String>) read(sendGet(admin, BASE), "$.items[?(@.id == " + id + ")].status"))
                .containsExactly("loaded");

        var second = send(
                admin,
                post(REFS + "/" + bookId + "/rows"),
                Map.of("code", "F2", "name", "TEST филиал 2", "vals", Map.of()));
        assertThat(second.getStatus()).as(second.getContentAsString()).isEqualTo(201);
        var again = sendGet(admin, url + "/check?lang=ru");
        assertThat((Integer) read(again, "$.loaded"))
                .as("the check is told anew: the code added to the book lets its row in")
                .isEqualTo(2);
        assertThat((Integer) read(again, "$.rejectedCount")).isZero();
        assertThat((List<Object>) read(again, "$.links")).isEmpty();
        assertRefused(mvcGet(admin, url + "/rejected"), "error.sbp.load_no_rejected");

        assertThat(send(admin, delete(url), null).getStatus()).isEqualTo(204);
        assertThat(jdbc.sql("select count(*) from sbp_load_rows where load_id = :id")
                        .param("id", id)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /**
     * The storage keeps one file per content, so the file of a load may belong to someone else as well: to another
     * load that is not loaded yet, or to a record of another module. Loading must neither take the file away from
     * them nor fail because the storage refuses to remove it.
     */
    @Test
    @DisplayName("загрузка: файл, который нужен ещё кому-то, остаётся в хранилище, а загрузка проходит")
    void sharedFileStaysInStorage() throws Exception {
        Session admin = login(adminLogin);
        byte[] file = workbook("План " + UUID.randomUUID().toString().substring(0, 8));
        long first = ((Number) read(upload(admin, "TEST общий 1.xlsx", file), "$.id")).longValue();
        long second = ((Number) read(upload(admin, "TEST общий 2.xlsx", file), "$.id")).longValue();
        UUID fileId = fileOf(first);
        assertThat(fileOf(second)).as("the storage keeps one file per content").isEqualTo(fileId);

        var loaded = send(admin, post(BASE + "/" + first + "/load?lang=ru"), null);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        assertThat(filesStored(fileId))
                .as("the other load still reads the file")
                .isEqualTo(1);
        var other = sendGet(admin, BASE + "/" + second);
        assertThat(other.getStatus()).as(other.getContentAsString()).isEqualTo(200);
        assertThat(other.getContentAsString())
                .as("the sheet of the other load is still shown")
                .contains("sheetView");

        String holder = "sbp_test_file_holder_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("create table " + holder + " (file_id uuid not null references mf_files (id))")
                .update();
        try {
            jdbc.sql("insert into " + holder + " (file_id) values (:file)")
                    .param("file", fileId)
                    .update();
            var kept = send(admin, post(BASE + "/" + second + "/load?lang=ru"), null);
            assertThat(kept.getStatus())
                    .as("a file the storage does not let go is not a reason to refuse the load: "
                            + kept.getContentAsString())
                    .isEqualTo(201);
            assertThat((String) read(kept, "$.status")).isEqualTo("loaded");
            assertThat(filesStored(fileId))
                    .as("the record of another module keeps its file")
                    .isEqualTo(1);
            assertThat((String) read(sendGet(admin, BASE + "/" + second + "/check?lang=ru"), "$.status"))
                    .isEqualTo("loaded");
        } finally {
            jdbc.sql("drop table if exists " + holder).update();
        }
        assertThat(send(admin, delete(BASE + "/" + first), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(BASE + "/" + second), null).getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName(
            "список и карточка: счётчики строк, пересчёт после правки справочника, «весь файл относится к» сам и руками")
    void listCountsCardAndKeys() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long branches = book(admin, "Подразделение (TEST " + suffix + ")");
        row(admin, branches, "F1", "TEST филиал 1");
        long zones = book(admin, "Зона (TEST " + suffix + ")");
        row(admin, zones, "KX" + suffix, "TEST зона первая " + suffix);
        row(admin, zones, "WWWW" + suffix, "TEST зона вторая " + suffix);

        long id = ((Number)
                        read(upload(admin, "TEST выгрузка KX" + suffix + ".xlsx", workbook("План " + suffix)), "$.id"))
                .longValue();
        String url = BASE + "/" + id;
        assertRefused(mvcGet(admin, url + "/card"), "error.sbp.load_not_loaded");
        var asLink = send(
                admin,
                put(url + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "B", "role", "ref:" + branches, "by", "name"))));
        assertThat(asLink.getStatus()).as(asLink.getContentAsString()).isEqualTo(200);
        String mine = "$.items[?(@.id == " + id + ")]";
        assertThat((List<Object>) read(sendGet(admin, BASE), mine + ".counts"))
                .as("a load whose rows are not in has no counts")
                .isEmpty();
        assertThat(send(admin, post(url + "/load?lang=ru"), null).getStatus()).isEqualTo(201);

        var list = sendGet(admin, BASE);
        assertThat((List<Integer>) read(list, mine + ".counts.read")).containsExactly(3);
        assertThat((List<Integer>) read(list, mine + ".counts.loaded")).containsExactly(1);
        assertThat((List<Integer>) read(list, mine + ".counts.rejected")).containsExactly(1);
        assertThat((List<String>) read(list, mine + ".counts.totalState")).containsExactly("ok");
        assertThat((List<Integer>) read(list, mine + ".counts.totalCols")).containsExactly(2);
        assertThat((List<String>) read(list, mine + ".periodSource")).containsExactly("E");
        assertThat((List<String>) read(list, mine + ".periodName")).containsExactly("Сана");
        assertThat((List<Integer>) read(list, mine + ".formLoads")).containsExactly(1);
        assertThat((List<String>) read(list, mine + ".loadedAt")).hasSize(1);
        assertThat((List<String>) read(list, mine + ".keys[*].code"))
                .as("the file is named after one row of a book it has no column for: the program sets no key by itself")
                .isEmpty();

        row(admin, branches, "F2", "TEST филиал 2");
        var recounted = sendGet(admin, BASE);
        assertThat((List<Integer>) read(recounted, mine + ".counts.loaded"))
                .as("a row added to the book lets its row in: the kept counts are worked out anew")
                .containsExactly(2);
        assertThat((List<Integer>) read(recounted, mine + ".counts.rejected")).containsExactly(0);
        assertThat(jdbc.sql("select loaded_rows from sbp_load_counts where load_id = :id")
                        .param("id", id)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);

        var card = sendGet(admin, url + "/card");
        assertThat((String) read(card, "$.fileName")).isEqualTo("TEST выгрузка KX" + suffix + ".xlsx");
        assertThat((String) read(card, "$.headerFirstCell")).isEqualTo("A3");
        assertThat((Integer) read(card, "$.headerLastRow")).isEqualTo(4);
        assertThat((List<String>) read(card, "$.columns[*].letters")).containsExactly("A", "B", "C", "D", "E");
        assertThat((String) read(card, "$.columns[1].bookName")).isEqualTo("Подразделение (TEST " + suffix + ")");
        assertThat((List<Integer>) read(card, "$.books[*].id")).contains((int) branches, (int) zones);
        assertThat((List<Object>) read(card, "$.keys")).isEmpty();
        assertThat((List<Integer>) read(card, "$.hints[*].bookId"))
                .as("the row that fits is offered to a person; the book the file has a column for gives no hint")
                .contains((int) zones)
                .doesNotContain((int) branches);
        var byHand = send(admin, put(url + "/keys/" + zones), Map.of("code", "KX" + suffix));
        assertThat(byHand.getStatus()).as(byHand.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(byHand, "$.keys[*].code")).containsExactly("KX" + suffix);
        assertThat((List<String>) read(byHand, "$.keys[*].name")).containsExactly("TEST зона первая " + suffix);

        var options = sendGet(admin, url + "/keys/" + zones + "/options");
        assertThat((List<String>) read(options, "$.rows[*].code")).containsExactly("KX" + suffix, "WWWW" + suffix);
        assertThat((Boolean) read(options, "$.more")).isFalse();
        assertThat(send(reader, put(url + "/keys/" + zones), Map.of("code", "WWWW" + suffix))
                        .getStatus())
                .as("a reader does not set keys")
                .isEqualTo(403);
        assertThat(sendGet(reader, url + "/card").getStatus()).isEqualTo(200);

        var cleared = send(admin, delete(url + "/keys/" + zones), null);
        assertThat(cleared.getStatus()).as(cleared.getContentAsString()).isEqualTo(200);
        assertThat((List<Object>) read(cleared, "$.keys")).isEmpty();
        assertThat((List<Integer>) read(cleared, "$.hints[*].bookId"))
                .as("a key taken away by hand is not offered again while only one row fits")
                .doesNotContain((int) zones);
        var set = send(admin, put(url + "/keys/" + zones), Map.of("code", "WWWW" + suffix));
        assertThat(set.getStatus()).as(set.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(set, "$.keys[*].code")).containsExactly("WWWW" + suffix);
        assertThat(set.getContentAsString())
                .as("a key set by hand has no place it was found in")
                .doesNotContain("\"auto\"");
        assertRefused(
                send(admin, put(url + "/keys/" + zones), Map.of("code", "NO" + suffix)),
                "error.sbp.load_key_row_missing");
        assertRefused(
                send(admin, put(url + "/keys/999999999"), Map.of("code", "WWWW" + suffix)),
                "error.sbp.load_key_book_missing");

        assertThat(send(admin, delete(url), null).getStatus()).isEqualTo(204);
        assertThat(jdbc.sql("select (select count(*) from sbp_load_keys where load_id = :id)"
                                + " + (select count(*) from sbp_load_counts where load_id = :id)")
                        .param("id", id)
                        .query(Long.class)
                        .single())
                .as("the keys and the counts go with the load")
                .isZero();
    }

    @Test
    @DisplayName("память колонок, новый период и замена: настройки переходят, старая загрузка остаётся или убирается")
    void memoNewPeriodAndReplace() throws Exception {
        Session admin = login(adminLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long zones = book(admin, "Округ (TEST " + suffix + ")");
        row(admin, zones, "QA" + suffix, "TEST округ первый " + suffix);
        row(admin, zones, "QB" + suffix, "TEST округ второй " + suffix);
        byte[] file = workbook("Показатель " + suffix);

        long first = ((Number) read(upload(admin, "TEST форма.xlsx", file), "$.id")).longValue();
        String firstUrl = BASE + "/" + first;
        var edited = send(
                admin,
                put(firstUrl + "/columns"),
                Map.of(
                        "columns",
                        List.of(
                                Map.of("letters", "C", "name", "Число планов " + suffix),
                                Map.of("letters", "D", "hidden", true))));
        assertThat(edited.getStatus()).as(edited.getContentAsString()).isEqualTo(200);
        assertThat(send(admin, put(firstUrl + "/period"), Map.of("source", "load"))
                        .getStatus())
                .isEqualTo(200);
        assertThat(send(admin, post(firstUrl + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);
        assertThat(send(admin, put(firstUrl + "/keys/" + zones), Map.of("code", "QA" + suffix))
                        .getStatus())
                .isEqualTo(200);

        long plain = ((Number) read(upload(admin, "TEST форма другая.xlsx", file), "$.id")).longValue();
        var remembered = sendGet(admin, BASE + "/" + plain + "/columns");
        assertThat((Boolean) read(remembered, "$.changed"))
                .as("nobody touched the columns of this load")
                .isFalse();
        assertThat((String) read(remembered, "$.columns[2].name"))
                .as("a file with the same header gets the columns left the last time")
                .isEqualTo("Число планов " + suffix);
        assertThat((Boolean) read(remembered, "$.columns[3].hidden")).isTrue();
        assertThat(send(admin, delete(BASE + "/" + plain), null).getStatus()).isEqualTo(204);

        assertRefused(
                uploadFor(admin, "TEST форма 2.xlsx", file, "periodOf", 999999999L), "error.sbp.load_origin_missing");
        var started = uploadFor(admin, "TEST форма 2.xlsx", file, "periodOf", first);
        assertThat(started.getStatus()).as(started.getContentAsString()).isEqualTo(201);
        long second = ((Number) read(started, "$.id")).longValue();
        assertThat((String) read(started, "$.origin.kind")).isEqualTo("period");
        assertThat((String) read(started, "$.origin.fileName")).isEqualTo("TEST форма.xlsx");
        assertRefused(
                uploadFor(admin, "TEST форма 3.xlsx", file, "replaceOf", second), "error.sbp.load_origin_missing");
        assertThat((List<String>) read(sendGet(admin, BASE), "$.items[?(@.id == " + second + ")].origin.kind"))
                .containsExactly("period");
        assertThat(send(admin, post(BASE + "/" + second + "/load?lang=ru"), null)
                        .getStatus())
                .isEqualTo(201);

        var both = sendGet(admin, BASE);
        assertThat((List<Integer>) read(both, "$.items[?(@.id == " + first + ")].formLoads"))
                .as("the old load stays: the form has two loads")
                .containsExactly(2);
        assertThat((List<Integer>) read(both, "$.items[?(@.id == " + second + ")].formLoads"))
                .containsExactly(2);
        assertThat((List<String>) read(both, "$.items[?(@.id == " + second + ")].periodSource"))
                .as("the source of the period a person chose for the old load is taken over")
                .containsExactly("load");
        assertThat((List<String>) read(both, "$.items[?(@.id == " + second + ")].keys[*].code"))
                .as("what the whole file belongs to is taken over")
                .containsExactly("QA" + suffix);

        var replacing = uploadFor(admin, "TEST форма исправленная.xlsx", file, "replaceOf", second);
        assertThat(replacing.getStatus()).as(replacing.getContentAsString()).isEqualTo(201);
        long third = ((Number) read(replacing, "$.id")).longValue();
        assertThat((String) read(replacing, "$.origin.kind")).isEqualTo("replace");
        assertThat(sendGet(admin, BASE + "/" + second).getStatus())
                .as("the load is replaced only when the new rows are in")
                .isEqualTo(200);
        assertThat(send(admin, post(BASE + "/" + third + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);
        assertThat(mvcGet(admin, BASE + "/" + second).getStatus())
                .as("the replaced load is gone")
                .isEqualTo(404);
        var after = sendGet(admin, BASE);
        assertThat((List<Integer>) read(after, "$.items[?(@.id == " + third + ")].formLoads"))
                .as("the corrected file is of the same form")
                .containsExactly(2);
        assertThat((List<String>) read(after, "$.items[?(@.id == " + third + ")].keys[*].code"))
                .containsExactly("QA" + suffix);
        assertThat(jdbc.sql("select count(distinct form_no) from sbp_loads where id in (:first, :third)")
                        .param("first", first)
                        .param("third", third)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);

        // Two files brought for one load, loaded one after the other: the second takes the place of the first.
        var one = uploadFor(admin, "TEST замена первая.xlsx", file, "replaceOf", third);
        var two = uploadFor(admin, "TEST замена вторая.xlsx", file, "replaceOf", third);
        long fourth = ((Number) read(one, "$.id")).longValue();
        long fifth = ((Number) read(two, "$.id")).longValue();
        assertThat(send(admin, post(BASE + "/" + fourth + "/load?lang=ru"), null)
                        .getStatus())
                .isEqualTo(201);
        assertThat((String) read(sendGet(admin, BASE + "/" + fifth), "$.origin.fileName"))
                .as("the second file is now brought for the load that took the place")
                .isEqualTo("TEST замена первая.xlsx");
        assertThat(send(admin, post(BASE + "/" + fifth + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);
        assertThat(mvcGet(admin, BASE + "/" + third).getStatus()).isEqualTo(404);
        assertThat(mvcGet(admin, BASE + "/" + fourth).getStatus())
                .as("the same data is not kept twice")
                .isEqualTo(404);
        assertThat((List<Integer>) read(sendGet(admin, BASE), "$.items[?(@.id == " + fifth + ")].formLoads"))
                .containsExactly(2);

        // A load two files are brought to take the place of is not removed by hand: both would be loaded next to
        // each other with the same data.
        long sixth = ((Number) read(uploadFor(admin, "TEST замена третья.xlsx", file, "replaceOf", fifth), "$.id"))
                .longValue();
        assertThat(send(admin, delete(BASE + "/" + fifth), null).getStatus())
                .as("one file brought for the load does not hold it")
                .isEqualTo(204);
        assertThat(send(admin, post(BASE + "/" + sixth + "/load?lang=ru"), null).getStatus())
                .as("the file loads as an ordinary one when its load was removed by hand")
                .isEqualTo(201);
        long seventh =
                ((Number) read(uploadFor(admin, "TEST замена 4.xlsx", file, "replaceOf", sixth), "$.id")).longValue();
        long eighth =
                ((Number) read(uploadFor(admin, "TEST замена 5.xlsx", file, "replaceOf", sixth), "$.id")).longValue();
        assertRefused(send(admin, delete(BASE + "/" + sixth), null), "error.sbp.load_many_replacing");
        assertThat(send(admin, delete(BASE + "/" + eighth), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(BASE + "/" + sixth), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(BASE + "/" + seventh), null).getStatus()).isEqualTo(204);

        assertThat(send(admin, delete(BASE + "/" + first), null).getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName(
            "один показатель под разными названиями: выбор при загрузке и у загруженного файла, память формы, отчёт складывает оба файла")
    void measureOfAnotherName() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String plan = "режа " + suffix;
        String sum = "сумма " + suffix;
        String volume = "хажм " + suffix;
        long branches = book(admin, "Бўлим (TEST " + suffix + ")");
        row(admin, branches, "F1", "TEST филиал 1");
        row(admin, branches, "F2", "TEST филиал 2");
        List<Map<String, Object>> marked = List.of(
                Map.of("letters", "B", "role", "ref:" + branches, "by", "name"),
                Map.of("letters", "C", "role", "num"),
                Map.of("letters", "D", "role", "num"));

        byte[] planFile = workbook("Кўрсаткич " + suffix, plan, volume);
        long first = ((Number) read(upload(admin, "TEST режа " + suffix + ".xlsx", planFile), "$.id")).longValue();
        String firstUrl = BASE + "/" + first;
        var firstColumns = send(admin, put(firstUrl + "/columns"), Map.of("columns", marked));
        assertThat(firstColumns.getStatus())
                .as(firstColumns.getContentAsString())
                .isEqualTo(200);
        assertThat((List<String>) read(firstColumns, "$.measures[*].header")).containsExactly(plan, volume);
        assertRefused(
                send(admin, put(firstUrl + "/measure"), Map.of("letters", "C", "measure", "")),
                "error.sbp.load_not_loaded");
        assertThat(send(admin, post(firstUrl + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);

        byte[] sumFile = workbook("Кўрсаткич " + suffix, sum, volume);
        long second = ((Number) read(upload(admin, "TEST сумма " + suffix + ".xlsx", sumFile), "$.id")).longValue();
        String secondUrl = BASE + "/" + second;
        var guessed = send(admin, put(secondUrl + "/columns"), Map.of("columns", marked));
        assertThat(guessed.getStatus()).as(guessed.getContentAsString()).isEqualTo(200);
        String line = "$.measures[?(@.letters == 'C')]";
        assertThat((List<String>) read(guessed, "$.measures[*].header")).containsExactly(sum, volume);
        assertThat((List<Boolean>) read(guessed, line + ".alone"))
                .as("no loaded file has a measure of this name, though they have measures: the screen says so")
                .containsExactly(true);
        assertThat((List<Boolean>) read(guessed, "$.measures[?(@.letters == 'D')].alone"))
                .as("the loaded file has the measure of this name")
                .containsExactly(false);
        assertThat((List<String>) read(guessed, "$.measureOptions[*].name")).contains(plan, volume, sum);

        var chosen = send(
                admin,
                put(secondUrl + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "C", "measure", "  " + plan.toUpperCase(Locale.ROOT)))));
        assertThat(chosen.getStatus()).as(chosen.getContentAsString()).isEqualTo(200);
        assertThat((String) read(chosen, "$.columns[2].measure"))
                .as("the measure is kept as the files spell it")
                .isEqualTo(plan);
        assertThat((List<String>) read(chosen, line + ".name")).containsExactly(plan);
        assertThat((List<String>) read(chosen, line + ".header")).containsExactly(sum);
        assertThat((List<Boolean>) read(chosen, line + ".alone")).containsExactly(false);
        assertRefused(
                send(
                        admin,
                        put(secondUrl + "/columns"),
                        Map.of("columns", List.of(Map.of("letters", "C", "measure", "нет такого " + suffix)))),
                "error.sbp.load_column_setting_invalid");
        assertRefused(
                send(
                        admin,
                        put(secondUrl + "/columns"),
                        Map.of("columns", List.of(Map.of("letters", "E", "measure", plan)))),
                "error.sbp.load_column_setting_invalid");
        var asText = send(
                admin, put(secondUrl + "/columns"), Map.of("columns", List.of(Map.of("letters", "C", "role", "text"))));
        assertThat(asText.getStatus()).as(asText.getContentAsString()).isEqualTo(200);
        var asNumber = send(
                admin, put(secondUrl + "/columns"), Map.of("columns", List.of(Map.of("letters", "C", "role", "num"))));
        assertThat((List<String>) read(asNumber, line + ".name"))
                .as("a column that was turned into a text and back counts in the measure of its header again")
                .containsExactly(sum);
        var again = send(
                admin,
                put(secondUrl + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "C", "measure", plan))));
        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(200);
        assertThat(send(admin, post(secondUrl + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);

        assertThat(totalOf(admin, branches, plan))
                .as(
                        "the numbers of both files stand under one measure: 10 + 20 of each; the third row is the total of a file")
                .isEqualTo(60.0);
        assertThat(measuresOfReports(admin)).contains(plan).doesNotContain(sum);

        var card = sendGet(admin, secondUrl + "/card");
        assertThat((List<String>) read(card, line + ".name")).containsExactly(plan);
        assertThat((List<String>) read(card, "$.measureOptions[*].name")).contains(plan, volume, sum);
        assertThat(send(reader, put(secondUrl + "/measure"), Map.of("letters", "C", "measure", ""))
                        .getStatus())
                .as("a reader does not change measures")
                .isEqualTo(403);
        var back = send(admin, put(secondUrl + "/measure"), Map.of("letters", "C", "measure", ""));
        assertThat(back.getStatus()).as(back.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(back, line + ".name")).containsExactly(sum);
        assertThat((List<Boolean>) read(back, line + ".alone")).containsExactly(true);
        assertThat(totalOf(admin, branches, plan))
                .as("the measure of a loaded file is changed without loading it anew, and reports see it at once")
                .isEqualTo(30.0);
        assertThat(measuresOfReports(admin)).contains(plan, sum);
        assertRefused(
                send(admin, put(secondUrl + "/measure"), Map.of("letters", "ZZ", "measure", plan)),
                "error.sbp.load_column_unknown");
        assertThat(send(admin, plainPut(secondUrl + "/measure", 0), Map.of("letters", "C", "measure", plan))
                        .getStatus())
                .as("a change from a revision the load has left is refused")
                .isEqualTo(409);
        var set = send(admin, put(secondUrl + "/measure"), Map.of("letters", "C", "measure", plan));
        assertThat(set.getStatus()).as(set.getContentAsString()).isEqualTo(200);
        assertThat(totalOf(admin, branches, plan)).isEqualTo(60.0);

        long third = ((Number) read(upload(admin, "TEST сумма ещё " + suffix + ".xlsx", sumFile), "$.id")).longValue();
        assertThat((String) read(sendGet(admin, BASE + "/" + third + "/columns"), "$.columns[2].measure"))
                .as("a file with the same header gets the measure chosen for the loaded one")
                .isEqualTo(plan);

        assertThat(send(admin, delete(BASE + "/" + third), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(secondUrl), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(firstUrl), null).getStatus()).isEqualTo(204);
    }

    @Test
    @DisplayName(
            "колонку переименовали в файле за сентябрь: файл за октябрь «новым периодом» берёт это название, в отчёте один показатель за оба месяца")
    void newPeriodTakesTheNameGivenToTheColumn() throws Exception {
        Session admin = login(adminLogin);
        // Digits only: letters of a random tail may spell a month ("dec", "feb") and the name would name a period.
        String suffix = String.format(
                Locale.ROOT,
                "%08d",
                java.util.concurrent.ThreadLocalRandom.current().nextInt(100_000_000));
        String renamed = "Выдано " + suffix;
        long branches = book(admin, "Бўлим (TEST " + suffix + ")");
        row(admin, branches, "F1", "TEST филиал 1");
        row(admin, branches, "F2", "TEST филиал 2");
        List<Map<String, Object>> marked = List.of(
                Map.of("letters", "B", "role", "ref:" + branches, "by", "name"),
                Map.of("letters", "C", "role", "num"),
                Map.of("letters", "D", "role", "num"));

        long first = ((Number) read(
                        upload(admin, "TEST выдача сентябрь " + suffix + ".xlsx", workbook("Сентябрь 2026")), "$.id"))
                .longValue();
        String firstUrl = BASE + "/" + first;
        List<Map<String, Object>> firstEdits = new ArrayList<>(marked);
        firstEdits.add(Map.of("letters", "D", "name", renamed));
        var named = send(admin, put(firstUrl + "/columns"), Map.of("columns", firstEdits));
        assertThat(named.getStatus()).as(named.getContentAsString()).isEqualTo(200);
        assertThat((String) read(named, "$.columns[3].fileName")).isEqualTo("Сентябрь 2026 / суммаси");
        assertThat(send(admin, post(firstUrl + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);

        var started = uploadFor(
                admin, "TEST выдача октябрь " + suffix + ".xlsx", workbook("Октябрь 2026"), "periodOf", first);
        assertThat(started.getStatus()).as(started.getContentAsString()).isEqualTo(201);
        long second = ((Number) read(started, "$.id")).longValue();
        String secondUrl = BASE + "/" + second;
        var columns = sendGet(admin, secondUrl + "/columns");
        assertThat((String) read(columns, "$.columns[3].fileName")).isEqualTo("Октябрь 2026 / суммаси");
        assertThat((String) read(columns, "$.columns[3].name"))
                .as("the name a person gave the column in September")
                .isEqualTo(renamed);
        assertThat((String) read(columns, "$.columns[2].name"))
                .as("a column nobody renamed keeps the header of October")
                .isEqualTo("Октябрь 2026 / сони");
        var set = send(admin, put(secondUrl + "/columns"), Map.of("columns", marked));
        assertThat((String) read(set, "$.columns[3].name")).isEqualTo(renamed);
        assertThat(send(admin, post(secondUrl + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);

        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("rows", List.of(Map.of("t", "period")));
        spec.put("cols", List.of());
        spec.put("values", List.of(Map.of("t", "measure", "name", renamed, "agg", "sum", "div", 1)));
        var counted = send(admin, post(REPORTS + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(counted, "$.table.lines[*].key"))
                .as("the months of both files under the one measure, no line without a period")
                .containsExactly("__total", "2026-09", "2026-10");
        assertThat(((List<Number>) read(counted, "$.table.lines[0].cells[0]"))
                        .getFirst()
                        .doubleValue())
                .as("1000.5 + 2001 of each file; the third row is the total of a file")
                .isEqualTo(6003.0);
        assertThat(measuresOfReports(admin)).contains(renamed);

        assertThat(send(admin, delete(secondUrl), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, delete(firstUrl), null).getStatus()).isEqualTo(204);
    }

    /** The total of a measure in a report by the rows of a book and the months. */
    private double totalOf(Session s, long bookId, String measure) throws Exception {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("rows", List.of(Map.of("t", "level", "dim", String.valueOf(bookId))));
        spec.put("cols", List.of(Map.of("t", "period")));
        spec.put("values", List.of(Map.of("t", "measure", "name", measure, "agg", "sum", "div", 1)));
        spec.put("filters", List.of());
        spec.put("levels", Map.of());
        spec.put("periodKind", "month");
        spec.put("subRows", true);
        spec.put("subCols", true);
        var counted = send(s, post(REPORTS + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        List<Number> total = read(counted, "$.table.lines[0].cells[1]");
        return total.getFirst().doubleValue();
    }

    private List<String> measuresOfReports(Session s) throws Exception {
        var empty = send(s, post(REPORTS + "/view?lang=ru"), Map.of());
        assertThat(empty.getStatus()).as(empty.getContentAsString()).isEqualTo(200);
        return read(empty, "$.fields[?(@.t == 'measure')].name");
    }

    @Test
    @DisplayName("мусор в запросе: пустой элемент в колонках, замена и новый период сразу, имя файла с папками")
    void oddRequests() throws Exception {
        Session admin = login(adminLogin);
        byte[] file = workbook("Показатель " + UUID.randomUUID().toString().substring(0, 8));

        var named = upload(admin, "..\\..\\папка/TEST имя с папками.xlsx", file);
        assertThat(named.getStatus()).as(named.getContentAsString()).isEqualTo(201);
        assertThat((String) read(named, "$.fileName"))
                .as("the folders a sender puts before the name are left out")
                .isEqualTo("TEST имя с папками.xlsx");
        long id = ((Number) read(named, "$.id")).longValue();

        List<Object> columns = new java.util.ArrayList<>();
        columns.add(Map.of("letters", "D", "hidden", true));
        columns.add(null);
        var edited = send(admin, put(BASE + "/" + id + "/columns"), Map.of("columns", columns));
        assertThat(edited.getStatus())
                .as("an empty element among the columns is skipped")
                .isEqualTo(200);
        assertThat((Boolean) read(edited, "$.columns[3].hidden")).isTrue();

        assertThat(send(admin, put(BASE + "/" + id + "/period"), Map.of("source", "load"))
                        .getStatus())
                .isEqualTo(200);
        assertThat(send(admin, post(BASE + "/" + id + "/load?lang=ru"), null).getStatus())
                .isEqualTo(201);
        var both = multipart(BASE).file(new MockMultipartFile("file", "TEST оба.xlsx", XLSX, file));
        both.param("replaceOf", Long.toString(id));
        both.param("periodOf", Long.toString(id));
        both.cookie(admin.session(), admin.csrf())
                .header("X-XSRF-TOKEN", admin.csrf().getValue());
        assertRefused(mvc.perform(both).andReturn().getResponse(), "error.sbp.load_origin_missing");

        assertThat(send(admin, delete(BASE + "/" + id), null).getStatus()).isEqualTo(204);
    }

    private long book(Session s, String name) throws Exception {
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", name);
        book.put("descr", "TEST");
        book.put("codeLen", 20);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("columns", List.of());
        var made = send(s, post(REFS), book);
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
        return ((Number) read(made, "$.id")).longValue();
    }

    private void row(Session s, long bookId, String code, String name) throws Exception {
        var made = send(s, post(REFS + "/" + bookId + "/rows"), Map.of("code", code, "name", name, "vals", Map.of()));
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
    }

    private MockHttpServletResponse uploadFor(Session s, String name, byte[] file, String param, long origin)
            throws Exception {
        var request = multipart(BASE).file(new MockMultipartFile("file", name, XLSX, file));
        request.param(param, Long.toString(origin));
        request.cookie(s.session(), s.csrf()).header("X-XSRF-TOKEN", s.csrf().getValue());
        var response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isNotEqualTo(500);
        return response;
    }

    private UUID fileOf(long loadId) {
        return jdbc.sql("select file_id from sbp_loads where id = :id")
                .param("id", loadId)
                .query(UUID.class)
                .single();
    }

    private long filesStored(UUID fileId) {
        return jdbc.sql("select count(*) from mf_files where id = :id")
                .param("id", fileId)
                .query(Long.class)
                .single();
    }

    private MockHttpServletResponse mvcGet(Session s, String url) throws Exception {
        return mvc.perform(get(url).cookie(s.session(), s.csrf())).andReturn().getResponse();
    }

    private static byte[] workbook() throws Exception {
        return workbook("План");
    }

    /** The TEST workbook; {@code measure} names the two number columns, so a test may have a header of its own. */
    private static byte[] workbook(String measure) throws Exception {
        return workbook(measure, "сони", "суммаси");
    }

    /** The TEST workbook whose two number columns are named on the lower floor of the header as given. */
    private static byte[] workbook(String measure, String count, String amount) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = new Workbook(out, "sbp-test", "1.0");
        Worksheet main = book.newWorksheet(MAIN);
        main.value(0, 0, "TEST свод за месяц");
        main.value(1, 4, "01.05.2026 ҳолатига");
        main.value(2, 0, "Т/р");
        main.value(2, 1, "Филиал");
        main.value(2, 2, measure);
        main.value(2, 4, "Сана");
        main.value(3, 2, count);
        main.value(3, 3, amount);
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

    /** A POST from the revision the record has now. */
    private MockHttpServletRequestBuilder post(String url) {
        return SbpTestRequests.post(jdbc, url);
    }

    /** A DELETE from the revision the record has now. */
    private MockHttpServletRequestBuilder delete(String url) {
        return SbpTestRequests.delete(jdbc, url);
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
