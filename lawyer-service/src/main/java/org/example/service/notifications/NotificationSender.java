package org.example.service.notifications;

import org.example.domain.entity.Notification;

/**
 * Hands one message to the provider. Throws if it could not be sent; the dispatcher retries.
 * Today: LoggingNotificationSender. LA-16 adds the WhatsApp one (template name + variables).
 */
public interface NotificationSender {

    void send(String whatsappNumber, Notification notification);
}
