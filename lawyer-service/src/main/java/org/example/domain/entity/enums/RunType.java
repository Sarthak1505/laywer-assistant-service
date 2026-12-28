package org.example.domain.entity.enums;

/** The scheduled runs (times in application.yml, app.jobs). NIGHT and MORNING refresh dates; DISCOVERY finds new cases. */
public enum RunType {
    NIGHT,     // after the day's hearings: every case with a hearing today or earlier
    MORNING,   // catch-up before court: only hearings before today that last night missed
    DISCOVERY  // weekly (Sunday): search all of each lawyer's courts for new cases (LA-12)
}
