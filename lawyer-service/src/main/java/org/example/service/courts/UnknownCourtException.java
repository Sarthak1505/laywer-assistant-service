package org.example.service.courts;

import org.example.constants.CourtComplexes;

/** A court name we don't cover (Gurugram district for Release 1.0): 400, nothing is changed. */
public class UnknownCourtException extends RuntimeException {

    public UnknownCourtException(String courtName) {
        super("Unknown court '" + courtName + "'; we cover: " + String.join(", ", new java.util.TreeSet<>(CourtComplexes.CODE_BY_NAME.keySet())));
    }
}
