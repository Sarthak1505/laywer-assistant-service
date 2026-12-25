package org.example.domain.entity.enums;

/**
 * Why a lawyer doesn't have a case's new date after the morning run. Decides the WhatsApp
 * wording (LA-15): eCourts' fault is named as such; our own problems get a neutral line.
 */
public enum UncheckedReason {
    ECOURTS_UNAVAILABLE,   // the last attempt failed because eCourts was down or not responding
    NOT_PUBLISHED,         // we read the case, but eCourts still shows no new date (stale)
    NOT_FETCHED            // anything on our side: CAPTCHA, bug, blocked, job didn't run in time
}
