package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.example.domain.entity.enums.MessageTemplate;
import org.example.domain.entity.enums.NotificationStatus;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** One message to one lawyer, queued until it is sent (LA-15). See V7__notifications.sql. */
@Entity
@Table(name = "notifications")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "lawyer_id", nullable = false)
    private UUID lawyerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "template", nullable = false)
    private MessageTemplate template;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "variables", columnDefinition = "text[]", nullable = false)
    private List<String> variables;
    @Column(name = "body", nullable = false)
    private String body;
    @Column(name = "message_date", nullable = false)
    private LocalDate messageDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private NotificationStatus status;
    @Column(name = "attempts", nullable = false)
    private int attempts;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
    @Column(name = "last_error")
    private String lastError;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "sent_at")
    private Instant sentAt;
    /** Meta's id for the sent message ("wamid..."); delivery statuses refer to it (V8). */
    @Column(name = "provider_message_id")
    private String providerMessageId;
}
