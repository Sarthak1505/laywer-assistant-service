package org.example.constants;

import java.time.Duration;

/** The notifications queue (LA-15). */
public final class NotificationConstants {

    private NotificationConstants() {
        // constants only
    }

    /** How often the sender looks for messages to send. */
    public static final String POLL_INTERVAL = "PT30S";

    /** A send that failed (provider down) is tried again after this, up to MAX_ATTEMPTS in all. */
    public static final Duration RETRY_DELAY = Duration.ofMinutes(5);
    public static final int MAX_ATTEMPTS = 3;

    /**
     * A list of cases in one variable stops at about this many characters, then "and N more":
     * a WhatsApp template body may be at most 1,024 characters including the fixed text.
     */
    public static final int MAX_LIST_CHARS = 700;
}
