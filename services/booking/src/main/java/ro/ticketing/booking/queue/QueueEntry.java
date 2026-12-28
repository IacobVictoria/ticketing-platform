package ro.ticketing.booking.queue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** One user's place in the queue of one event. */
@Entity
@Table(name = "queue_entries")
class QueueEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID userId;

    /** 1 for the first user who joined, 2 for the second... (FIFO: first come, first served). */
    @Column(nullable = false)
    private long position;

    /** Set in bulk by the admission job (QueueEntryRepository.markAdmitted). */
    private Instant admittedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected QueueEntry() {
    }

    QueueEntry(UUID eventId, UUID userId, long position) {
        this.eventId = eventId;
        this.userId = userId;
        this.position = position;
    }

    /** Computed, like Reservation.currentStatus: the admission expires by itself, no job needed. */
    QueueStatus statusAt(Instant now, Duration admissionTtl) {
        if (admittedAt == null) {
            return QueueStatus.WAITING;
        }
        return now.isBefore(admissionExpiresAt(admissionTtl)) ? QueueStatus.ADMITTED : QueueStatus.ADMISSION_EXPIRED;
    }

    /** Until when an admitted user may start reservations; null while waiting. */
    Instant admissionExpiresAt(Duration admissionTtl) {
        return admittedAt == null ? null : admittedAt.plus(admissionTtl);
    }

    UUID getEventId() {
        return eventId;
    }

    long getPosition() {
        return position;
    }

    /** LOTTERY: only users who joined before the sale opened take part in the draw. */
    boolean joinedBefore(Instant salesStartAt) {
        return createdAt.isBefore(salesStartAt);
    }
}
