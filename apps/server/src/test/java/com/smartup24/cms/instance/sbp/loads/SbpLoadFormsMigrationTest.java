package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartup24.cms.instance.support.EmbeddedPostgresTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Migration V245 on a database that already has loaded loads: the statements that give every such load its form
 * must run without an actor of the audit trigger, for a migration has none. Found on the stand, where the first
 * run of V245 was refused with audit_actor_missing.
 */
class SbpLoadFormsMigrationTest extends EmbeddedPostgresTest {

    private static final String SCRIPT = "db/migration/V245__sbp_load_forms.sql";

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void loadedLoadsGetTheirFormWithoutAnActor() throws IOException {
        List<String> backfill = backfill();
        assertThat(backfill).as("the statements of V245 that fill form_no").hasSizeGreaterThanOrEqualTo(3);

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.sql("select set_config('app.user_id', (select min(id)::text from md_users), true)")
                    .query(String.class)
                    .single();
            long id = jdbc.sql("""
                    insert into sbp_loads (status, file_name, file_sha256, file_size, sheets, loaded_at, form_no,
                                           created_by, modified_by)
                    values ('loaded', 'TEST backfill.xlsx', repeat('0', 64), 1, '[]'::jsonb, now(), 0, 'test', 'test')
                    returning id
                    """).query(Long.class).single();
            // A migration runs with no actor at all.
            jdbc.sql("select set_config('app.user_id', '', true)")
                    .query(String.class)
                    .single();

            for (String statement : backfill) {
                jdbc.sql(statement).update();
            }

            assertThat(jdbc.sql("select form_no from sbp_loads where id = :id")
                            .param("id", id)
                            .query(Long.class)
                            .single())
                    .isEqualTo(id);
            assertThat(jdbc.sql("select tgenabled::text from pg_trigger where tgname = 'sbp_loads_audit_trg'")
                            .query(String.class)
                            .single())
                    .as("the audit trigger is back on")
                    .isEqualTo("O");
            status.setRollbackOnly();
        });
    }

    /** The statements of the script from the one that puts the audit trigger aside to the one that brings it back. */
    private static List<String> backfill() throws IOException {
        String text = new ClassPathResource(SCRIPT).getContentAsString(StandardCharsets.UTF_8);
        List<String> found = new ArrayList<>();
        boolean inside = false;
        for (String raw : text.replaceAll("(?m)--.*$", "").split(";")) {
            String statement = raw.strip();
            if (statement.contains("disable trigger sbp_loads_audit_trg")) {
                inside = true;
            }
            if (inside) {
                found.add(statement);
            }
            if (statement.contains("enable trigger sbp_loads_audit_trg")) {
                break;
            }
        }
        return found;
    }
}
