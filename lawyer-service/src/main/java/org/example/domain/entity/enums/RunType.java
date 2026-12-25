package org.example.domain.entity.enums;

/** The two scheduled refreshes of a court day (times in application.yml, app.jobs). */
public enum RunType {
    NIGHT,     // after the day's hearings: every case with a hearing today or earlier
    MORNING    // catch-up before court: only hearings before today that last night missed
}
