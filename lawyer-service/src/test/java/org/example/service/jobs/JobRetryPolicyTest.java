package org.example.service.jobs;

import org.example.service.jobs.JobRetryPolicy.Decision;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** What happens after each kind of failure (attempts = runs so far, including the failed one). */
class JobRetryPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-23T17:00:00Z");

    private static Instant later(Duration duration) {
        return NOW.plus(duration);
    }

    @Test
    void eCourtsDownIsRetriedAfter5Then15Then45MinutesThenGivenUp() {
        assertThat(JobRetryPolicy.decide(Reason.SITE_UNAVAILABLE, 1, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(5)));
        assertThat(JobRetryPolicy.decide(Reason.SITE_UNAVAILABLE, 2, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(15)));
        assertThat(JobRetryPolicy.decide(Reason.SITE_UNAVAILABLE, 3, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(45)));
        Decision fourth = JobRetryPolicy.decide(Reason.SITE_UNAVAILABLE, 4, NOW);
        assertThat(fourth.giveUp()).isTrue();
        assertThat(fourth.alert()).isFalse();   // eCourts' problem, nothing for a developer to fix
    }

    @Test
    void aTimeoutIsTreatedLikeECourtsDown() {
        assertThat(JobRetryPolicy.decide(Reason.TIMED_OUT, 1, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(5)));
    }

    @Test
    void anUntypedCaptchaIsRetriedEvery10MinutesThreeTimes() {
        assertThat(JobRetryPolicy.decide(Reason.CAPTCHA_NOT_SOLVED, 1, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(10)));
        assertThat(JobRetryPolicy.decide(Reason.CAPTCHA_NOT_SOLVED, 3, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(10)));
        assertThat(JobRetryPolicy.decide(Reason.CAPTCHA_NOT_SOLVED, 4, NOW).giveUp()).isTrue();
    }

    @Test
    void blockedPausesEverythingFor4HoursAndAlerts() {
        Decision decision = JobRetryPolicy.decide(Reason.BLOCKED, 1, NOW);
        assertThat(decision.pauseAllUntil()).isEqualTo(later(Duration.ofHours(4)));
        assertThat(decision.retryAt()).isEqualTo(later(Duration.ofHours(4)));   // this lawyer too, after the pause
        assertThat(decision.alert()).isTrue();
    }

    @Test
    void anUnexpectedErrorIsRetriedTwiceThenAlerts() {
        assertThat(JobRetryPolicy.decide(Reason.UNEXPECTED, 2, NOW).retryAt()).isEqualTo(later(Duration.ofMinutes(5)));
        Decision third = JobRetryPolicy.decide(Reason.UNEXPECTED, 3, NOW);
        assertThat(third.giveUp()).isTrue();
        assertThat(third.alert()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = Reason.class, names = {"BAD_INPUT", "LAYOUT_CHANGED", "NOT_STARTED", "BAD_OUTPUT"})
    void retryingCantFixTheseSoTheyFailAtOnceAndAlert(Reason reason) {
        Decision decision = JobRetryPolicy.decide(reason, 1, NOW);
        assertThat(decision.giveUp()).isTrue();
        assertThat(decision.alert()).isTrue();
        assertThat(decision.pauseAllUntil()).isNull();
    }
}
