package com.smartup24.cms.instance.sbp.merge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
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
import java.time.LocalDate;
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
 * HTTP check of merging two reference books that list the same things under different codes: the pair is offered,
 * the preview tells what will happen, and after the merge the loads, the saved report and the third book point at
 * the book that stays while every number of the reports is what it was. Only TEST data.
 */
class SbpRefMergeTest extends EmbeddedPostgresTest {

    private static final String REFS = "/api/v1/sbp/refs";
    private static final String LOADS = "/api/v1/sbp/loads";
    private static final String REPORTS = "/api/v1/sbp/reports";
    private static final String MERGE = "/api/v1/sbp/ref-merge";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String ROWS = "$.table.lines[?(@.kind == 'row')]";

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

    /** The two books of districts, the book of offices that points at both, and their roles. */
    private record Books(long shortId, long longId, long offices, Number issuedRole, Number borrowerRole) {}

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
        adminLogin = "sbp-merge-admin-" + suffix;
        readerLogin = "sbp-merge-reader-" + suffix;
        createUser(adminLogin, "chief_admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName(
            "два справочника становятся одним с двумя видами кода: загрузки, отчёт, роли и ссылки переходят, числа те же")
    void twoBooksBecomeOneWithTwoKindsOfCode() throws Exception {
        Session admin = login(adminLogin);
        Books books = books(admin);
        long load = loadedFile(admin, books);
        String measure = "сони " + suffix;
        String issued = books.shortId() + ":" + books.issuedRole();
        String borrowerBefore = books.longId() + ":" + books.borrowerRole();
        String borrowerAfter = books.shortId() + ":" + books.borrowerRole();

        // The rows of a report go by their names in the alphabet: the second district stands before the first.
        var byIssued = screen(admin, spec(issued, measure));
        assertThat((List<Number>) read(byIssued, ROWS + ".cells[1][0]")).containsExactly(20.0, 45.0);
        var byBorrower = screen(admin, spec(borrowerBefore, measure));
        assertThat((List<List<String>>) read(byBorrower, ROWS + ".labels"))
                .containsExactly(List.of("TEST район два " + suffix), List.of("TEST район один " + suffix));
        assertThat((List<Number>) read(byBorrower, ROWS + ".cells[1][0]")).containsExactly(55.0, 10.0);

        Map<String, Object> saved = spec(borrowerBefore, measure);
        saved.put("filters", List.of(Map.of("t", "level", "dim", borrowerBefore, "codes", List.of("0102"))));
        var kept = send(admin, post(REPORTS), Map.of("name", "TEST по заёмщику " + suffix, "spec", saved));
        assertThat(kept.getStatus()).as(kept.getContentAsString()).isLessThan(300);
        long reportId = ((Number) read(kept, "$.id")).longValue();

        var pairs = sendGet(admin, MERGE + "/pairs");
        String mine = "$.items[?(@.a.id == " + books.shortId() + " && @.b.id == " + books.longId() + ")]";
        assertThat((List<String>) read(pairs, mine + ".how")).containsExactly("link");
        assertThat((List<Integer>) read(pairs, mine + ".recommendedKeepId"))
                .as("the book whose every row finds a pair in the other one is taken in; the other stays")
                .containsExactly((int) books.shortId());
        assertThat((List<Integer>) read(pairs, mine + ".keepA.paired")).containsExactly(2);
        assertThat((List<Integer>) read(pairs, mine + ".keepA.carried")).containsExactly(0);
        assertThat((List<Integer>) read(pairs, mine + ".keepB.carried")).containsExactly(1);
        assertThat((List<?>) read(
                        pairs, "$.items[?(@.a.id == " + books.shortId() + " && @.b.id == " + books.offices() + ")]"))
                .as("offices point at districts many to one: not the same things")
                .isEmpty();

        Map<String, Object> pair = Map.of("keepId", books.shortId(), "absorbId", books.longId());
        var preview = send(admin, post(MERGE + "/preview"), pair);
        assertThat(preview.getStatus()).as(preview.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) read(preview, "$.possible")).isTrue();
        assertThat((Integer) read(preview, "$.paired")).isEqualTo(2);
        assertThat((Integer) read(preview, "$.keptWithCode")).isEqualTo(2);
        assertThat((Integer) read(preview, "$.keptWithout")).isEqualTo(1);
        assertThat((Integer) read(preview, "$.carriedCount")).isZero();
        assertThat((Integer) read(preview, "$.usage.loads")).isEqualTo(1);
        assertThat((Integer) read(preview, "$.usage.reports")).isEqualTo(1);
        assertThat((List<String>) read(preview, "$.usage.bookColumns"))
                .containsExactly("«TEST Офис " + suffix + "» · «Район B»");
        assertThat((List<String>) read(preview, "$.roles[*].name")).containsExactly("TEST заёмщика");
        assertThat((String) read(sendGet(admin, REFS + "/" + books.longId()), "$.name"))
                .as("a preview changes nothing")
                .isEqualTo("TEST Район (код B) " + suffix);

