package org.example.service.notifications;

import org.example.constants.NotificationConstants;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.Notification;
import org.example.domain.entity.enums.NotificationStatus;
import org.example.domain.repository.LawyerRepository;
import org.example.domain.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Sends queued messages every 30 seconds (LA-15). Its own scheduled task, on its own thread
 * (spring.task.scheduling.pool.size), so messages go out while the job worker is in a
 * 20-minute scrape. A failed send is retried 5 minutes later; after 3 attempts, or at once if
 * retrying can't help (unknown template, invalid number), it is FAILED and the operator is
 * alerted in the log (Telegram alerts: LA-33).
 */
@Service
public class NotificationDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final NotificationRepository notificationRepository;
    private final LawyerRepository lawyerRepository;
    private final NotificationSender sender;
    private final Clock clock;

    public NotificationDispatcher(NotificationRepository notificationRepository, LawyerRepository lawyerRepository,
                                  NotificationSender sender, Clock clock) {
        this.notificationRepository = notificationRepository;
        this.lawyerRepository = lawyerRepository;
        this.sender = sender;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = NotificationConstants.POLL_INTERVAL, initialDelayString = NotificationConstants.POLL_INTERVAL)
    public void tick() {
        try {
            sendDue(Instant.now(clock));
        } catch (RuntimeException e) {
            LOGGER.error("Notification sender tick failed; trying again on the next tick", e);   // e.g. the database is down
        }
    }

    /** Sends every message due by {@code now}. Returns how many were sent. */
    public int sendDue(Instant now) {
        int sent = 0;
        for (Notification notification : notificationRepository
                .findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAt(NotificationStatus.PENDING, now)) {
            if (sendOne(notification, now)) {
                sent++;
            }
        }
        return sent;
    }

    private boolean sendOne(Notification notification, Instant now) {
        notification.setAttempts(notification.getAttempts() + 1);
        try {
            Optional<Lawyer> lawyer = lawyerRepository.findById(notification.getLawyerId());
            if (lawyer.isEmpty() || !Boolean.TRUE.equals(lawyer.get().getActive())) {
                notification.setStatus(NotificationStatus.FAILED);
                notification.setLastError("lawyer removed or paused before the message was sent");
                return false;
            }
            notification.setProviderMessageId(sender.send(lawyer.get().getWhatsappNumber(), notification));
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(now);
            notification.setLastError(null);
            return true;
        } catch (RuntimeException e) {
            notification.setLastError(e.toString());
            boolean retryable = !(e instanceof NotificationSendException send) || send.retryable();
            if (!retryable || notification.getAttempts() >= NotificationConstants.MAX_ATTEMPTS) {
                notification.setStatus(NotificationStatus.FAILED);
                LOGGER.error("ALERT: message {} ({}) to lawyer {} failed after {} attempt(s): {}", notification.getId(),
                        notification.getTemplate(), notification.getLawyerId(), notification.getAttempts(), e.getMessage());
            } else {
                notification.setNextAttemptAt(now.plus(NotificationConstants.RETRY_DELAY));
                LOGGER.warn("Message {} not sent ({}), retrying at {}", notification.getId(), e,
                        notification.getNextAttemptAt());
            }
            return false;
        } finally {
            notificationRepository.save(notification);   // one row at a time: a crash never resends the ones before
        }
    }
}
