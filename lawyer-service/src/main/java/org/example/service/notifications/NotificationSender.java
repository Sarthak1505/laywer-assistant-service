package org.example.service.notifications;

import org.example.domain.entity.Notification;

/**
 * Hands one message to the provider. LoggingNotificationSender when WhatsApp is off,
 * WhatsAppNotificationSender when it is on (whatsapp.enabled).
 */
public interface NotificationSender {

    /**
     * Sends {@code notification} to {@code whatsappNumber} and returns the provider's message id
     * (null if there is none). Throws NotificationSendException if it was not sent.
     */
    String send(String whatsappNumber, Notification notification);
}
