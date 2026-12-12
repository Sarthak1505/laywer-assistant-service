package org.example;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base for integration tests (*IT.java, run by `mvn verify`, needs Docker).
 *
 * The whole application runs: Spring context, security filter chain, controllers, services,
 * repositories, and Flyway migrations against a real PostgreSQL 16 in a Docker container.
 * Only things outside our control (eCourts, WhatsApp) are replaced in each test.
 */
@SpringBootTest(properties = "app.admin.token=" + AbstractIntegrationTest.ADMIN_TOKEN)
@AutoConfigureMockMvc
@Testcontainers
public abstract class AbstractIntegrationTest {

    protected static final String ADMIN_TOKEN = "it-admin-token";

    /** One PostgreSQL per test class; @ServiceConnection points the datasource at it. */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    /** Every test starts from an empty database (the schema itself stays, from Flyway). */
    @AfterEach
    void emptyTheDatabase() {
        jdbc.execute("TRUNCATE lawyer_cases, case_history, legal_cases, lawyers CASCADE");
    }

    protected int count(String table) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }
}
