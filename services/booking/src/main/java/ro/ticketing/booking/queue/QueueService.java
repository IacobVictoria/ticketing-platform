package ro.ticketing.booking.queue;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.platform.EventInfo;
import ro.ticketing.booking.platform.PlatformClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * The FIFO virtual queue in front of the reservations (B1).
 * 1. join: the user gets the next number of the event's queue (before or after the sale opens);
 * 2. admitNext (a job, every few seconds): after salesStartAt, the next batch of numbers is let in;
 * 3. checkAdmitted: called before every reservation; only admitted users get through.
 */
@Service
public class QueueService {

    private final EventQueueRepository queueRepository;
    private final QueueEntryRepository entryRepository;
    private final PlatformClient platformClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final boolean enabled;
    private final int admitPerRun;
    private final Duration admissionTtl;

    QueueService(EventQueueRepository queueRepository, QueueEntryRepository entryRepository,
            PlatformClient platformClient, TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.queue.enabled}") boolean enabled,
            @Value("${app.queue.admit-per-run}") int admitPerRun,
            @Value("${app.queue.admission-ttl}") Duration admissionTtl) {
        this.queueRepository = queueRepository;
        this.entryRepository = entryRepository;
        this.platformClient = platformClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.enabled = enabled;
        this.admitPerRun = admitPerRun;
        this.admissionTtl = admissionTtl;
    }

    /**
     * Puts the user at the end of the event's queue. Joining again (a second click, a page reload)
     * keeps the first place: in a FIFO queue, the place is the whole point.
     */
    QueueStatusResponse join(UUID userId, UUID eventId) {
        if (entryRepository.findByEventIdAndUserId(eventId, userId).isPresent()) {
            return status(userId, eventId);
        }

        // only published events have a queue (draft or unknown → 404 from platform)
        EventInfo event = platformClient.getEvent(eventId);
        if (!"PUBLISHED".equals(event.status())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "EVENT_NOT_ON_SALE",
                    "Event %s is not on sale".formatted(eventId));
        }

        Instant now = clock.instant();
        try {
            transactionTemplate.executeWithoutResult(transaction -> {
                queueRepository.createIfMissing(eventId, event.salesStartAt(), now);
                long position = queueRepository.takeNextPosition(eventId, now);
                entryRepository.saveAndFlush(new QueueEntry(eventId, userId, position));
            });
        } catch (DataIntegrityViolationException e) {
            // the same user joined twice at the same moment (double click): the unique index (event_id, user_id)
            // let only one through, and the rollback also gave back the number taken by this one
        }
        return status(userId, eventId);
    }

    /** Where the user is in the queue. 404 if they have not joined it. */
    QueueStatusResponse status(UUID userId, UUID eventId) {
        QueueEntry entry = entryRepository.findByEventIdAndUserId(eventId, userId)
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "NOT_IN_QUEUE",
                        "You are not in the queue of event " + eventId));
        long admittedUpTo = queueRepository.findById(eventId).map(EventQueue::getAdmittedUpTo).orElse(0L);

        Instant now = clock.instant();
        QueueStatus status = entry.statusAt(now, admissionTtl);
        long ahead = status == QueueStatus.WAITING ? Math.max(entry.getPosition() - admittedUpTo - 1, 0) : 0;
        return new QueueStatusResponse(eventId, entry.getPosition(), ahead, status,
                entry.admissionExpiresAt(admissionTtl));
    }

    /**
     * Lets in the next batch of every queue whose sale has started. Returns how many users were let in.
     * Each queue in its own short transaction: the two UPDATEs (the queue's number and the users' rows) go together.
     */
    int admitNext() {
        Instant now = clock.instant();
        int admitted = 0;
        for (EventQueue queue : queueRepository.findReadyToAdmit(now)) {
            long from = queue.getAdmittedUpTo();
            long to = Math.min(from + admitPerRun, queue.getLastPosition());
            admitted += transactionTemplate.execute(transaction -> {
                if (queueRepository.advanceAdmitted(queue.getEventId(), from, to, now) == 0) {
                    return 0;   // another booking instance let this batch in a moment ago
                }
                return entryRepository.markAdmitted(queue.getEventId(), from, to, now);
            });
        }
        return admitted;
    }

    /**
     * Called before every reservation: only a user whose turn has come (and not passed) may reserve.
     * With app.queue.enabled=false there is no queue and everyone gets through.
     */
    public void checkAdmitted(UUID userId, UUID eventId) {
        if (!enabled) {
            return;
        }
        QueueStatus status = entryRepository.findByEventIdAndUserId(eventId, userId)
                .map(entry -> entry.statusAt(clock.instant(), admissionTtl))
                .orElse(QueueStatus.WAITING);
        if (status == QueueStatus.WAITING) {
            throw new BookingException(HttpStatus.FORBIDDEN, "QUEUE_NOT_ADMITTED",
                    "Join the queue and wait for your turn before reserving");
        }
        if (status == QueueStatus.ADMISSION_EXPIRED) {
            throw new BookingException(HttpStatus.FORBIDDEN, "QUEUE_ADMISSION_EXPIRED",
                    "Your turn in the queue has passed");
        }
    }
}
