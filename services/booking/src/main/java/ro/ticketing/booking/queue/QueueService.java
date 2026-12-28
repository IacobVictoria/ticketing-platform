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
 * The virtual queue in front of the reservations: FIFO (B1) or lottery (B2), chosen with app.queue.strategy.
 * 1. join: the user gets the next number of the event's queue (before or after the sale opens);
 * 2. admitNext (a job, every few seconds): after salesStartAt, the next batch of numbers is let in;
 *    with LOTTERY, the first run after salesStartAt first draws random places for everyone already waiting;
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
    private final QueueStrategy strategy;
    private final int admitPerRun;
    private final Duration admissionTtl;

    QueueService(EventQueueRepository queueRepository, QueueEntryRepository entryRepository,
            PlatformClient platformClient, TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.queue.enabled}") boolean enabled,
            @Value("${app.queue.strategy}") QueueStrategy strategy,
            @Value("${app.queue.admit-per-run}") int admitPerRun,
            @Value("${app.queue.admission-ttl}") Duration admissionTtl) {
        this.queueRepository = queueRepository;
        this.entryRepository = entryRepository;
        this.platformClient = platformClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.enabled = enabled;
        this.strategy = strategy;
        this.admitPerRun = admitPerRun;
        this.admissionTtl = admissionTtl;
    }

    /**
     * Puts the user at the end of the event's queue. Joining again (a second click, a page reload)
     * keeps the first place: in a FIFO queue, the place is the whole point.
     * With LOTTERY, the number given before the sale opens is temporary: the draw replaces it.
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
        EventQueue queue = queueRepository.findById(eventId).orElseThrow();

        // lottery before the draw, for someone who came before the sale: the arrival number means nothing yet.
        // (Who came after the sale opened is not in the draw: the number shown is already the final one.)
        if (strategy == QueueStrategy.LOTTERY && queue.getDrawnAt() == null
                && entry.joinedBefore(queue.getSalesStartAt())) {
            return new QueueStatusResponse(eventId, null, null, QueueStatus.WAITING_FOR_DRAW, null);
        }

        Instant now = clock.instant();
        QueueStatus status = entry.statusAt(now, admissionTtl);
        long ahead = status == QueueStatus.WAITING ? Math.max(entry.getPosition() - queue.getAdmittedUpTo() - 1, 0) : 0;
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
            if (strategy == QueueStrategy.LOTTERY && queue.getDrawnAt() == null) {
                draw(queue.getEventId(), queue.getSalesStartAt(), now);
            }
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
     * LOTTERY: gives everyone who joined BEFORE salesStartAt a random place 1..N, once per queue. Users who joined
     * after the sale opened (even in the seconds before this job ran) are not in the draw: they keep their numbers
     * N+1, N+2... in arrival order. All steps in one transaction: if anything fails, nobody's place changes.
     * Nobody is admitted before the draw (admitted_up_to is still 0), so no admitted user loses the place.
     */
    private void draw(UUID eventId, Instant salesStartAt, Instant now) {
        transactionTemplate.executeWithoutResult(transaction -> {
            if (queueRepository.markDrawn(eventId, now) == 0) {
                return;   // another booking instance made the draw a moment ago
            }
            long drawnUpTo = entryRepository.lastPositionBefore(eventId, salesStartAt);
            entryRepository.setAsideForDraw(eventId, drawnUpTo);
            entryRepository.drawPlaces(eventId, now);
        });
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
