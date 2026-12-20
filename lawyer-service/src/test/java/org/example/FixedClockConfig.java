package org.example;

import org.example.constants.TimeConstants;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Test-only: the app's clock stuck at 24 Dec 2026, noon IST, so results never depend on the day
 * the tests run. Import it into an integration test with @Import(FixedClockConfig.class).
 */
@TestConfiguration
public class FixedClockConfig {

    public static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    @Bean
    @Primary   // wins over ClockConfig's real clock wherever a Clock is injected
    Clock fixedClock() {
        return Clock.fixed(TODAY.atTime(LocalTime.NOON).atZone(TimeConstants.INDIA).toInstant(), TimeConstants.INDIA);
    }
}
