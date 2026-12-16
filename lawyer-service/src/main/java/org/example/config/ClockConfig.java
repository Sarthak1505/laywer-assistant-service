package org.example.config;

import org.example.constants.TimeConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The one place that decides what "now" is: always India time, whatever time zone the server
 * runs in (a UTC server's "today" is still yesterday between midnight and 05:30 IST).
 * Code asks LocalDate.now(clock) instead of LocalDate.now(). Tests replace this bean with a
 * fixed clock, so their results never depend on the day they run; production has no switch.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(TimeConstants.INDIA);
    }
}
