package org.example.web;

import org.example.constants.SecurityConstants;
import org.example.domain.entity.Notification;
import org.example.domain.entity.enums.NotificationStatus;
import org.example.domain.repository.NotificationRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One day's messages for the operator (LA-15): what each lawyer was (or will be) sent. Until
 * WhatsApp is connected this is how the dry run checks every message. ?date=2026-12-24; omitted = today.
 */
@RestController
@RequestMapping("/v1/admin")
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminNotificationsController {

    public record NotificationView(UUID id, UUID lawyerId, String template, String body, NotificationStatus status,
                                   int attempts, String lastError, Instant createdAt, Instant sentAt) {
    }

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public AdminNotificationsController(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = notificationRepository;
        this.clock = clock;
    }

    @GetMapping("/notifications")
    public List<NotificationView> notifications(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate day = date != null ? date : LocalDate.now(clock);
        return notificationRepository.findByMessageDateOrderByCreatedAt(day).stream().map(AdminNotificationsController::view).toList();
    }

    private static NotificationView view(Notification n) {
        return new NotificationView(n.getId(), n.getLawyerId(), n.getTemplate().templateName(), n.getBody(), n.getStatus(),
                n.getAttempts(), n.getLastError(), n.getCreatedAt(), n.getSentAt());
    }
}
