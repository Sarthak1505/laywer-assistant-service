package org.example.service.notifications;

import org.example.constants.TimeConstants;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.Notification;
import org.example.domain.entity.UncheckedCase;
import org.example.domain.entity.enums.MessageTemplate;
import org.example.domain.entity.enums.NotificationStatus;
import org.example.domain.entity.enums.UncheckedReason;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LegalCaseRepository;
import org.example.domain.repository.NotificationRepository;
import org.example.domain.repository.UncheckedCaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Puts messages in the queue (LA-15); NotificationSender sends them. Each message is written in
 * the caller's transaction, together with the change it reports: a refresh that rolls back
 * leaves no message behind, and a saved change always has its message.
 */
@Service
public class NotificationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationService.class);

    private static final Map<UncheckedReason, MessageTemplate> UNCHECKED_TEMPLATES = Map.of(
            UncheckedReason.ECOURTS_UNAVAILABLE, MessageTemplate.UNCHECKED_ECOURTS_UNAVAILABLE,
            UncheckedReason.NOT_PUBLISHED, MessageTemplate.UNCHECKED_NOT_PUBLISHED,
            UncheckedReason.NOT_FETCHED, MessageTemplate.UNCHECKED_NOT_FETCHED);

    private final NotificationRepository notificationRepository;
    private final LawyerCaseRepository lawyerCaseRepository;
    private final LegalCaseRepository legalCaseRepository;
    private final UncheckedCaseRepository uncheckedRepository;

    public NotificationService(NotificationRepository notificationRepository, LawyerCaseRepository lawyerCaseRepository,
                               LegalCaseRepository legalCaseRepository, UncheckedCaseRepository uncheckedRepository) {
        this.notificationRepository = notificationRepository;
        this.lawyerCaseRepository = lawyerCaseRepository;
        this.legalCaseRepository = legalCaseRepository;
        this.uncheckedRepository = uncheckedRepository;
    }

    /** After onboarding (LA-16): the first message, so the lawyer knows this number is us. */
    public void welcome(Lawyer lawyer, int caseCount, Instant now) {
        queue(lawyer.getId(), MessageTemplate.WELCOME_LAWYER,
                List.of(MessageText.variable(lawyer.getName()), String.valueOf(caseCount)), now);
    }

    /**
     * A refresh saw a new next date. The case is shared, so every active lawyer tracking it is
     * told, not only the one whose search found it. {@code legalCase} is already updated.
     * Returns how many messages were queued. Joins the refresh's transaction.
     */
    @Transactional
    public int nextDateChanged(LegalCase legalCase, Instant now) {
        List<String> variables = List.of(MessageText.caseLabel(legalCase), MessageText.court(legalCase),
                MessageText.date(legalCase.getNextHearingDate()));
        int queued = 0;
        for (LawyerCase link : lawyerCaseRepository.findByLegalCaseIdAndTrackedTrue(legalCase.getId())) {
            if (Boolean.TRUE.equals(link.getLawyer().getActive())
                    && queue(link.getLawyer().getId(), MessageTemplate.NEXT_DATE_CHANGED, variables, now)) {
                queued++;
            }
        }
        return queued;
    }

    /**
     * The 9:30 "couldn't check" messages from the morning report (LA-11): one per lawyer per
     * reason, its cases listed in one line. Rows are marked sent here, in the same transaction, so
     * a later refresh no longer changes them (the sender sends within 30 s). Safe to call twice.
     */
    @Transactional
    public int uncheckedReport(LocalDate runDate, Instant now) {
        List<UncheckedCase> rows = uncheckedRepository.findByRunDateAndSentAtIsNullAndResolvedAtIsNullOrderByHearingDate(runDate);
        if (rows.isEmpty()) {
            return 0;
        }
        Map<UUID, LegalCase> cases = legalCaseRepository.findAllById(rows.stream().map(UncheckedCase::getCaseId).toList())
                .stream().collect(Collectors.toMap(LegalCase::getId, Function.identity()));

        // lawyer -> reason -> lines, in a fixed order (hearing date, as the rows come)
        Map<UUID, Map<UncheckedReason, List<String>>> lines = new LinkedHashMap<>();
        for (UncheckedCase row : rows) {
            lines.computeIfAbsent(row.getLawyerId(), id -> new LinkedHashMap<>())
                    .computeIfAbsent(row.getReason(), reason -> new ArrayList<>())
                    .add(MessageText.uncheckedLine(cases.get(row.getCaseId()), row.getHearingDate()));
            row.setSentAt(now);
        }
        int queued = 0;
        for (Map.Entry<UUID, Map<UncheckedReason, List<String>>> lawyer : lines.entrySet()) {
            for (UncheckedReason reason : UncheckedReason.values()) {   // same order in every lawyer's chat
                List<String> caseLines = lawyer.getValue().get(reason);
                if (caseLines != null && queue(lawyer.getKey(), UNCHECKED_TEMPLATES.get(reason),
                        List.of(MessageText.list(caseLines)), now)) {
                    queued++;
                }
            }
        }
        LOGGER.info("Morning report for {}: {} message(s) queued for {} lawyer(s)", runDate, queued, lines.size());
        return queued;
    }

    /** Queues the message unless this lawyer already got the same text today. True if queued. */
    private boolean queue(UUID lawyerId, MessageTemplate template, List<String> variables, Instant now) {
        String body = template.render(variables);
        LocalDate today = LocalDate.ofInstant(now, TimeConstants.INDIA);
        if (notificationRepository.existsByLawyerIdAndMessageDateAndBody(lawyerId, today, body)) {
            LOGGER.info("Not queueing {} for lawyer {} again today", template, lawyerId);
            return false;
        }
        notificationRepository.save(Notification.builder().lawyerId(lawyerId).template(template).variables(variables)
                .body(body).messageDate(today).status(NotificationStatus.PENDING).nextAttemptAt(now).createdAt(now).build());
        return true;
    }
}
