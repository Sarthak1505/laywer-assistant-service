package org.example.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The "whatsapp:" block in application.yml (LA-16): Meta's WhatsApp Cloud API. The token and
 * number id come from the environment, never from the repo. Recipients come only from the
 * database (the lawyer's whatsapp_number): there is deliberately no override here.
 *
 * @param enabled       false = messages are only written to the log (LoggingNotificationSender)
 * @param apiUrl        Graph API base with its version, e.g. https://graph.facebook.com/v23.0
 * @param phoneNumberId the sending number's id in Meta (not the phone number itself)
 * @param accessToken   a system-user token (a secret)
 * @param language      the language code the templates were approved in ("en" = English)
 */
@ConfigurationProperties(prefix = "whatsapp")
public record WhatsAppProperties(boolean enabled, String apiUrl, String phoneNumberId, String accessToken,
                                 String language) {
}
