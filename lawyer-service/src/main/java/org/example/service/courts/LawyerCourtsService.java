package org.example.service.courts;

import org.example.config.AppProperties;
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
    private final List<String> coveredCourts;
    private final Clock clock;

    public LawyerCourtsService(LawyerRepository lawyerRepository, JobQueue queue, JobSchedule schedule,
                               AppProperties properties, Clock clock) {
        this.lawyerRepository = lawyerRepository;
        this.queue = queue;
        this.schedule = schedule;
        this.coveredCourts = properties.coverage().courtComplexCodes();
        this.clock = clock;
    }

    /**
     * Adds a court and queues a search of it straight away, so the lawyer's cases there are found
     * now rather than on Sunday. Adding a court already tracked changes nothing.
     */
    @Transactional
    public LawyerCourts add(UUID lawyerId, String courtComplexCode) {
        checkCovered(courtComplexCode);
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
    public LawyerCourts remove(UUID lawyerId, String courtComplexCode) {
        Lawyer lawyer = find(lawyerId);
        boolean removed = lawyerRepository.removeCourtComplex(lawyerId, courtComplexCode) == 1;
        LOGGER.info("Lawyer {}: court {} {}", lawyerId, courtComplexCode, removed ? "removed" : "was not tracked");
        return new LawyerCourts(lawyerId, courtsAfter(lawyer, courtComplexCode, false), false);
    }

    private void checkCovered(String courtComplexCode) {
        if (!coveredCourts.contains(courtComplexCode)) {
            throw new UnknownCourtException(courtComplexCode);
        }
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
     * The list after the change. The update ran in SQL (no lost update if two changes race), so the
     * loaded entity is stale: apply the same change to its copy instead of reading again.
     */
    private static List<String> courtsAfter(Lawyer lawyer, String courtComplexCode, boolean add) {
        List<String> before = lawyer.getCourtComplexCodes() != null ? lawyer.getCourtComplexCodes() : List.of();
        List<String> after = new ArrayList<>(before);
        after.remove(courtComplexCode);
        if (add) {
            after.add(courtComplexCode);
        }
        return List.copyOf(after);
    }
}
