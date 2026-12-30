package org.example.service.notifications;

import org.example.domain.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Until WhatsApp is connected (LA-16): writes each message to the log instead of sending it, so
 * the dry run can compare every message with eCourts by hand. Only the last 4 digits of the
 * number are logged.
 */
@Component
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public void send(String whatsappNumber, Notification notification) {
        LOGGER.info("WhatsApp NOT sent (LA-16) to ...{} [{}]:\n{}", lastDigits(whatsappNumber),
                notification.getTemplate().templateName(), notification.getBody());
    }

    private static String lastDigits(String number) {
        return number == null || number.length() < 4 ? "????" : number.substring(number.length() - 4);
    }
}
