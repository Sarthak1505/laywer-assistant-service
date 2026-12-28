package org.example.service.courts;

/** A court complex outside app.coverage (Gurugram for Release 1.0): 400, nothing is changed. */
public class UnknownCourtException extends RuntimeException {

    public UnknownCourtException(String courtComplexCode) {
        super("Court complex " + courtComplexCode + " is not covered; covered: see app.coverage.court-complex-codes");
    }
}
