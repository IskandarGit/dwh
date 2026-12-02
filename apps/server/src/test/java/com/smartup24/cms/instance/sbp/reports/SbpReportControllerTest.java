package com.smartup24.cms.instance.sbp.reports;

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
import com.smartup24.cms.instance.sbp.SbpTestRequests;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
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
import org.junit.jupiter.api.io.TempDir;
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
 * HTTP check of reports: a report is counted from a file loaded through the data API and a reference book made
 * through the books API; it is saved, opened, shared with a role and removed. Only TEST data.
 */
class SbpReportControllerTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/reports";
    private static final String LOADS = "/api/v1/sbp/loads";
    private static final String REFS = "/api/v1/sbp/refs";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String SHEET = "TEST свод";

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private MdUserService users;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private SbpReportDataService data;

    private MockMvc mvc;
    private String adminLogin;
    private String otherAdminLogin;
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
        adminLogin = "sbp-rep-admin-" + suffix;
        otherAdminLogin = "sbp-rep-other-" + suffix;
        readerLogin = "sbp-rep-reader-" + suffix;
        createUser(adminLogin, "chief_admin");
        createUser(otherAdminLogin, "admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName(
            "отчёт считается по загруженному файлу и справочнику: поля, полки, таблица, «откуда данные», «из чего сложилось», Excel")
    void countsReportFromLoadAndBook() throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        String dim = String.valueOf(branches);
        String measure = "сони " + suffix;

        var empty = send(admin, post(BASE + "/view?lang=ru"), Map.of());
        assertThat(empty.getStatus()).as(empty.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(empty, "$.hasLoads")).isTrue();
        assertThat((String) read(empty, "$.table.error")).isEqualTo("no_values");
        assertThat((List<String>) read(empty, "$.fields[?(@.t == 'level')].dim"))
                .contains(dim);
        assertThat((List<String>) read(empty, "$.fields[?(@.t == 'measure')].name"))
                .contains(measure);
        assertThat((List<String>) read(empty, "$.fields[?(@.t == 'period')].name"))
                .containsExactly("Период");

        Map<String, Object> spec = spec(dim, measure);
        var counted = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        String rows = "$.table.lines[?(@.kind == 'row')]";
        assertThat((List<List<String>>) read(counted, rows + ".labels"))
                .as("the names come from the book, in its order")
                .containsExactly(List.of("TEST отделение 1 " + suffix), List.of("TEST отделение 2 " + suffix));
        assertThat((List<String>) read(counted, "$.table.cols[*].label")).containsExactly("Май 2026", "Итого");
        assertThat((List<Number>) read(counted, "$.table.lines[0].cells[1]"))
                .as("the total stands first")
                .containsExactly(65.0);
        assertThat((List<Number>) read(counted, rows + ".cells[1][0]")).containsExactly(45.0, 20.0);
        assertThat((String) read(counted, "$.shelves.rows[0].label")).isEqualTo("Отделение (TEST " + suffix + ")");
        assertThat((String) read(counted, "$.shelves.cols[0].hint")).isEqualTo("по месяцам");
        assertThat((Integer) read(counted, "$.table.usedFileRows")).isEqualTo(3);
        assertThat((Integer) read(counted, "$.sources.files")).isGreaterThanOrEqualTo(1);
        String mine = "$.sources.list[?(@.file == 'TEST выгрузка " + suffix + ".xlsx')]";
        assertThat((List<Integer>) read(counted, mine + ".used")).containsExactly(3);
        assertThat((List<String>) read(counted, mine + ".dims[0].state")).containsExactly("column");
        assertThat((List<String>) read(counted, mine + ".period.selected")).containsExactly("E");
        assertThat((List<String>) read(counted, mine + ".totalState"))
                .as("the file has no row of totals")
                .containsExactly("none");

        String rowKey = ((List<String>) read(counted, rows + ".key")).getFirst();
        Map<String, Object> cell = new LinkedHashMap<>();
        cell.put("spec", spec);
        cell.put("rowKey", rowKey);
        cell.put("colKey", "2026-05");
        cell.put("value", 0);
        var explained = send(admin, post(BASE + "/cell/view?lang=ru"), cell);
        assertThat(explained.getStatus()).as(explained.getContentAsString()).isEqualTo(200);
        assertThat((Integer) read(explained, "$.parts[0].n")).isEqualTo(2);
        assertThat((List<Integer>) read(explained, "$.parts[0].rows[*].rowNo")).containsExactly(5, 7);
        assertThat((List<String>) read(explained, "$.parts[0].rows[*].sheet")).containsOnly(SHEET);
        cell.put("rowKey", "нет такой");
        assertThat(send(admin, post(BASE + "/cell/view"), cell).getStatus()).isEqualTo(404);

        String token = read(counted, "$.token");
        var excel = mvc.perform(get(BASE + "/excel")
                        .param("token", token)
                        .param("name", "TEST отчёт")
                        .cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat(excel.getStatus()).isEqualTo(200);
        assertThat(excel.getContentType()).isEqualTo(XLSX);
        assertThat(excel.getHeader("Content-Disposition")).contains("xlsx");
        assertThat(excel.getContentAsByteArray().length).isGreaterThan(1000);
        var gone = mvc.perform(get(BASE + "/excel").param("token", "нет").cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat(gone.getStatus()).isEqualTo(404);
        assertThat((String) read(gone, "$.messageKey")).isEqualTo("error.sbp.report_count_gone");
    }

    @Test
    @DisplayName(
            "оформление: отчёт хранит свои правки поверх вида организации; Excel пишется в виде, отданном с экрана, числа те же; вида, которого сервер уже не помнит, — 404")
    void keepsItsOwnFormatAndWritesExcelInTheFormatHandedOver(@TempDir Path folder) throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        Map<String, Object> spec = spec(String.valueOf(branches), "сони " + suffix);
        var counted = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        String token = read(counted, "$.token");
        assertThat((List<String>) read(counted, "$.table.valueKeys"))
                .as("what a format names the value with")
                .containsExactly("m:сони " + suffix + "|sum|1");

        // A report keeps what it changes; what is out of place is left out; saved without it — it changes nothing.
        String name = "TEST отчёт с видом " + suffix;
        Map<String, Object> own = new LinkedHashMap<>();
        own.put("rowH", 44);
        own.put("font", "comic");
        own.put("parts", Map.of("grand", Map.of("fill", "#E2F0D9"), "nowhere", Map.of("bold", true)));
        var saved = send(admin, post(BASE), Map.of("name", name, "spec", spec, "format", own));
        assertThat(saved.getStatus()).as(saved.getContentAsString()).isEqualTo(201);
        long id = ((Number) read(saved, "$.id")).longValue();
        var opened = sendGet(admin, BASE + "/" + id);
        assertThat((Integer) read(opened, "$.format.rowH")).isEqualTo(44);
        assertThat((Map<String, Object>) read(opened, "$.format.parts")).containsOnlyKeys("grand");
        assertThat((Map<String, Object>) read(opened, "$.format.parts.grand")).isEqualTo(Map.of("fill", "#E2F0D9"));
        assertThat((Map<String, Object>) read(opened, "$.format")).doesNotContainKeys("font", "size");
        var plain = send(admin, post(BASE), Map.of("name", name, "spec", spec));
        assertThat(plain.getStatus()).as(plain.getContentAsString()).isEqualTo(201);
        assertThat((Map<String, Object>) read(sendGet(admin, BASE + "/" + id), "$.format"))
                .isEmpty();

        // Excel in the format of the organization, then in the format handed over from the screen.
        SbpXlsxSheet usual = excel(admin, token, null, folder.resolve("usual.xlsx"));
        Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("font", "times");
        shown.put("size", 16);
        shown.put("grid", "full");
        shown.put("parts", Map.of("grand", Map.of("fill", "#FFF2CC", "italic", true)));
        var handed = send(admin, post(BASE + "/excel/format"), Map.of("format", shown));
        assertThat(handed.getStatus()).as(handed.getContentAsString()).isEqualTo(201);
        String formatToken = read(handed, "$.token");
        SbpXlsxSheet own16 = excel(admin, token, formatToken, folder.resolve("own.xlsx"));

        // The name, the line of the periods and two rows of the head stand above the total.
        String total = "A5";
        assertThat(usual.cell(total).text()).isEqualTo("Итого");
        assertThat(usual.cell(total).style().fill()).isEqualTo("DCE6F5");
        assertThat(usual.cell(total).style().font()).isEqualTo("Calibri");
        assertThat(usual.cell(total).style().size()).isEqualTo(10);
        assertThat(own16.cell(total).text()).isEqualTo("Итого");
        assertThat(own16.cell(total).style().fill()).isEqualTo("FFF2CC");
        assertThat(own16.cell(total).style().italic()).isTrue();
        assertThat(own16.cell(total).style().bold())
                .as("a part stands as it is said")
                .isFalse();
        assertThat(own16.cell(total).style().font()).isEqualTo("Times New Roman");
        assertThat(own16.cell(total).style().size()).isEqualTo(12);
        assertThat(own16.cell(total).style().top().style())
                .as("lines around every cell")
                .isEqualTo("thin");
        assertThat(own16.cell("B6").number()).isNotNull();
        // The numbers of the file do not depend on the format.
        usual.cells()
                .forEach((ref, cell) ->
                        assertThat(own16.cell(ref).number()).as(ref).isEqualTo(cell.number()));

        // The same format handed over again is named the same; a token the server does not keep is refused.
        assertThat((String) read(send(admin, post(BASE + "/excel/format"), Map.of("format", shown)), "$.token"))
                .isEqualTo(formatToken);
        var gone = mvc.perform(get(BASE + "/excel")
                        .param("token", token)
                        .param("format", "нет")
                        .cookie(admin.session(), admin.csrf()))
                .andReturn()
                .getResponse();
        assertThat(gone.getStatus()).isEqualTo(404);
        assertThat((String) read(gone, "$.messageKey")).isEqualTo("error.sbp.report_count_gone");
        // A reader hands a format over too: it changes nothing that is kept.
        Session reader = login(readerLogin);
        assertThat(send(reader, post(BASE + "/excel/format"), Map.of("format", shown))
                        .getStatus())
                .isEqualTo(201);
    }

    private SbpXlsxSheet excel(Session session, String token, String format, Path file) throws Exception {
        var request = get(BASE + "/excel").param("token", token).param("name", "TEST отчёт");
        if (format != null) {
            request.param("format", format);
        }
        var response = mvc.perform(request.cookie(session.session(), session.csrf()))
                .andReturn()
                .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo(XLSX);
        Files.write(file, response.getContentAsByteArray());
        return SbpXlsxSheet.read(file);
    }

    @Test
    @DisplayName(
            "загрузка правится из отчёта от версии, которую отчёт показал: с ней — принято, с устаревшей — отказ 409, без неё — 428")
    void loadIsChangedFromTheRevisionTheReportShows() throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        Map<String, Object> spec = spec(String.valueOf(branches), "сони " + suffix);
        String mine = "$.sources.list[?(@.file == 'TEST выгрузка " + suffix + ".xlsx')]";

        var counted = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        long load = ((List<Number>) read(counted, mine + ".loadId")).getFirst().longValue();
        long shown =
                ((List<Number>) read(counted, mine + ".revision")).getFirst().longValue();
        long kept = jdbc.sql("select lock_version from sbp_loads where id = :id")
                .param("id", load)
                .query(Long.class)
                .single();
        assertThat(shown).as("the report shows the revision the load has").isEqualTo(kept);

        String period = LOADS + "/" + load + "/period?lang=ru";
        assertThat(send(admin, put(period), Map.of("source", "load")).getStatus())
                .as("a change that names no revision")
                .isEqualTo(428);
        var changed = send(admin, put(period).header("If-Match", "\"" + shown + "\""), Map.of("source", "load"));
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        assertThat(send(admin, put(period).header("If-Match", "\"" + shown + "\""), Map.of("source", "E"))
                        .getStatus())
                .as("a change from the revision the load no longer has")
                .isEqualTo(409);

        var again = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat((List<String>) read(again, mine + ".period.selected")).containsExactly("load");
        long next = ((List<Number>) read(again, mine + ".revision")).getFirst().longValue();
        assertThat(next).as("the report counted anew shows the new revision").isGreaterThan(shown);
        var back = send(admin, put(period).header("If-Match", "\"" + next + "\""), Map.of("source", "E"));
        assertThat(back.getStatus()).as(back.getContentAsString()).isEqualTo(200);
    }

    @Test
    @DisplayName("правка справочника видна в отчёте сразу: названия берутся из справочника как он есть сейчас")
    void bookChangeIsSeenAtOnce() throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        Map<String, Object> spec = spec(String.valueOf(branches), "сони " + suffix);
        String rows = "$.table.lines[?(@.kind == 'row')]";
        var before = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat((List<Number>) read(before, rows + ".cells[1][0]")).containsExactly(45.0, 20.0);

        Long rowId = jdbc.sql("select id from sbp_ref_rows where ref_id = :ref and code = 'F2'")
                .param("ref", branches)
                .query(Long.class)
                .single();
        var removed = send(admin, delete(REFS + "/" + branches + "/rows/" + rowId), null);
        assertThat(removed.getStatus()).as(removed.getContentAsString()).isLessThan(300);

        var after = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat((List<List<String>>) read(after, rows + ".labels"))
                .as("the row of the removed code is no longer loaded")
                .containsExactly(List.of("TEST отделение 1 " + suffix));
        assertThat((List<Number>) read(after, "$.table.lines[0].cells[1]")).containsExactly(45.0);
    }

    @Test
    @DisplayName("справочник и роль переименованы: отчёт показывает новые имена, строки загрузок заново не читаются")
    void renamingReadsNoRowsAnew() throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        String dim = String.valueOf(branches);
        Map<String, Object> spec = spec(dim, "сони " + suffix);
        String rows = "$.table.lines[?(@.kind == 'row')]";
        var before = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat((List<Number>) read(before, rows + ".cells[1][0]")).containsExactly(45.0, 20.0);
        long builds = data.builds();
        SbpLenta ribbon = data.snapshot().lenta();

        Number revision = read(sendGet(admin, REFS + "/" + branches), "$.lockVersion");
        Map<String, Object> roles = new LinkedHashMap<>();
        roles.put("enabled", true);
        roles.put("mainName", "TEST офиса " + suffix);
        roles.put("added", List.of(Map.of("name", "TEST выдачи " + suffix)));
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", "TEST книга после правки " + suffix);
        book.put("descr", "TEST");
        book.put("codeLen", 20);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("lockVersion", revision);
        book.put("columns", List.of());
        book.put("roles", roles);
        var renamed = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(REFS + "/" + branches),
                book);
        assertThat(renamed.getStatus()).as(renamed.getContentAsString()).isEqualTo(200);

        var after = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(after.getStatus()).as(after.getContentAsString()).isEqualTo(200);
        assertThat((String) read(after, "$.shelves.rows[0].label"))
                .as("the field carries the name given to it at the book")
                .isEqualTo("TEST офиса " + suffix);
        assertThat((List<String>) read(after, "$.fields[?(@.t == 'level' && @.dim == '" + dim + "')].name"))
                .as("and so does the field in the list")
                .containsExactly("TEST офиса " + suffix);
        assertThat((List<String>) read(after, "$.fields[?(@.t == 'level' && @.dim == '" + dim + "')].roleText"))
                .as("beside it stands the new name of the book")
                .containsExactly("TEST книга после правки " + suffix);
        assertThat((String) read(sendGet(admin, REFS + "/" + branches), "$.roles[1].name"))
                .isEqualTo("TEST выдачи " + suffix);
        assertThat((List<Number>) read(after, rows + ".cells[1][0]"))
                .as("the numbers are the same")
                .containsExactly(45.0, 20.0);
        assertThat(data.builds()).as("the rows of the loads were not read anew").isEqualTo(builds);
        assertThat(data.snapshot().lenta())
                .as("the ribbon is the one built before")
                .isSameAs(ribbon);

        Long rowId = jdbc.sql("select id from sbp_ref_rows where ref_id = :ref and code = 'F2'")
                .param("ref", branches)
                .query(Long.class)
                .single();
        assertThat(send(admin, delete(REFS + "/" + branches + "/rows/" + rowId), null)
                        .getStatus())
                .isLessThan(300);
        send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(data.builds())
                .as("a changed row of a book is another matter")
                .isEqualTo(builds + 1);
    }

    @Test
    @DisplayName(
            "связи файла со справочниками: программа сама связь не выбирает — без отметки строки файла в «(не указано)»; отмеченная и названная связь — поле отчёта; связь справочника на себя — тоже; без названия не сохраняется; название у колонки пишет человек")
    @SuppressWarnings("unchecked")
    void linksOfAFileAreTiedByAPerson() throws Exception {
        Session admin = login(adminLogin);
        long branches = loadedFile(admin);
        long load = jdbc.sql("select max(id) from sbp_loads where file_name = :name")
                .param("name", "TEST выгрузка " + suffix + ".xlsx")
                .query(Long.class)
                .single();
        String rows = "$.table.lines[?(@.kind == 'row')]";

        Map<String, Object> bankBook = new LinkedHashMap<>();
        bankBook.put("name", "Банк (TEST " + suffix + ")");
        bankBook.put("descr", "TEST");
        bankBook.put("codeLen", 20);
        bankBook.put("codePad", false);
        bankBook.put("nameLen", 100);
        bankBook.put("columns", List.of());
        var bankMade = send(admin, post(REFS), bankBook);
        assertThat(bankMade.getStatus()).as(bankMade.getContentAsString()).isEqualTo(201);
        long banks = ((Number) read(bankMade, "$.id")).longValue();
        for (String code : List.of("B1", "B2")) {
            var row = send(
                    admin,
                    post(REFS + "/" + banks + "/rows"),
                    Map.of("code", code, "name", "TEST банк " + code + " " + suffix, "vals", Map.of()));
            assertThat(row.getStatus()).as(row.getContentAsString()).isEqualTo(201);
        }

        // The book of branches gets a link to the bank and a link to itself: a branch names its head office.
        Map<String, Object> toBank = new LinkedHashMap<>();
        toBank.put("name", "Банк");
        toBank.put("type", "ref");
        toBank.put("targetRefId", banks);
        Map<String, Object> toHead = new LinkedHashMap<>();
        toHead.put("name", "Головной офис");
        toHead.put("type", "ref");
        toHead.put("targetRefId", branches);
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", "Отделение (TEST " + suffix + ")");
        book.put("descr", "TEST");
        book.put("codeLen", 20);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("lockVersion", read(sendGet(admin, REFS + "/" + branches), "$.lockVersion"));
        book.put("columns", List.of(toBank, toHead));
        var changed = send(
                admin,
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(REFS + "/" + branches),
                book);
        assertThat(changed.getStatus())
                .as("a link column may point at its own book: " + changed.getContentAsString())
                .isEqualTo(200);
        String bankKey = String.valueOf(((List<Number>) read(changed, "$.columns[?(@.name == 'Банк')].id")).getFirst());
        String headKey =
                String.valueOf(((List<Number>) read(changed, "$.columns[?(@.name == 'Головной офис')].id")).getFirst());
        for (String code : List.of("F1", "F2")) {
            long rowId = jdbc.sql("select id from sbp_ref_rows where ref_id = :ref and code = :code")
                    .param("ref", branches)
                    .param("code", code)
                    .query(Long.class)
                    .single();
            Map<String, Object> vals = new LinkedHashMap<>();
            vals.put(bankKey, code.equals("F1") ? "B1" : "B2");
            // F1 is its own head office — the code of the very row; F2 goes under F1.
            vals.put(headKey, "F1");
            var saved = send(
                    admin,
                    SbpTestRequests.put(jdbc, REFS + "/" + branches + "/rows/" + rowId),
                    Map.of("code", code, "name", "TEST отделение " + code.substring(1) + " " + suffix, "vals", vals));
            assertThat(saved.getStatus()).as(saved.getContentAsString()).isEqualTo(200);
        }

        Map<String, Object> byBank = spec(String.valueOf(banks), "сони " + suffix);
        var untied = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", byBank));
        assertThat((List<List<String>>) read(untied, rows + ".labels"))
                .as("the book of branches is linked to the bank, yet nobody tied the file: the program ties nothing")
                .containsExactly(List.of("(не указано)"));
        assertThat((List<String>) read(untied, "$.fields[?(@.t == 'level')].dim"))
                .as("reports offer the fields the files are tied to, not every book a link leads to")
                .contains(String.valueOf(branches))
                .doesNotContain(String.valueOf(banks));

        String url = LOADS + "/" + load + "/links";
        var page = sendGet(admin, url);
        assertThat((List<String>) read(page, "$.columns[*].letters")).containsExactly("B");
        assertThat((String) read(page, "$.columns[0].field"))
                .as("named as its book")
                .isEqualTo("Отделение (TEST " + suffix + ")");
        assertThat((List<Object>) read(page, "$.columns[0].links")).isEmpty();
        assertThat((List<String>) read(page, "$.books[?(@.id == " + branches + ")].links[*].name"))
                .containsExactly("Банк", "Головной офис");

        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, url),
                        Map.of(
                                "columns",
                                List.of(Map.of(
                                        "letters",
                                        "B",
                                        "field",
                                        "",
                                        "links",
                                        List.of(Map.of("hops", List.of(bankKey), "name", " ")))))),
                "error.sbp.load_link_name_required");
        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, url),
                        Map.of(
                                "columns",
                                List.of(Map.of(
                                        "letters",
                                        "B",
                                        "field",
                                        "",
                                        "links",
                                        List.of(Map.of("hops", List.of("999999"), "name", "TEST")))))),
                "error.sbp.load_column_setting_invalid");
        List<String> noStep = new java.util.ArrayList<>();
        noStep.add(null);
        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, url),
                        Map.of(
                                "columns",
                                List.of(Map.of(
                                        "letters",
                                        "B",
                                        "field",
                                        "",
                                        "links",
                                        List.of(Map.of("hops", noStep, "name", "TEST")))))),
                "error.sbp.load_column_setting_invalid");
        // A link of a book to itself is walked once in a way: taken again, alone or with a step after it, it is
        // refused.
        for (List<String> twice : List.of(List.of(headKey, headKey), List.of(headKey, headKey, bankKey))) {
            assertRefused(
                    send(
                            admin,
                            SbpTestRequests.put(jdbc, url),
                            Map.of(
                                    "columns",
                                    List.of(Map.of(
                                            "letters",
                                            "B",
                                            "field",
                                            "",
                                            "links",
                                            List.of(Map.of("hops", twice, "name", "TEST")))))),
                    "error.sbp.load_link_step_repeated");
        }
        assertThat((List<Object>) read(sendGet(admin, url), "$.columns[0].links"))
                .as("a refused way leaves nothing behind")
                .isEmpty();

        var tied = send(
                admin,
                SbpTestRequests.put(jdbc, url),
                Map.of(
                        "columns",
                        List.of(Map.of(
                                "letters",
                                "B",
                                "field",
                                "Отделение выдачи " + suffix,
                                "links",
                                List.of(
                                        Map.of("hops", List.of(bankKey), "name", "банк (test " + suffix + ")"),
                                        Map.of("hops", List.of(headKey), "name", "Головной офис банка " + suffix),
                                        Map.of(
                                                "hops",
                                                List.of(headKey, bankKey),
                                                "name",
                                                "Банк головного " + suffix))))));
        assertThat(tied.getStatus()).as(tied.getContentAsString()).isEqualTo(200);
        assertThat((String) read(tied, "$.columns[0].field")).isEqualTo("Отделение выдачи " + suffix);
        assertThat((List<String>) read(tied, "$.columns[0].links[*].name"))
                .as("the name of the book written in another case is the field named as the book")
                .containsExactly(
                        "Банк (TEST " + suffix + ")", "Головной офис банка " + suffix, "Банк головного " + suffix);
        assertThat((List<String>) read(tied, "$.fields[*].name"))
                .contains("Отделение выдачи " + suffix, "Банк (TEST " + suffix + ")", "Головной офис банка " + suffix);

        var counted = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", byBank));
        assertThat((List<List<String>>) read(counted, rows + ".labels"))
                .containsExactly(List.of("TEST банк B1 " + suffix), List.of("TEST банк B2 " + suffix));
        assertThat((List<Number>) read(counted, rows + ".cells[1][0]")).containsExactly(45.0, 20.0);
        assertThat((String) read(counted, "$.sources.list[0].dims[0].text"))
                .as("the card under the table says the way in words")
                .contains("из колонки B")
                .contains("Банк");

        List<String> all = read(counted, "$.fields[?(@.t == 'level')].name");
        List<String> names = all.stream().filter(name -> name.contains(suffix)).toList();
        assertThat(names)
                .as("the fields stand in a plain list, the fields of one book next to each other")
                .containsExactly(
                        "Отделение выдачи " + suffix,
                        "Головной офис банка " + suffix,
                        "Банк (TEST " + suffix + ")",
                        "Банк головного " + suffix);
        String head = ((List<String>) read(counted, "$.fields[?(@.name == 'Головной офис банка " + suffix + "')].dim"))
                .getFirst();
        var byHead = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", spec(head, "сони " + suffix)));
        assertThat((List<List<String>>) read(byHead, rows + ".labels"))
                .as("both branches stand in the row of the head office")
                .containsExactly(List.of("TEST отделение 1 " + suffix));
        assertThat((List<Number>) read(byHead, rows + ".cells[1][0]")).containsExactly(65.0);

        // A text column is a field of reports only when a person marks it.
        var texts = sendGet(admin, url);
        assertThat((List<Boolean>) read(texts, "$.texts[*].inReports"))
                .isNotEmpty()
                .containsOnly(false);
        assertThat((List<String>) read(counted, "$.fields[?(@.t == 'level')].dim"))
                .as("no text column is a field until it is marked")
                .noneMatch(dim -> dim.startsWith("t:"));
        String letters = ((List<String>) read(texts, "$.texts[*].letters")).getFirst();
        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, url),
                        Map.of("columns", List.of(Map.of("letters", "B", "inReports", true)))),
                "error.sbp.load_column_setting_invalid");
        var markedText = send(
                admin,
                SbpTestRequests.put(jdbc, url),
                Map.of("columns", List.of(Map.of("letters", letters, "inReports", true))));
        assertThat(markedText.getStatus()).as(markedText.getContentAsString()).isEqualTo(200);
        assertThat((List<Boolean>) read(markedText, "$.texts[?(@.letters == '" + letters + "')].inReports"))
                .containsExactly(true);
        var withText = send(admin, post(BASE + "/view?lang=ru"), Map.of("spec", byBank));
        assertThat((List<String>) read(withText, "$.fields[?(@.t == 'level')].dim"))
                .as("the marked text column is a field now")
                .filteredOn(dim -> dim.startsWith("t:"))
                .hasSize(1);
        var unmarkedText = send(
                admin,
                SbpTestRequests.put(jdbc, url),
                Map.of("columns", List.of(Map.of("letters", letters, "inReports", false))));
        assertThat(unmarkedText.getStatus())
                .as(unmarkedText.getContentAsString())
                .isEqualTo(200);
        assertThat((List<Boolean>) read(unmarkedText, "$.texts[*].inReports")).containsOnly(false);

        // The name of the field of a column is written in the wizard of a new file of the same header too.
        var request = multipart(LOADS)
                .file(new MockMultipartFile("file", "TEST выгрузка вторая " + suffix + ".xlsx", XLSX, workbook()));
        request.cookie(admin.session(), admin.csrf())
                .header("X-XSRF-TOKEN", admin.csrf().getValue());
        var uploaded = mvc.perform(request).andReturn().getResponse();
        assertThat(uploaded.getStatus()).as(uploaded.getContentAsString()).isEqualTo(201);
        long second = ((Number) read(uploaded, "$.id")).longValue();
        var remembered = sendGet(admin, LOADS + "/" + second + "/columns");
        assertThat((List<List<String>>) read(remembered, "$.columns[?(@.letters == 'B')].links[*].hops"))
                .as("a file with the same header takes the links by itself")
                .containsExactly(List.of(bankKey), List.of(headKey), List.of(headKey, bankKey));
        var renamed = send(
                admin,
                SbpTestRequests.put(jdbc, LOADS + "/" + second + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "B", "field", "Отделение заёмщика " + suffix))));
        assertThat(renamed.getStatus()).as(renamed.getContentAsString()).isEqualTo(200);
        String role = ((List<String>) read(renamed, "$.columns[?(@.letters == 'B')].role")).getFirst();
        assertThat(role)
                .as("a new name is kept at the book and told as the role of the link")
                .startsWith("ref:" + branches + ":");
        assertThat((List<String>) read(renamed, "$.books[?(@.id == " + branches + ")].roles[*].name"))
                .contains("Отделение выдачи " + suffix, "Отделение заёмщика " + suffix);
        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, LOADS + "/" + second + "/columns"),
                        Map.of("columns", List.of(Map.of("letters", "B", "field", "Т".repeat(61))))),
                "error.sbp.load_field_name_too_long");
        assertRefused(
                send(
                        admin,
                        SbpTestRequests.put(jdbc, LOADS + "/" + second + "/columns"),
                        Map.of(
                                "columns",
                                List.of(
                                        Map.of("letters", "B", "field", "TEST брошенное " + suffix),
                                        Map.of("letters", "C", "unit", 7)))),
                "error.sbp.load_column_setting_invalid");
        assertThat((List<String>) read(sendGet(admin, REFS + "/" + branches), "$.roles[*].name"))
                .as("a refused change of the columns leaves no name behind at the book")
                .doesNotContain("TEST брошенное " + suffix);
    }

    @Test
    @DisplayName(
            "отчёт сохраняется под названием: новое название — новый отчёт, то же — запись поверх; список, открытие, удаление — автору")
    void savesOpensAndRemoves() throws Exception {
        Session admin = login(adminLogin);
        Session other = login(otherAdminLogin);
        Map<String, Object> spec = spec("1", "TEST показатель");
        String name = "TEST отчёт " + suffix;

        var created = send(admin, post(BASE), Map.of("name", " " + name + " ", "spec", spec));
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        long id = ((Number) read(created, "$.id")).longValue();
        assertThat((String) read(created, "$.name")).isEqualTo(name);
        assertThat((Boolean) read(created, "$.mine")).isTrue();
        assertThat((Boolean) read(created, "$.shared")).isFalse();
        assertThat((Integer) read(created, "$.revision")).isZero();
        assertThat((String) read(created, "$.spec.rows[0].dim")).isEqualTo("1");

        Map<String, Object> changed = spec("2", "TEST показатель");
        var again = send(admin, post(BASE), Map.of("name", name.toUpperCase(Locale.ROOT), "spec", changed));
        assertThat(again.getStatus())
                .as("the same name, whatever the case, writes over")
                .isEqualTo(201);
        assertThat(((Number) read(again, "$.id")).longValue()).isEqualTo(id);
        assertThat((Integer) read(again, "$.revision")).isEqualTo(1);
        assertThat((String) read(again, "$.spec.rows[0].dim")).isEqualTo("2");

        // A layout keeps nothing longer or more numerous than a screen sends: the rest is dropped on saving.
        Map<String, Object> big = spec("1", "TEST показатель");
        Map<String, String> paths = new LinkedHashMap<>();
        for (int at = 0; at < 600; at++) {
            paths.put(String.valueOf(at), "A");
        }
        paths.put("900", "я".repeat(300));
        big.put("levels", Map.of("1", Map.of("labels", List.of("code", "я".repeat(300)), "paths", paths)));
        List<String> many = new ArrayList<>();
        for (int at = 0; at < 3000; at++) {
            many.add("C" + at);
        }
        big.put(
                "filters",
                List.of(
                        Map.of("t", "level", "dim", "1", "codes", List.of("K1", "я".repeat(300))),
                        Map.of("t", "level", "dim", "1", "codes", many),
                        Map.of("t", "level", "dim", "1", "codes", many)));
        var trimmed = send(admin, post(BASE), Map.of("name", name + " большой", "spec", big));
        assertThat(trimmed.getStatus()).as(trimmed.getContentAsString()).isEqualTo(201);
        assertThat((Map<String, Object>) read(trimmed, "$.spec.levels['1'].paths"))
                .hasSize(500);
        assertThat((List<String>) read(trimmed, "$.spec.levels['1'].labels")).containsExactly("code");
        assertThat((List<String>) read(trimmed, "$.spec.filters[0].codes")).containsExactly("K1");
        assertThat((List<String>) read(trimmed, "$.spec.filters[*].codes[*]"))
                .as("the codes of all the filters of a report are counted together")
                .hasSize(SbpReportSpec.FILTER_CODES_MAX);
        long bigId = ((Number) read(trimmed, "$.id")).longValue();
        assertThat(bigId).isNotEqualTo(id);
        assertThat(send(admin, delete(BASE + "/" + bigId), null).getStatus()).isEqualTo(204);

        var list = sendGet(admin, BASE);
        assertThat((List<Integer>) read(list, "$.items[*].id")).contains((int) id);
        assertThat((List<Boolean>) read(list, "$.items[?(@.id == " + id + ")].mine"))
                .containsExactly(true);
        assertThat((List<Integer>) read(sendGet(admin, BASE + "?owner=mine"), "$.items[*].id"))
                .contains((int) id);
        assertThat((List<Integer>) read(sendGet(admin, BASE + "?owner=shared"), "$.items[*].id"))
                .doesNotContain((int) id);
        assertRefused(send(admin, get(BASE + "?owner=чужие"), null), "error.sbp.report_owner_invalid");
        assertRefused(send(admin, get(BASE + "?limit=0"), null), "error.sbp.report_limit_range");

        assertThat(send(other, get(BASE + "/" + id), null).getStatus())
                .as("a report nobody shared is its owner's alone")
                .isEqualTo(404);
        assertThat((List<Integer>) read(sendGet(other, BASE), "$.items[*].id")).doesNotContain((int) id);
        assertThat(send(other, delete(BASE + "/" + id), null).getStatus()).isEqualTo(404);

        assertRefused(send(admin, post(BASE), Map.of("name", "  ", "spec", spec)), "error.sbp.report_name_required");
        assertRefused(
                send(admin, post(BASE), Map.of("name", "я".repeat(201), "spec", spec)),
                "error.sbp.report_name_too_long");

        assertThat(send(admin, delete(BASE + "/" + id), null).getStatus()).isEqualTo(204);
        assertThat(send(admin, get(BASE + "/" + id), null).getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName(
            "доступ по ролям: без ролей отчёт видит только автор; с ролью — её люди открывают, но не меняют и не удаляют")
    void sharesWithRoles() throws Exception {
        Session admin = login(adminLogin);
        Session other = login(otherAdminLogin);
        Session reader = login(readerLogin);
        var created = send(admin, post(BASE), Map.of("name", "TEST общий " + suffix, "spec", spec("1", "TEST")));
        long id = ((Number) read(created, "$.id")).longValue();
        String sharing = BASE + "/" + id + "/sharing";
        long userRole = roleId("user");
        long adminRole = roleId("admin");

        var initial = send(admin, get(sharing), null);
        assertThat(initial.getStatus()).as(initial.getContentAsString()).isEqualTo(200);
        assertThat((List<Integer>) read(initial, "$.roleIds")).isEmpty();
        assertThat(initial.getHeader("ETag")).isNotNull();

        assertThat(send(admin, put(sharing), Map.of("roleIds", List.of(userRole)))
                        .getStatus())
                .as("the revision the owner saw is required")
                .isEqualTo(428);
        assertThat(send(admin, put(sharing).header("If-Match", "\"7\""), Map.of("roleIds", List.of(userRole)))
                        .getStatus())
                .as("a stale revision")
                .isEqualTo(409);
        assertRefused(
                send(admin, put(sharing).header("If-Match", "\"0\""), Map.of("roleIds", List.of(999_999_999L))),
                "error.sbp.report_role_invalid");
        List<Long> tooMany = new ArrayList<>();
        for (long role = 1; role <= SbpReportService.MAX_ROLES + 1; role++) {
            tooMany.add(role);
        }
        assertRefused(
                send(admin, put(sharing).header("If-Match", "\"0\""), Map.of("roleIds", tooMany)),
                "error.sbp.report_roles_limit");

        var shared =
                send(admin, put(sharing).header("If-Match", "\"0\""), Map.of("roleIds", List.of(userRole, adminRole)));
        assertThat(shared.getStatus()).as(shared.getContentAsString()).isEqualTo(200);
        assertThat((Integer) read(shared, "$.revision")).isEqualTo(1);
        assertThat((List<Integer>) read(shared, "$.roleIds"))
                .containsExactlyInAnyOrder((int) userRole, (int) adminRole);

        var seen = sendGet(reader, BASE + "/" + id);
        assertThat((Boolean) read(seen, "$.mine")).isFalse();
        assertThat((Boolean) read(seen, "$.shared")).isTrue();
        assertThat((String) read(seen, "$.ownerName")).isEqualTo("TEST " + adminLogin);
        assertThat((List<Integer>) read(sendGet(reader, BASE + "?owner=shared"), "$.items[*].id"))
                .contains((int) id);
        assertThat(send(reader, post(BASE), Map.of("name", "TEST свой", "spec", spec("1", "TEST")))
                        .getStatus())
                .as("a person who may only look saves no report")
                .isEqualTo(403);
        assertThat(send(reader, delete(BASE + "/" + id), null).getStatus()).isEqualTo(403);
        assertThat(send(reader, get(sharing), null).getStatus())
                .as("sharing is for the owner with the right to change settings")
                .isEqualTo(403);

        assertThat(send(other, get(BASE + "/" + id), null).getStatus()).isEqualTo(200);
        var refused = send(other, delete(BASE + "/" + id), null);
        assertThat(refused.getStatus()).as("only the owner removes").isEqualTo(403);
        assertThat((String) read(refused, "$.messageKey")).isEqualTo("error.sbp.report_not_owner");
        assertThat(send(other, get(sharing), null).getStatus()).isEqualTo(403);
        var copy = send(other, post(BASE), Map.of("name", "TEST общий " + suffix, "spec", spec("2", "TEST")));
        assertThat(copy.getStatus())
                .as("saving a shared report makes a report of one's own")
                .isEqualTo(201);
        assertThat(((Number) read(copy, "$.id")).longValue()).isNotEqualTo(id);

        var revoked = send(admin, put(sharing).header("If-Match", "\"1\""), Map.of("roleIds", List.of()));
        assertThat(revoked.getStatus()).isEqualTo(200);
        assertThat(send(reader, get(BASE + "/" + id), null).getStatus())
                .as("no roles — the owner's alone again")
                .isEqualTo(404);
    }

    @Test
    @DisplayName("только просмотр: отчёт считается, но не сохраняется; без входа обращения закрыты")
    void rights() throws Exception {
        Session reader = login(readerLogin);
        var counted = send(reader, post(BASE + "/view?lang=ru"), Map.of("spec", spec("1", "TEST")));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        assertThat(mvc.perform(get(BASE)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(post(BASE + "/view")
                                .contentType("application/json")
                                .content("{}"))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isIn(401, 403);
    }

    /** A book of two branches and a file of three rows loaded against it; answers with the number of the book. */
    private long loadedFile(Session admin) throws Exception {
        Map<String, Object> book = new LinkedHashMap<>();
        book.put("name", "Отделение (TEST " + suffix + ")");
        book.put("descr", "TEST");
        book.put("codeLen", 20);
        book.put("codePad", false);
        book.put("nameLen", 100);
        book.put("columns", List.of());
        var made = send(admin, post(REFS), book);
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
        long branches = ((Number) read(made, "$.id")).longValue();
        for (int number = 1; number <= 2; number++) {
            var row = send(
                    admin,
                    post(REFS + "/" + branches + "/rows"),
                    Map.of("code", "F" + number, "name", "TEST отделение " + number + " " + suffix, "vals", Map.of()));
            assertThat(row.getStatus()).as(row.getContentAsString()).isEqualTo(201);
        }

        var request = multipart(LOADS)
                .file(new MockMultipartFile("file", "TEST выгрузка " + suffix + ".xlsx", XLSX, workbook()));
        request.cookie(admin.session(), admin.csrf())
                .header("X-XSRF-TOKEN", admin.csrf().getValue());
        var uploaded = mvc.perform(request).andReturn().getResponse();
        assertThat(uploaded.getStatus()).as(uploaded.getContentAsString()).isEqualTo(201);
        long load = ((Number) read(uploaded, "$.id")).longValue();
        var linked = send(
                admin,
                SbpTestRequests.put(jdbc, LOADS + "/" + load + "/columns"),
                Map.of("columns", List.of(Map.of("letters", "B", "role", "ref:" + branches, "by", "code"))));
        assertThat(linked.getStatus()).as(linked.getContentAsString()).isEqualTo(200);
        var loaded = send(admin, SbpTestRequests.post(jdbc, LOADS + "/" + load + "/load?lang=ru"), null);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(loaded, "$.loaded")).isEqualTo(3);
        return branches;
    }

    /** Three rows of two branches: 10, 20 and 35 on one day of May; the header is two rows tall. */
    private byte[] workbook() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = new Workbook(out, "sbp-test", "1.0");
        Worksheet main = book.newWorksheet(SHEET);
        main.value(0, 0, "TEST свод за месяц");
        main.value(2, 0, "Т/р");
        main.value(2, 1, "Отделение");
        main.value(2, 2, "План " + suffix);
        main.value(2, 4, "Сана");
        main.value(3, 2, "сони " + suffix);
        main.value(3, 3, "суммаси " + suffix);
        main.range(2, 0, 3, 0).merge();
        main.range(2, 1, 3, 1).merge();
        main.range(2, 2, 2, 3).merge();
        main.range(2, 4, 3, 4).merge();
        for (int row = 0; row < 3; row++) {
            main.value(4 + row, 0, row + 1);
            main.value(4 + row, 1, "F" + (row == 1 ? 2 : 1));
            main.value(4 + row, 2, row == 2 ? 35 : 10 * (row + 1));
            main.value(4 + row, 3, row == 2 ? 3500.25 : 1000.5 * (row + 1));
            main.value(4 + row, 4, LocalDate.of(2026, 5, 1));
            main.style(4 + row, 4).format("dd.MM.yyyy").set();
        }
        book.finish();
        return out.toByteArray();
    }

    /** A report of a cut by the period with one measure. */
    private static Map<String, Object> spec(String dim, String measure) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("rows", List.of(Map.of("t", "level", "dim", dim)));
        spec.put("cols", List.of(Map.of("t", "period")));
        spec.put("values", List.of(Map.of("t", "measure", "name", measure, "agg", "sum", "div", 1)));
        spec.put("filters", List.of());
        spec.put("levels", Map.of());
        spec.put("periodKind", "month");
        spec.put("subRows", true);
        spec.put("subCols", true);
        return spec;
    }

    private long roleId(String pcode) {
        return jdbc.sql("select id from md_roles where pcode = :role")
                .param("role", pcode)
                .query(Long.class)
                .single();
    }

    private static void assertRefused(MockHttpServletResponse response, String key) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(422);
        assertThat((String) read(response, "$.messageKey")).isEqualTo(key);
    }

    private void createUser(String login, String role) {
        Long systemId = jdbc.sql("select id from md_users where login = 'system'")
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
                List.of(roleId(role)),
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
