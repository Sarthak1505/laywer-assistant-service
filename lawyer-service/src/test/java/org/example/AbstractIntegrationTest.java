package org.example;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base for integration tests (*IT.java, run by `mvn verify`, needs Docker).
 *
 * The whole application runs: Spring context, security filter chain, controllers, services,
 * repositories, and Flyway migrations against a real PostgreSQL 16 in a Docker container.
 * Only things outside our control (eCourts, WhatsApp) are replaced in each test.
 */
// app.jobs.enabled=false: no background worker; job tests drive JobWorker themselves
@SpringBootTest(properties = {"app.admin.token=" + AbstractIntegrationTest.ADMIN_TOKEN, "app.jobs.enabled=false"})
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    protected static final String ADMIN_TOKEN = "it-admin-token";

    /**
     * ONE PostgreSQL for all integration tests, started once and stopped when the JVM exits.
     * Not one per class (@Testcontainers/@Container): Spring caches application contexts across
     * classes, and a cached context would keep pointing at the previous class's stopped container
     * (the test then hangs waiting for a database connection). @ServiceConnection points the datasource at it.
     */
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    /** Every test starts from an empty database (the schema itself stays, from Flyway). */
    @AfterEach
    void emptyTheDatabase() {
        jdbc.execute("TRUNCATE lawyer_cases, case_history, legal_cases, lawyers, scrape_runs CASCADE");
    }

    protected int count(String table) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }
}
