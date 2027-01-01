package org.example.service.notifications;

import org.example.domain.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * When WhatsApp is off (whatsapp.enabled=false, the default: local runs and tests): writes each
 * message to the log instead of sending it. Only the last 4 digits of the
 * number are logged.
 */
@Component
@ConditionalOnProperty(prefix = "whatsapp", name = "enabled", havingValue = "false", matchIfMissing = true)
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public String send(String whatsappNumber, Notification notification) {
        LOGGER.info("WhatsApp off, NOT sent to ...{} [{}]:\n{}", lastDigits(whatsappNumber),
                notification.getTemplate().templateName(), notification.getBody());
        return null;
    }

    private static String lastDigits(String number) {
        return number == null || number.length() < 4 ? "????" : number.substring(number.length() - 4);
    }
}
