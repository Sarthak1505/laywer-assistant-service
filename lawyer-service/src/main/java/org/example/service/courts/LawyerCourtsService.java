package org.example.service.courts;

import org.example.constants.CourtComplexes;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.enums.RunType;
import org.example.domain.repository.LawyerRepository;
import org.example.service.jobs.JobQueue;
import org.example.service.jobs.JobSchedule;
import org.example.service.refresh.LawyerNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The courts a lawyer practises in, and so the courts we search for them (LA-12). Their choice:
 * "I practise in District Court and Sohna"; later "Pataudi too". Used by the admin API today,
 * by the WhatsApp bot later.
 */
@Service
public class LawyerCourtsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LawyerCourtsService.class);

    private final LawyerRepository lawyerRepository;
    private final JobQueue queue;
    private final JobSchedule schedule;
    private final Clock clock;

    public LawyerCourtsService(LawyerRepository lawyerRepository, JobQueue queue, JobSchedule schedule,
                               Clock clock) {
        this.lawyerRepository = lawyerRepository;
        this.queue = queue;
        this.schedule = schedule;
        this.clock = clock;
    }

    /**
     * Adds a court and queues a search of it straight away, so the lawyer's cases there are found
     * now rather than on Sunday. Adding a court already tracked changes nothing.
     */
    @Transactional
    public LawyerCourts add(UUID lawyerId, String courtName) {
        String courtComplexCode = codeOf(courtName);
        Lawyer lawyer = find(lawyerId);
        boolean added = lawyerRepository.addCourtComplex(lawyerId, courtComplexCode) == 1;
        boolean queued = added && queueDiscovery(lawyerId, courtComplexCode);
        LOGGER.info("Lawyer {}: court {} {}", lawyerId, courtComplexCode,
                added ? (queued ? "added, search queued" : "added, a discovery job was already waiting") : "already tracked");
        return new LawyerCourts(lawyerId, courtsAfter(lawyer, courtComplexCode, true), queued);
    }

    /**
     * Stops searching a court for new cases. Cases the lawyer already tracks there keep their date
     * updates (a refresh searches wherever a due case is); the lawyer can untrack them one by one.
     */
    @Transactional
    public LawyerCourts remove(UUID lawyerId, String courtName) {
        String courtComplexCode = codeOf(courtName);
        Lawyer lawyer = find(lawyerId);
        boolean removed = lawyerRepository.removeCourtComplex(lawyerId, courtComplexCode) == 1;
        LOGGER.info("Lawyer {}: court {} {}", lawyerId, courtComplexCode, removed ? "removed" : "was not tracked");
        return new LawyerCourts(lawyerId, courtsAfter(lawyer, courtComplexCode, false), false);
    }

    /** "Pataudi" -> 1140026 ({@link CourtComplexes}); a court we don't cover is 400. */
    private static String codeOf(String courtName) {
        String code = CourtComplexes.CODE_BY_NAME.get(courtName.toLowerCase(Locale.ROOT));
        if (code == null) {
            throw new UnknownCourtException(courtName);
        }
        return code;
    }

    /** 1140026 -> "pataudi"; a code not in the map is shown as it is. */
    private static String nameOf(String code) {
        return CourtComplexes.CODE_BY_NAME.entrySet().stream()
                .filter(entry -> entry.getValue().equals(code))
                .map(Map.Entry::getKey)
                .findFirst().orElse(code);
    }

    private Lawyer find(UUID lawyerId) {
        return lawyerRepository.findById(lawyerId).orElseThrow(() -> new LawyerNotFoundException(lawyerId));
    }

    /** A discovery job for this one court, with a window as long as the Sunday one, starting now. */
    private boolean queueDiscovery(UUID lawyerId, String courtComplexCode) {
        Instant now = Instant.now(clock);
        return queue.enqueueDiscovery(LocalDate.now(clock), schedule.manualDeadline(RunType.DISCOVERY, now),
                List.of(lawyerId), List.of(courtComplexCode), now) == 1;
    }

    /**
     * The list after the change, as names. The update ran in SQL (no lost update if two changes race), so the
     * loaded entity is stale: apply the same change to its copy instead of reading again.
     */
    private static List<String> courtsAfter(Lawyer lawyer, String courtComplexCode, boolean add) {
        List<String> before = lawyer.getCourtComplexCodes() != null ? lawyer.getCourtComplexCodes() : List.of();
        List<String> after = new ArrayList<>(before);
        after.remove(courtComplexCode);
        if (add) {
            after.add(courtComplexCode);
        }
        return after.stream().map(LawyerCourtsService::nameOf).toList();
    }
}
