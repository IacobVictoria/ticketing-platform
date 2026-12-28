package ro.ticketing.booking.queue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * The queue of one event, described by two numbers. Only read through JPA: it is created and changed with
 * the atomic SQL statements in EventQueueRepository, so this class has no setters.
 */
@Entity
@Table(name = "event_queues")
class EventQueue {

    /** Not generated: it is the event's id from platform. */
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private Instant salesStartAt;

    @Column(nullable = false)
    private long lastPosition;

    @Column(nullable = false)
    private long admittedUpTo;

    /** LOTTERY: when the places were drawn; null before the draw. */
    private Instant drawnAt;

    protected EventQueue() {
    }

    UUID getEventId() {
        return eventId;
    }

    Instant getSalesStartAt() {
        return salesStartAt;
    }

    long getLastPosition() {
        return lastPosition;
    }

    long getAdmittedUpTo() {
        return admittedUpTo;
    }

    Instant getDrawnAt() {
        return drawnAt;
    }
}
