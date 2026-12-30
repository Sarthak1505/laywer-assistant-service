package org.example.domain.entity.enums;

/** Where a message is: PENDING → SENT, or FAILED after the last retry (LA-15). */
public enum NotificationStatus {
    PENDING,   // waiting for the sender (also between retries)
    SENT,      // handed to the provider (today: written to the log)
    FAILED     // gave up after NotificationConstants.MAX_ATTEMPTS; the operator is alerted
}
