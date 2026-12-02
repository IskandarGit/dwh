package com.smartup24.cms.instance.sbp.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.smartup24.cms.instance.config.idempotency.IdempotencyFilter;
import com.smartup24.cms.instance.kauth.api.KauthPref;
import com.smartup24.cms.instance.md.service.MdUserService;
import com.smartup24.cms.instance.sbp.SbpTestRequests;
import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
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

/**
 * HTTP check of the formats of reports: everyone who opens reports reads the formats and the one in force; only a
 * person with the right "format" chooses the one in force and saves formats under names. Only TEST data.
 */
class SbpReportFormatControllerTest extends EmbeddedPostgresTest {

    private static final String BASE = "/api/v1/sbp/reports/formats";
    private static final String ACTIVE = BASE + "/active";
    private static final String PASSWORD = "StrongPassword2026!";
    private static final String IF_MATCH = "If-Match";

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
        adminLogin = "sbp-fmt-admin-" + suffix;
        readerLogin = "sbp-fmt-reader-" + suffix;
        createUser(adminLogin, "admin");
        createUser(readerLogin, "user");
    }

    @Test
    @DisplayName(
            "виды читает каждый, кто открывает отчёты: три готовых вида программы, действующий вид, право менять — только с правом «Оформление отчётов»")
    void everyoneReadsOnlyTheRightChanges() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);

        var seen = send(reader, get(BASE), null);
        assertThat(seen.getStatus()).as(seen.getContentAsString()).isEqualTo(200);
        assertThat((List<String>) read(seen, "$.presets[*].id")).containsExactly("std", "sb", "bw");
        assertThat((Boolean) read(seen, "$.canEdit")).isFalse();
        assertThat(seen.getHeader("ETag")).isNotNull();
        assertThat((Integer) read(seen, "$.presets[0].format.size")).isEqualTo(13);
        assertThat((String) read(seen, "$.presets[0].format.parts.grand.fill")).isEqualTo("#DCE6F5");
        assertThat((String) read(seen, "$.presets[1].format.grid")).isEqualTo("full");
        // A part says only what it sets: what is not said is absent, not "no".
        assertThat((Map<String, Object>) read(seen, "$.presets[0].format.parts.grand"))
                .containsOnlyKeys("fill", "bold");
        assertThat((Map<String, Object>) read(seen, "$.presets[0].format.parts.row"))
                .isEmpty();

        var mine = send(admin, get(BASE), null);
        assertThat((Boolean) read(mine, "$.canEdit")).isTrue();
        int revision = read(mine, "$.revision");

        Map<String, Object> body = Map.of("name", "TEST вид " + suffix, "format", Map.of("size", 16));
        assertThat(send(reader, post(BASE), body).getStatus()).isEqualTo(403);
        var refused = send(reader, put(ACTIVE).header(IF_MATCH, "\"" + revision + "\""), Map.of("id", "sb"));
        assertThat(refused.getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(BASE)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat((Integer) read(send(admin, get(BASE), null), "$.revision")).isEqualTo(revision);
    }

    @Test
    @DisplayName(
            "вид сохраняется под названием и сразу действует: новое название — новый вид, то же — запись поверх; чужое отбрасывается, недостающее берётся из стандартного; его видит второй пользователь")
    void savesUnderANameAndPutsInForce() throws Exception {
        Session admin = login(adminLogin);
        Session reader = login(readerLogin);
        int revision = read(send(admin, get(BASE), null), "$.revision");
        String name = "TEST вид " + suffix;
        try {
            assertRefused(send(admin, post(BASE), Map.of("format", Map.of())), "error.sbp.report_format_name_required");
            assertRefused(send(admin, post(BASE), Map.of("name", "   ")), "error.sbp.report_format_name_required");
            assertRefused(
                    send(admin, post(BASE), Map.of("name", "T".repeat(41))), "error.sbp.report_format_name_too_long");

            Map<String, Object> format = new LinkedHashMap<>();
            format.put("size", 16);
            format.put("font", "comic");
            format.put("gridColor", "red");
            format.put("parts", Map.of("grand", Map.of("fill", "#fff2cc"), "nowhere", Map.of("fill", "#FFFFFF")));
            format.put("measures", Map.of("m:TEST|sum|1", Map.of("width", 9000, "dec", 1)));
            var saved = send(admin, post(BASE), Map.of("name", "  " + name + "  ", "format", format));
            assertThat(saved.getStatus()).as(saved.getContentAsString()).isEqualTo(201);
            String id = read(saved, "$.active");
            assertThat(id).startsWith("u:");
            assertThat((Integer) read(saved, "$.revision")).isEqualTo(revision + 1);
            String mine = "$.saved[?(@.id == '" + id + "')]";
            assertThat((List<String>) read(saved, mine + ".name")).containsExactly(name);
            assertThat((List<Integer>) read(saved, mine + ".format.size")).containsExactly(16);
            assertThat((List<Integer>) read(saved, mine + ".format.rowH"))
                    .as("from the standard")
                    .containsExactly(30);
            assertThat((List<String>) read(saved, mine + ".format.font"))
                    .as("not a font")
                    .containsExactly("std");
            assertThat((List<String>) read(saved, mine + ".format.gridColor"))
                    .as("not a colour")
                    .containsExactly("#E3E7ED");
            assertThat((List<Map<String, Object>>) read(saved, mine + ".format.parts.grand"))
                    .as("a part stands as it is said: nothing is laid into it")
                    .containsExactly(Map.of("fill", "#FFF2CC"));
            assertThat((List<String>) read(saved, mine + ".format.parts.head.fill"))
                    .containsExactly("#EEF2F7");
            assertThat((List<Object>) read(saved, mine + ".format.parts.nowhere"))
                    .isEmpty();
            assertThat((List<Integer>) read(saved, mine + ".format.measures['m:TEST|sum|1'].width"))
                    .containsExactly(600);

            // The other person sees the format in force and cannot change it.
            var seen = send(reader, get(BASE), null);
            assertThat((String) read(seen, "$.active")).isEqualTo(id);
            assertThat((List<String>) read(seen, mine + ".name")).containsExactly(name);
            assertThat((Boolean) read(seen, "$.canEdit")).isFalse();

            // The same name in other letters writes over the same format.
            var again = send(
                    admin, post(BASE), Map.of("name", name.toUpperCase(Locale.ROOT), "format", Map.of("size", 18)));
            assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(201);
            assertThat((String) read(again, "$.active")).isEqualTo(id);
            assertThat((List<Integer>) read(again, mine + ".format.size")).containsExactly(18);
            assertThat((List<String>) read(again, mine + ".format.parts.grand.fill"))
                    .containsExactly("#DCE6F5");
            assertThat(((List<?>) read(again, "$.saved[?(@.id == '" + id + "')]")))
                    .hasSize(1);
        } finally {
            backToStandard(admin);
        }
    }

    @Test
    @DisplayName(
            "действующий вид выбирается от версии, которую человек видел: без версии — 428, с устаревшей — 409; вид, которого нет, — 404")
    void choosesFromTheRevisionSeen() throws Exception {
        Session admin = login(adminLogin);
        try {
            int revision = read(send(admin, get(BASE), null), "$.revision");

            assertThat(send(admin, put(ACTIVE), Map.of("id", "sb")).getStatus()).isEqualTo(428);
            var chosen = send(admin, put(ACTIVE).header(IF_MATCH, "\"" + revision + "\""), Map.of("id", "sb"));
            assertThat(chosen.getStatus()).as(chosen.getContentAsString()).isEqualTo(200);
            assertThat((String) read(chosen, "$.active")).isEqualTo("sb");
            assertThat((Integer) read(chosen, "$.revision")).isEqualTo(revision + 1);
            assertThat(chosen.getHeader("ETag")).isEqualTo("\"" + (revision + 1) + "\"");

            var stale = send(admin, put(ACTIVE).header(IF_MATCH, "\"" + revision + "\""), Map.of("id", "bw"));
            assertThat(stale.getStatus()).as(stale.getContentAsString()).isEqualTo(409);
            assertThat((String) read(send(admin, get(BASE), null), "$.active")).isEqualTo("sb");

            String current = "\"" + (revision + 1) + "\"";
            for (String id : List.of("nope", "u:999999999", "u:x", "")) {
                var missing = send(admin, put(ACTIVE).header(IF_MATCH, current), Map.of("id", id));
                assertThat(missing.getStatus())
                        .as(id + ": " + missing.getContentAsString())
                        .isEqualTo(404);
                assertThat((String) read(missing, "$.messageKey")).isEqualTo("error.sbp.report_format_not_found");
            }
            assertThat((Integer) read(send(admin, get(BASE), null), "$.revision"))
                    .isEqualTo(revision + 1);
        } finally {
            backToStandard(admin);
        }
    }

    /** Leaves the standard format in force: the other tests of the base count on it. */
    private void backToStandard(Session admin) throws Exception {
        int revision = read(send(admin, get(BASE), null), "$.revision");
        var back = send(admin, put(ACTIVE).header(IF_MATCH, "\"" + revision + "\""), Map.of("id", "std"));
        assertThat(back.getStatus()).as(back.getContentAsString()).isEqualTo(200);
        assertThat((String) read(back, "$.active")).isEqualTo("std");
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

    private static <T> T read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(StandardCharsets.UTF_8), path);
    }

    private static String json(Object value) {
        return new ObjectMapper().writeValueAsString(value);
    }
}