        Session reader = login(readerLogin);
        assertThat(send(reader, post(MERGE + "/apply"), merge(admin, books, "Код B", null))
                        .getStatus())
                .as("a person who may only look merges nothing")
                .isEqualTo(403);
        assertThat(send(
                                admin,
                                post(MERGE + "/apply"),
                                Map.of("keepId", books.shortId(), "absorbId", books.shortId(), "kindName", "x"))
                        .getStatus())
                .as("a book is not merged with itself")
                .isEqualTo(409);
        var unnamed = send(admin, post(MERGE + "/apply"), merge(admin, books, " ", null));
        assertThat(unnamed.getStatus()).as(unnamed.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(unnamed, "$.errors[*].messageKey"))
                .containsExactly("error.sbp.merge_kind_name_required");
        Map<String, Object> stale = new LinkedHashMap<>(merge(admin, books, "Код B", null));
        stale.put("keepVersion", 0);
        assertThat(send(admin, post(MERGE + "/apply"), stale).getStatus())
                .as("the book has moved on")
                .isEqualTo(409);

        var merged = send(admin, post(MERGE + "/apply"), merge(admin, books, "Код B", "TEST Район " + suffix));
        assertThat(merged.getStatus()).as(merged.getContentAsString()).isEqualTo(200);
        assertThat((String) read(merged, "$.ref.name")).isEqualTo("TEST Район " + suffix);
        assertThat((Integer) read(merged, "$.paired")).isEqualTo(2);
        assertThat((Integer) read(merged, "$.carried")).isZero();
        assertThat((Integer) read(merged, "$.columnsHidden"))
                .as("the link of the kept book to the absorbed one, and the repeat link of the offices")
                .isEqualTo(2);
        assertThat((Integer) read(merged, "$.rolesMoved")).isEqualTo(1);
        assertThat((List<String>) read(merged, "$.ref.roles[*].name"))
                .containsExactly("TEST офиса", "TEST выдачи", "TEST заёмщика");
        Number kind = ((List<Number>) read(merged, "$.ref.columns[?(@.type == 'code')].id")).getFirst();
        assertThat((List<String>) read(merged, "$.ref.columns[?(@.type == 'code')].name"))
                .containsExactly("Код B");
        assertThat((List<Boolean>) read(merged, "$.ref.columns[?(@.name == 'Код (B)')].hidden"))
                .containsExactly(true);

