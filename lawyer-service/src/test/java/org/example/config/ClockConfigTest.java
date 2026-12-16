package org.example.config;

import org.example.constants.TimeConstants;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClockConfigTest {

    @Test
    void theAppClockIsAlwaysIndianTime() {
        assertThat(new ClockConfig().clock().getZone()).isEqualTo(TimeConstants.INDIA);
    }
}
