package org.example.service.notifications;

/**
 * A message the provider did not accept. {@code retryable}: worth trying again later (provider
 * down, rate limit, network). Not retryable: trying again gives the same answer (unknown template,
 * invalid number, bad token): the message fails at once and the operator is alerted.
 */
public class NotificationSendException extends RuntimeException {

    private final boolean retryable;

    public NotificationSendException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
