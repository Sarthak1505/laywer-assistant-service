package org.example.constants;

import java.util.Map;

/**
 * The court complexes we cover (Gurugram district, Release 1.0): the name a lawyer uses -> the
 * eCourts code the database and scraper use. Later this comes from a court_complexes table.
 */
public final class CourtComplexes {

    private CourtComplexes() {
        // constants only
    }

    public static final Map<String, String> CODE_BY_NAME = Map.of(
            "gurugram", "1140024",   // District Court, Gurugram
            "sohna", "1140025",      // Judicial Complex, Sohna
            "pataudi", "1140026");   // Judicial Complex, Pataudi
}
