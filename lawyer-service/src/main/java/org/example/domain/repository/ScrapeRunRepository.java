package org.example.domain.repository;

import org.example.domain.entity.enums.RunType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * scrape_runs: which scheduled runs have started, and whether the morning report was built.
 * Two columns of bookkeeping, so plain SQL rather than an entity.
 */
@Repository
public class ScrapeRunRepository {

    public record StartedRun(RunType runType, LocalDate runDate) {
    }

    private final JdbcTemplate jdbc;

    public ScrapeRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Records the run's start. True only the first time: that caller enqueues the run. */
    public boolean markStarted(RunType runType, LocalDate runDate, Instant now) {
        return jdbc.update("INSERT INTO scrape_runs (run_type, run_date, started_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                runType.name(), runDate, Timestamp.from(now)) == 1;
    }

    /** Runs of this type whose report hasn't been built yet. */
    public List<StartedRun> unreported(RunType runType) {
        return jdbc.query("SELECT run_type, run_date FROM scrape_runs WHERE run_type = ? AND reported_at IS NULL ORDER BY run_date",
                (rs, i) -> new StartedRun(RunType.valueOf(rs.getString(1)), rs.getObject(2, LocalDate.class)),
                runType.name());
    }

    public void markReported(RunType runType, LocalDate runDate, Instant now) {
        jdbc.update("UPDATE scrape_runs SET reported_at = ? WHERE run_type = ? AND run_date = ?",
                Timestamp.from(now), runType.name(), runDate);
    }
}