        var rows = sendGet(admin, REFS + "/" + books.shortId() + "/rows?limit=50");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '1')].vals." + kind))
                .containsExactly("0101");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '2')].vals." + kind))
                .containsExactly("0102");
        assertThat((List<Object>) read(rows, "$.items[?(@.code == '9')].vals." + kind))
                .isEmpty();
        assertThat((Boolean) read(sendGet(admin, REFS + "/" + books.longId()), "$.archived"))
                .as("the absorbed book goes to the archive with everything it held")
                .isTrue();

        var offices = sendGet(admin, REFS + "/" + books.offices());
        assertThat((List<Boolean>) read(offices, "$.columns[?(@.name == 'Район B')].hidden"))
                .as("the offices now have two links to one book holding the same: one of them is hidden")
                .containsExactly(true);
        assertThat((List<Integer>) read(offices, "$.columns[*].targetRefId")).containsOnly((int) books.shortId());

        List<Map<String, Object>> columns = jdbc.sql(
                        "select c ->> 'letters' as letters, c ->> 'role' as role, coalesce(c ->> 'kind', '') as kind"
                                + " from sbp_loads l, jsonb_array_elements(l.columns) c"
                                + " where l.id = :id and c ->> 'role' like 'ref:%' order by 1")
                .param("id", load)
                .query()
                .listOfRows();
        assertThat(columns)
                .as("the column of long codes points at the kept book by the new kind of code, in its old role")
                .containsExactly(
                        Map.of("letters", "B", "role", "ref:" + issued, "kind", ""),
                        Map.of("letters", "C", "role", "ref:" + borrowerAfter, "kind", String.valueOf(kind)));

        var issuedAfter = screen(admin, spec(issued, measure));
        assertThat((List<Number>) read(issuedAfter, ROWS + ".cells[1][0]")).containsExactly(20.0, 45.0);
        var borrowerNow = screen(admin, spec(borrowerAfter, measure));
        assertThat((List<List<String>>) read(borrowerNow, ROWS + ".labels"))
                .containsExactly(List.of("TEST район два " + suffix), List.of("TEST район один " + suffix));
        assertThat((List<Number>) read(borrowerNow, ROWS + ".cells[1][0]"))
                .as("every number is what it was before the merge")
                .containsExactly(55.0, 10.0);
        assertThat((List<String>) read(borrowerNow, "$.fields[?(@.t == 'level')].dim"))
                .as("the fields of the districts are of the kept book: none of the book taken away is left")
                .contains(issued, borrowerAfter)
                .noneMatch(dim -> dim.equals(String.valueOf(books.longId())) || dim.startsWith(books.longId() + ":"));

        var report = sendGet(admin, REPORTS + "/" + reportId);
        assertThat((String) read(report, "$.spec.rows[0].dim")).isEqualTo(borrowerAfter);
        assertThat((String) read(report, "$.spec.filters[0].dim")).isEqualTo(borrowerAfter);
        assertThat((List<String>) read(report, "$.spec.filters[0].codes"))
                .as("the filter keeps the same row under the code it has in the kept book")
                .containsExactly("2");
        var reportNow = screen(admin, read(report, "$.spec"));
        assertThat((List<Number>) read(reportNow, ROWS + ".cells[1][0]")).containsExactly(55.0);

        assertThat((List<?>) read(sendGet(admin, MERGE + "/pairs"), mine))
                .as("the pair is no more")
                .isEmpty();
    }

    @Test
    @DisplayName(
            "строки без пары переносятся отдельными строками; строка, которую перенести нельзя, названа и останавливает объединение")
    void rowsWithoutAPairAreCarriedOrStopTheMerge() throws Exception {
        Session admin = login(adminLogin);
        Books books = books(admin);

        Map<String, Object> reverse = Map.of("keepId", books.longId(), "absorbId", books.shortId());
        var preview = send(admin, post(MERGE + "/preview"), reverse);
        assertThat((Integer) read(preview, "$.carriedCount")).isEqualTo(1);
        assertThat((List<String>) read(preview, "$.carried[*].code")).containsExactly("9");
        assertThat((Boolean) read(preview, "$.possible")).isTrue();

        var clash = send(admin, post(REFS + "/" + books.longId() + "/rows"), row("9", "TEST чужая девятка", Map.of()));
        assertThat(clash.getStatus()).as(clash.getContentAsString()).isEqualTo(201);
        var stopped = send(admin, post(MERGE + "/preview"), reverse);
        assertThat((Boolean) read(stopped, "$.possible")).isFalse();
        assertThat((List<String>) read(stopped, "$.blocked[*].why")).containsExactly("code_taken");
        Map<String, Object> request = new LinkedHashMap<>(reverse);
        request.put("kindName", "Код A");
        var refused = send(admin, post(MERGE + "/apply"), request);
        assertThat(refused.getStatus()).as(refused.getContentAsString()).isEqualTo(409);
        assertThat((String) read(refused, "$.messageKey")).isEqualTo("error.sbp.merge_blocked");
        assertThat((Boolean) read(sendGet(admin, REFS + "/" + books.shortId()), "$.archived"))
                .as("a refused merge changes nothing")
                .isFalse();

        Long rowId = jdbc.sql("select id from sbp_ref_rows where ref_id = :ref and code = '9'")
                .param("ref", books.longId())
                .query(Long.class)
                .single();
        var removed = send(admin, SbpTestRequests.delete(jdbc, REFS + "/" + books.longId() + "/rows/" + rowId), null);
        assertThat(removed.getStatus()).as(removed.getContentAsString()).isLessThan(300);

        var merged = send(admin, post(MERGE + "/apply"), request);
        assertThat(merged.getStatus()).as(merged.getContentAsString()).isEqualTo(200);
        assertThat((Integer) read(merged, "$.carried")).isEqualTo(1);
        Number kind = ((List<Number>) read(merged, "$.ref.columns[?(@.type == 'code')].id")).getFirst();
        var rows = sendGet(admin, REFS + "/" + books.longId() + "/rows?limit=50");
        assertThat((List<String>) read(rows, "$.items[*].code")).containsExactlyInAnyOrder("0101", "0102", "9");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '9')].vals." + kind))
                .as("the carried row goes by its own code in the new kind too")
                .containsExactly("9");
        assertThat((List<String>) read(rows, "$.items[?(@.code == '0102')].vals." + kind))
                .containsExactly("2");
        assertThat((List<String>) read(merged, "$.ref.roles[*].name"))
                .as("the kept book had no name of the main role: it takes the one of the absorbed book")
                .containsExactly("TEST офиса", "TEST выдачи", "TEST заёмщика");

        var taken = send(
                admin,
                post(REFS + "/" + books.longId() + "/rows"),
                row("0103", "TEST район три", Map.of(String.valueOf(kind), "2")));
        assertThat(taken.getStatus()).as(taken.getContentAsString()).isEqualTo(422);
        assertThat((List<String>) read(taken, "$.errors[*].messageKey"))
                .as("a code of a kind belongs to one row of the book")
                .containsExactly("error.sbp.val_code_taken");
    }

    /** Short codes 1, 2 and 9; long codes 0101 and 0102 that are the rows 1 and 2; offices that point at both. */
    private Books books(Session admin) throws Exception {
        long shortId = createRef(admin, "TEST Район (код A) " + suffix, 3, List.of());
        long longId = createRef(admin, "TEST Район (код B) " + suffix, 4, List.of(column("Код (A)", shortId)));
        Number toShort = read(sendGet(admin, REFS + "/" + longId), "$.columns[0].id");
        Number revision = read(sendGet(admin, REFS + "/" + shortId), "$.lockVersion");
        Map<String, Object> roles = new LinkedHashMap<>();
        roles.put("enabled", true);
        roles.put("mainName", "TEST офиса");
        roles.put("added", List.of(Map.of("name", "TEST выдачи")));
        Map<String, Object> shortBook = book("TEST Район (код A) " + suffix, 3, List.of(column("Код (B)", longId)));
        shortBook.put("lockVersion", revision);
        shortBook.put("roles", roles);
        var changed = send(admin, put(REFS + "/" + shortId), shortBook);
        assertThat(changed.getStatus()).as(changed.getContentAsString()).isEqualTo(200);
        Number toLong = read(changed, "$.columns[0].id");
        Number issuedRole = read(changed, "$.roles[1].id");
        var withRole = send(admin, post(REFS + "/" + longId + "/roles"), Map.of("name", "TEST заёмщика"));
        assertThat(withRole.getStatus()).as(withRole.getContentAsString()).isEqualTo(201);
        Number borrowerRole = read(withRole, "$.roles[1].id");

        long one = addRow(admin, shortId, row("1", "TEST район один " + suffix, Map.of()));
        long two = addRow(admin, shortId, row("2", "TEST район два " + suffix, Map.of()));
        addRow(admin, shortId, row("9", "9", Map.of()));
        addRow(admin, longId, row("0101", "TEST район один " + suffix, Map.of(String.valueOf(toShort), "1")));
        addRow(admin, longId, row("0102", "TEST район два " + suffix, Map.of(String.valueOf(toShort), "2")));
        // The rows of the short book were made before the long book had rows to point at: the link is set now.
        setLink(admin, shortId, one, row("1", "TEST район один " + suffix, Map.of(String.valueOf(toLong), "0101")));
        setLink(admin, shortId, two, row("2", "TEST район два " + suffix, Map.of(String.valueOf(toLong), "0102")));

        long offices = createRef(
                admin, "TEST Офис " + suffix, 5, List.of(column("Район A", shortId), column("Район B", longId)));
        var card = sendGet(admin, REFS + "/" + offices);
        Number districtA = read(card, "$.columns[0].id");
        Number districtB = read(card, "$.columns[1].id");
        addRow(
                admin,
                offices,
                row("O1", "TEST офис 1", Map.of(String.valueOf(districtA), "1", String.valueOf(districtB), "0101")));
        addRow(
                admin,
                offices,
                row("O2", "TEST офис 2", Map.of(String.valueOf(districtA), "2", String.valueOf(districtB), "0102")));
        addRow(admin, offices, row("O3", "TEST офис 3", Map.of(String.valueOf(districtB), "0102")));
        // Several offices stand in one district: the books of offices and of districts are not the same things.
        for (int office = 4; office <= 6; office++) {
            String a = office == 5 ? "2" : "1";
            String b = office == 5 ? "0102" : "0101";
            addRow(
                    admin,
                    offices,
                    row(
                            "O" + office,
                            "TEST офис " + office,
                            Map.of(String.valueOf(districtA), a, String.valueOf(districtB), b)));
        }
        return new Books(shortId, longId, offices, issuedRole, borrowerRole);
    }

    private void setLink(Session s, long refId, long rowId, Map<String, Object> row) throws Exception {
        var response = send(s, SbpTestRequests.put(jdbc, REFS + "/" + refId + "/rows/" + rowId), row);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
    }

    /** Three rows: the district of issue by short codes, the district of the borrower by long ones, a count. */
    private long loadedFile(Session admin, Books books) throws Exception {
        var request = multipart(LOADS)
                .file(new MockMultipartFile("file", "TEST выдача " + suffix + ".xlsx", XLSX, workbook()));
        request.cookie(admin.session(), admin.csrf())
                .header("X-XSRF-TOKEN", admin.csrf().getValue());
        var uploaded = mvc.perform(request).andReturn().getResponse();
        assertThat(uploaded.getStatus()).as(uploaded.getContentAsString()).isEqualTo(201);
        long load = ((Number) read(uploaded, "$.id")).longValue();
        var linked = send(
                admin,
                SbpTestRequests.put(jdbc, LOADS + "/" + load + "/columns"),
                Map.of(
                        "columns",
                        List.of(
                                Map.of(
                                        "letters",
                                        "B",
                                        "role",
                                        "ref:" + books.shortId() + ":" + books.issuedRole(),
                                        "by",
                                        "code"),
                                Map.of(
                                        "letters",
                                        "C",
                                        "role",
                                        "ref:" + books.longId() + ":" + books.borrowerRole(),
                                        "by",
                                        "code"))));
        assertThat(linked.getStatus()).as(linked.getContentAsString()).isEqualTo(200);
        var loaded = send(admin, SbpTestRequests.post(jdbc, LOADS + "/" + load + "/load?lang=ru"), null);
        assertThat(loaded.getStatus()).as(loaded.getContentAsString()).isEqualTo(201);
        assertThat((Integer) read(loaded, "$.loaded")).isEqualTo(3);
        return load;
    }

    private byte[] workbook() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Workbook book = new Workbook(out, "sbp-test", "1.0");
        Worksheet main = book.newWorksheet("TEST выдача");
        main.value(0, 0, "TEST выдача за месяц");
        main.value(2, 0, "Т/р");
        main.value(2, 1, "Выдан (TEST A)");
        main.value(2, 2, "Заёмщик (TEST B)");
        main.value(2, 3, "План " + suffix);
        main.value(2, 5, "Сана");
        main.value(3, 3, "сони " + suffix);
        main.value(3, 4, "суммаси " + suffix);
        main.range(2, 0, 3, 0).merge();
        main.range(2, 1, 3, 1).merge();
        main.range(2, 2, 3, 2).merge();
        main.range(2, 3, 2, 4).merge();
        main.range(2, 5, 3, 5).merge();
        String[][] districts = {{"1", "0101"}, {"2", "0102"}, {"1", "0102"}};
        int[] counts = {10, 20, 35};
        for (int row = 0; row < 3; row++) {
            main.value(4 + row, 0, row + 1);
            main.value(4 + row, 1, districts[row][0]);
            main.value(4 + row, 2, districts[row][1]);
            main.value(4 + row, 3, counts[row]);
            main.value(4 + row, 4, 1000.5 * (row + 1));
            main.value(4 + row, 5, LocalDate.of(2026, 5, 1));
            main.style(4 + row, 5).format("dd.MM.yyyy").set();
        }
        book.finish();
        return out.toByteArray();
    }

    private MockHttpServletResponse screen(Session admin, Object spec) throws Exception {
        var counted = send(admin, post(REPORTS + "/view?lang=ru"), Map.of("spec", spec));
        assertThat(counted.getStatus()).as(counted.getContentAsString()).isEqualTo(200);
        return counted;
    }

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

    /** A merge of the long book into the short one, from the revisions the two books have now. */
    private Map<String, Object> merge(Session admin, Books books, String kindName, String name) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("keepId", books.shortId());
        request.put("absorbId", books.longId());
        request.put("keepVersion", read(sendGet(admin, REFS + "/" + books.shortId()), "$.lockVersion"));
        request.put("absorbVersion", read(sendGet(admin, REFS + "/" + books.longId()), "$.lockVersion"));
        request.put("kindName", kindName);
        request.put("name", name);
        return request;
    }

    private long createRef(Session s, String name, int codeLen, List<Map<String, Object>> columns) throws Exception {
        var response = send(s, post(REFS), book(name, codeLen, columns));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return ((Number) read(response, "$.id")).longValue();
    }

    private static Map<String, Object> book(String name, int codeLen, List<Map<String, Object>> columns) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("descr", "TEST");
        body.put("codeLen", codeLen);
        body.put("codePad", false);
        body.put("nameLen", 100);
        body.put("columns", columns);
        return body;
    }

    private static Map<String, Object> column(String name, long targetRefId) {
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("name", name);
        column.put("type", "ref");
        column.put("targetRefId", targetRefId);
        column.put("required", false);
        return column;
    }

    private static Map<String, Object> row(String code, String name, Map<String, Object> vals) {
        return Map.of("code", code, "name", name, "vals", vals);
    }

    private long addRow(Session s, long refId, Map<String, Object> row) throws Exception {
        var response = send(s, post(REFS + "/" + refId + "/rows"), row);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return ((Number) read(response, "$.id")).longValue();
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
