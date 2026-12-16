package org.example.constants;

import java.time.ZoneId;

public final class TimeConstants {

    private TimeConstants() {
        // constants only
    }

    /**
     * Courts, hearing dates and "today" are all Indian time. A server usually runs in UTC,
     * 5h30 behind: between midnight and 05:30 IST its "today" would still be yesterday.
     */
    public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
}
