package org.example.domain.repository;

import org.example.domain.entity.Notification;
import org.example.domain.entity.enums.NotificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** "Never the same message twice in a day": checked before queueing (the unique key is the backstop). */
    boolean existsByLawyerIdAndMessageDateAndBody(UUID lawyerId, LocalDate messageDate, String body);

    /** What the sender works through on each tick, oldest first. */
    List<Notification> findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAt(NotificationStatus status, Instant now);

    /** The operator's view of one day's messages. */
    List<Notification> findByMessageDateOrderByCreatedAt(LocalDate messageDate);
}
