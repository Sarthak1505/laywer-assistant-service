package org.example.service.notifications;

import org.example.config.WhatsAppProperties;
import org.example.domain.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Sends a queued message as an approved template through Meta's WhatsApp Cloud API (LA-16):
 * POST {apiUrl}/{phoneNumberId}/messages with the template name and its {{n}} values.
 * Meta's 200 means "accepted", not "delivered"; delivery statuses come later by webhook.
 */
@Component
@ConditionalOnProperty(prefix = "whatsapp", name = "enabled", havingValue = "true")
public class WhatsAppNotificationSender implements NotificationSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(WhatsAppNotificationSender.class);
    private static final String INDIA = "91";

    private final WhatsAppProperties properties;
    private final RestClient restClient;

    public WhatsAppNotificationSender(WhatsAppProperties properties, RestClient.Builder restClientBuilder) {
        if (isBlank(properties.phoneNumberId()) || isBlank(properties.accessToken())) {
            // Fail at start-up, not at 22:40 when the first date changes
            throw new IllegalStateException("whatsapp.enabled=true needs WHATSAPP_PHONE_NUMBER_ID and WHATSAPP_ACCESS_TOKEN");
        }
        this.properties = properties;
        this.restClient = restClientBuilder.baseUrl(properties.apiUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.accessToken())
                .build();
    }

    @Override
    public String send(String whatsappNumber, Notification notification) {
        String to = recipient(whatsappNumber);
        try {
            SendResponse response = restClient.post()
                    .uri("/{phoneNumberId}/messages", properties.phoneNumberId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request(to, notification))
                    .retrieve()
                    .body(SendResponse.class);
            String id = response == null || response.messages() == null || response.messages().isEmpty()
                    ? null : response.messages().get(0).id();
            // Not the wamid: it is base64 and starts with the full recipient number. It is saved on the row.
            LOGGER.info("WhatsApp {} accepted for ...{}", notification.getTemplate().templateName(), lastDigits(to));
            return id;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            // 429 and 5xx: Meta busy or down, try later. Other 4xx: the request itself is wrong.
            boolean retryable = status == 429 || status >= 500;
            throw new NotificationSendException("WhatsApp answered HTTP " + status + ": " + e.getResponseBodyAsString(), retryable);
        } catch (ResourceAccessException e) {
            throw new NotificationSendException("WhatsApp not reachable: " + e.getMessage(), true);
        }
    }

    /** The Cloud API's template message: name, language, and the body's {{n}} values in order. */
    Map<String, Object> request(String to, Notification notification) {
        List<Map<String, String>> parameters = notification.getVariables().stream()
                .map(value -> Map.of("type", "text", "text", value))
                .toList();
        return Map.of(
                "messaging_product", "whatsapp",
                "to", to,
                "type", "template",
                "template", Map.of(
                        "name", notification.getTemplate().templateName(),
                        "language", Map.of("code", properties.language()),
                        "components", List.of(Map.of("type", "body", "parameters", parameters))));
    }

    /** "+91 98000 00000", "919800000000" or "9800000000" -> "919800000000" (country code, digits only). */
    static String recipient(String number) {
        String digits = number.replaceAll("\\D", "");
        return digits.length() == 10 ? INDIA + digits : digits;
    }

    private static String lastDigits(String number) {
        return number.length() < 4 ? "????" : number.substring(number.length() - 4);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    record SendResponse(List<SentMessage> messages) {
    }

    record SentMessage(String id) {
    }
}
