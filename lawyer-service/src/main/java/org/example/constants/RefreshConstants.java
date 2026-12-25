package org.example.constants;

import java.time.Duration;

public final class RefreshConstants {

    private RefreshConstants() {
        // constants only
    }

    /**
     * A due case whose next date still hasn't changed this many days after the hearing is
     * "stale": eCourts usually updates within a day or two, so something needs a human look.
     */
    public static final int STALE_AFTER_DAYS = 3;

    /**
     * A due case whose detail page was read this recently is not opened again: on a case shared
     * by two lawyers, the second lawyer's job would only read the same page minutes later.
     */
    public static final Duration RECHECK_AFTER = Duration.ofHours(1);

    /** A next hearing date further away than this is treated as a misread, not saved. */
    public static final int MAX_YEARS_AHEAD = 2;
}
