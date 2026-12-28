package org.example.service.jobs;

import org.example.config.AppProperties;
import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.RunType;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** The night (22:00 + 2h), morning (08:00 + 90m) and Sunday discovery (11:00 + 3h) windows, in Indian time. */
class JobScheduleTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 23);

    static JobSchedule schedule(String nightStart, Duration nightLength) {
        return new JobSchedule(new AppProperties(null, null, null, new AppProperties.Jobs(true,
                new AppProperties.Window(nightStart, nightLength, null),
                new AppProperties.Window("08:00", Duration.ofMinutes(90), null),
                new AppProperties.Window("11:00", Duration.ofHours(3), DayOfWeek.SUNDAY), Duration.ofDays(30))));
    }

    private static final JobSchedule SCHEDULE = schedule("22:00", Duration.ofHours(2));

    private static Instant ist(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(TimeConstants.INDIA).toInstant();
    }

    @Test
    void theNightRunIsOpenFrom10PmUntilMidnight() {
        assertThat(SCHEDULE.activeRun(ist(DAY, 21, 59))).isEmpty();
        assertThat(SCHEDULE.activeRun(ist(DAY, 22, 0))).contains(
                new JobSchedule.ActiveRun(RunType.NIGHT, DAY, ist(DAY.plusDays(1), 0, 0)));
        assertThat(SCHEDULE.activeRun(ist(DAY, 23, 59))).map(JobSchedule.ActiveRun::runType).contains(RunType.NIGHT);
        assertThat(SCHEDULE.activeRun(ist(DAY.plusDays(1), 0, 0))).isEmpty();   // no new job after midnight
    }

    @Test
    void theMorningRunIsOpenFrom8To930() {
        assertThat(SCHEDULE.activeRun(ist(DAY, 7, 59))).isEmpty();
        assertThat(SCHEDULE.activeRun(ist(DAY, 8, 0))).contains(
                new JobSchedule.ActiveRun(RunType.MORNING, DAY, ist(DAY, 9, 30)));
        assertThat(SCHEDULE.activeRun(ist(DAY, 9, 30))).isEmpty();
    }

    @Test
    void aWindowThatCrossesMidnightBelongsToTheDayItStarted() {
        JobSchedule late = schedule("23:00", Duration.ofHours(2));
        assertThat(late.activeRun(ist(DAY.plusDays(1), 0, 30))).contains(
                new JobSchedule.ActiveRun(RunType.NIGHT, DAY, ist(DAY.plusDays(1), 1, 0)));
    }

    @Test
    void timesAreIndianEvenOnAServerInUtc() {
        // 16:30 UTC = 22:00 IST
        assertThat(SCHEDULE.activeRun(Instant.parse("2026-12-23T16:30:00Z"))).map(JobSchedule.ActiveRun::runType)
                .contains(RunType.NIGHT);
    }

    @Test
    void theMorningRunChecksOnlyHearingsBeforeToday() {
        assertThat(JobSchedule.dueBy(RunType.NIGHT, DAY)).isEqualTo(DAY);
        assertThat(JobSchedule.dueBy(RunType.MORNING, DAY)).isEqualTo(DAY.minusDays(1));
    }

    @Test
    void aManualRunGetsAWindowAsLongAsTheScheduledOne() {
        Instant now = ist(DAY, 15, 0);
        assertThat(SCHEDULE.manualDeadline(RunType.NIGHT, now)).isEqualTo(ist(DAY, 17, 0));
        assertThat(SCHEDULE.manualDeadline(RunType.MORNING, now)).isEqualTo(ist(DAY, 16, 30));
    }

    @Test
    void discoveryOpensOnSundayFrom11To14Only() {
        LocalDate sunday = LocalDate.of(2026, 12, 27);
        assertThat(SCHEDULE.activeRun(ist(sunday, 10, 59))).isEmpty();
        assertThat(SCHEDULE.activeRun(ist(sunday, 11, 0))).contains(
                new JobSchedule.ActiveRun(RunType.DISCOVERY, sunday, ist(sunday, 14, 0)));
        assertThat(SCHEDULE.activeRun(ist(sunday, 14, 0))).isEmpty();
        assertThat(SCHEDULE.activeRun(ist(sunday.minusDays(1), 11, 0))).isEmpty();   // Saturday: no discovery
    }

    @Test
    void theNightAndMorningRunsStillHappenOnSunday() {
        LocalDate sunday = LocalDate.of(2026, 12, 27);
        assertThat(SCHEDULE.activeRun(ist(sunday, 8, 0))).map(JobSchedule.ActiveRun::runType).contains(RunType.MORNING);
        assertThat(SCHEDULE.activeRun(ist(sunday, 22, 0))).map(JobSchedule.ActiveRun::runType).contains(RunType.NIGHT);
    }
}
