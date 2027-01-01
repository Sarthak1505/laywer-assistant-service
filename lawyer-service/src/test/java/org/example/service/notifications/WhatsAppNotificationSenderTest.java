package org.example.service.notifications;

import org.example.config.WhatsAppProperties;
import org.example.domain.entity.Notification;
import org.example.domain.entity.enums.MessageTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The Cloud API call with a fake Meta (MockRestServiceServer): no network. */
class WhatsAppNotificationSenderTest {

    private static final String URL = "https://graph.facebook.com/v23.0/111222333/messages";

    private MockRestServiceServer meta;

    private WhatsAppNotificationSender sender() {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).build();
        return new WhatsAppNotificationSender(new WhatsAppProperties(true, "https://graph.facebook.com/v23.0",
                "111222333", "test-token", "en"), builder);
    }

    private static Notification nextDate() {
        return Notification.builder().template(MessageTemplate.NEXT_DATE_CHANGED)
                .variables(List.of("CS/1234/2025 Sharma vs Gupta", "Civil Judge, Sohna", "13 Jan 2027")).build();
    }

    @Test
    void sendsTheTemplateWithItsValuesAndReturnsMetasId() {
        WhatsAppNotificationSender sender = sender();
        meta.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(content().json("""
                        {"messaging_product": "whatsapp", "to": "919800001111", "type": "template",
                         "template": {"name": "next_date_changed", "language": {"code": "en"},
                           "components": [{"type": "body", "parameters": [
                             {"type": "text", "text": "CS/1234/2025 Sharma vs Gupta"},
                             {"type": "text", "text": "Civil Judge, Sohna"},
                             {"type": "text", "text": "13 Jan 2027"}]}]}}""", true))
                .andRespond(withSuccess("""
                        {"messaging_product": "whatsapp", "contacts": [{"input": "919800001111", "wa_id": "919800001111"}],
                         "messages": [{"id": "wamid.TEST123"}]}""", MediaType.APPLICATION_JSON));

        assertThat(sender.send("9800001111", nextDate())).isEqualTo("wamid.TEST123");
        meta.verify();
    }

    @Test
    void metaDownOrBusyIsWorthRetrying() {
        WhatsAppNotificationSender sender = sender();
        meta.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> sender.send("9800001111", nextDate()))
                .isInstanceOfSatisfying(NotificationSendException.class, e -> assertThat(e.retryable()).isTrue());

        WhatsAppNotificationSender busy = sender();
        meta.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> busy.send("9800001111", nextDate()))
                .isInstanceOfSatisfying(NotificationSendException.class, e -> assertThat(e.retryable()).isTrue());
    }

    @Test
    void aBadRequestFailsAtOnceWithMetasReason() {
        WhatsAppNotificationSender sender = sender();
        meta.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"message\": \"Template name does not exist in the translation\", \"code\": 132001}}"));

        assertThatThrownBy(() -> sender.send("9800001111", nextDate()))
                .isInstanceOfSatisfying(NotificationSendException.class, e -> {
                    assertThat(e.retryable()).isFalse();
                    assertThat(e.getMessage()).contains("400").contains("132001").doesNotContain("test-token");
                });
    }

    @Test
    void missingSettingsStopTheAppAtStartUp() {
        assertThatThrownBy(() -> new WhatsAppNotificationSender(new WhatsAppProperties(true, "https://graph.facebook.com/v23.0",
                "", "", "en"), RestClient.builder()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WHATSAPP_PHONE_NUMBER_ID");
    }

    @Test
    void numbersGetTheCountryCode() {
        assertThat(WhatsAppNotificationSender.recipient("9800001111")).isEqualTo("919800001111");
        assertThat(WhatsAppNotificationSender.recipient("+91 98000 01111")).isEqualTo("919800001111");
        assertThat(WhatsAppNotificationSender.recipient("919800001111")).isEqualTo("919800001111");
    }
}
