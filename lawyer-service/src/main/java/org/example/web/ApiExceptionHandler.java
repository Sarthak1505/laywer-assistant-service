package org.example.web;

import org.example.service.courts.UnknownCourtException;
import org.example.service.onboarding.DuplicateLawyerException;
import org.example.service.refresh.LawyerNotFoundException;
import org.example.service.scraper.ScrapeFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns known failures into clear HTTP responses (RFC 7807 "problem" JSON) instead of a
 * generic 500. Validation errors on the request body are already 400 by Spring's default.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(LawyerNotFoundException.class)
    ProblemDetail notFound(LawyerNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(UnknownCourtException.class)
    public ProblemDetail unknownCourt(UnknownCourtException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(DuplicateLawyerException.class)
    ProblemDetail duplicate(DuplicateLawyerException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** Two onboardings of the same bar number at the same moment: the database's unique constraint wins. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict(DataIntegrityViolationException e) {
        log.warn("Rejected by a database constraint", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Already exists (rejected by a database constraint)");
    }

    @ExceptionHandler(ScrapeFailedException.class)
    ProblemDetail scrapeFailed(ScrapeFailedException e) {
        HttpStatus status = switch (e.reason()) {
            case BAD_INPUT -> HttpStatus.BAD_REQUEST;                       // e.g. an unknown court complex code
            case SITE_UNAVAILABLE, BLOCKED, CAPTCHA_NOT_SOLVED, TIMED_OUT -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_GATEWAY;                              // the scraper itself misbehaved
        };
        log.warn("Scrape failed ({}): {}", e.reason(), e.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setProperty("reason", e.reason().name());
        problem.setProperty("retryLater", e.reason().retryLater());
        return problem;
    }
}
