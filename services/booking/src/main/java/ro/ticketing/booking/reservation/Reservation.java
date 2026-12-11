package ro.ticketing.booking.reservation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reservations")
class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID seatId;

    @Column(nullable = false)
    private UUID userId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(nullable = false)
    private Instant expiresAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Reservation() {
    }

    /** A new reservation always starts as RESERVED and holds the seat until expiresAt. */
    Reservation(UUID eventId, UUID seatId, UUID userId, BigDecimal price, Instant expiresAt) {
        this.eventId = eventId;
        this.seatId = seatId;
        this.userId = userId;
        this.price = price;
        this.expiresAt = expiresAt;
        this.status = ReservationStatus.RESERVED;
    }

    /**
     * The status as it really is at this moment. The background job marks overdue reservations as EXPIRED
     * only every 30 seconds, so a RESERVED row whose time is up must already count as EXPIRED.
     * Same rule as the SQL in ReservationRepository: expired when expires_at <= now.
     */
    ReservationStatus currentStatus(Instant now) {
        if (status == ReservationStatus.RESERVED && !expiresAt.isAfter(now)) {
            return ReservationStatus.EXPIRED;
        }
        return status;
    }

    UUID getId() {
        return id;
    }

    UUID getEventId() {
        return eventId;
    }

    UUID getSeatId() {
        return seatId;
    }

    UUID getUserId() {
        return userId;
    }

    BigDecimal getPrice() {
        return price;
    }

    ReservationStatus getStatus() {
        return status;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}
