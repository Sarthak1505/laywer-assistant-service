package org.example.service.jobs;

import org.example.domain.entity.LegalCase;
import org.example.domain.entity.UncheckedCase;
import org.example.domain.repository.UncheckedCaseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Keeps the morning report true after it was built (LA-11). When a refresh reads a case's detail
 * page, its unsent report rows that are no longer true are marked resolved, so LA-15 never tells
 * a lawyer "we couldn't fetch this" about a case we just fetched. Rows already sent are never
 * touched. Called inside the caller's transaction, after the cases were updated: the case update
 * and this cleanup are saved together or not at all.
 */
@Component
public class UncheckedCaseResolver {

    private static final Logger LOGGER = LoggerFactory.getLogger(UncheckedCaseResolver.class);

    private final UncheckedCaseRepository uncheckedRepository;

    public UncheckedCaseResolver(UncheckedCaseRepository uncheckedRepository) {
        this.uncheckedRepository = uncheckedRepository;
    }

    /** {@code readCases}: cases whose detail page was just read, already updated with what eCourts shows. */
    public void casesRead(Collection<LegalCase> readCases, Instant now) {
        if (readCases.isEmpty()) {
            return;
        }
        Map<UUID, LegalCase> casesById = readCases.stream()
                .collect(Collectors.toMap(LegalCase::getId, Function.identity(), (first, second) -> first));
        int resolved = 0;
        for (UncheckedCase row : uncheckedRepository.findByCaseIdInAndSentAtIsNullAndResolvedAtIsNull(casesById.keySet())) {
            LegalCase legalCase = casesById.get(row.getCaseId());
            if (!UncheckedRules.stillTrueAfterRead(row.getReason(), row.getHearingDate(), legalCase.getNextHearingDate())) {
                row.setResolvedAt(now);   // saved at commit: the row is managed
                resolved++;
            }
        }
        if (resolved > 0) {
            LOGGER.info("{} unsent report row(s) resolved by a fresh read", resolved);
        }
    }
}
