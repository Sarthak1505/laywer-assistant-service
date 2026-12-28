package org.example.service.jobs;

import org.example.config.AppProperties;
import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.RunType;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * When the night, morning and Sunday discovery runs happen (application.yml, app.jobs), in Indian time.
 * Pure arithmetic over the configured windows: no database, no clock of its own.
 */
@Component
public class JobSchedule {

    /** A run whose window is open now: its court day and when no new job may start. */
    public record ActiveRun(RunType runType, LocalDate runDate, Instant deadline) {
    }

    private final Map<RunType, AppProperties.Window> windows;

    public JobSchedule(AppProperties properties) {
        this.windows = Map.of(RunType.NIGHT, properties.jobs().night(), RunType.MORNING, properties.jobs().morning(),
                RunType.DISCOVERY, properties.jobs().discovery());
    }

    /**
     * The run whose window contains {@code now}, if any. Yesterday is checked too, so a window
     * that crosses midnight (night 23:00 + 2h) still belongs to the day it started.
     */
    public Optional<ActiveRun> activeRun(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, TimeConstants.INDIA);
        for (LocalDate day : new LocalDate[]{today, today.minusDays(1)}) {
            for (RunType runType : RunType.values()) {
                if (!runsOn(runType, day)) {
                    continue;
                }
                Instant start = start(runType, day);
                Instant deadline = deadline(runType, day);
                if (!now.isBefore(start) && now.isBefore(deadline)) {
                    return Optional.of(new ActiveRun(runType, day, deadline));
                }
            }
        }
        return Optional.empty();
    }

    /** A window with a weekday (discovery: Sunday) only opens on that day. */
    private boolean runsOn(RunType runType, LocalDate day) {
        AppProperties.Window window = windows.get(runType);
        return window.day() == null || window.day() == day.getDayOfWeek();
    }

    public Instant start(RunType runType, LocalDate runDate) {
        return runDate.atTime(windows.get(runType).startTime()).atZone(TimeConstants.INDIA).toInstant();
    }

    /** When the run's window closes: no job starts after this. */
    public Instant deadline(RunType runType, LocalDate runDate) {
        return start(runType, runDate).plus(windows.get(runType).length());
    }

    /** For "run it now" from the admin API: a window as long as the scheduled one, starting now. */
    public Instant manualDeadline(RunType runType, Instant now) {
        return now.plus(windows.get(runType).length());
    }

    /**
     * Which hearings a run checks. Night: today's and earlier. Morning: only before today, because
     * today's hearings haven't happened yet, so eCourts can't have their new dates. Discovery: like
     * the night, for due cases in the courts it searches anyway (their pages cost no extra CAPTCHA).
     */
    public static LocalDate dueBy(RunType runType, LocalDate runDate) {
        return runType == RunType.MORNING ? runDate.minusDays(1) : runDate;
    }
}
