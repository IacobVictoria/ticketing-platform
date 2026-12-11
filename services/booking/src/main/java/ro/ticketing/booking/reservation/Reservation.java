package ro.ticketing.booking.reservation;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One or more seats held by one user for one event, all with the same 10-minute deadline. */
@Entity
@Table(name = "reservations")
class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID userId;

    /** Sum of the seat prices: what the user will pay. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(nullable = false)
    private Instant expiresAt;

    /**
     * cascade = PERSIST: saving the reservation also inserts its seats, in the same transaction.
     * Like Laravel's $reservation->seats()->createMany(...), but done by Hibernate on save.
     */
    @OneToMany(mappedBy = "reservation", cascade = CascadeType.PERSIST)
    private List<ReservationSeat> seats = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Reservation() {
    }

    /** A new reservation always starts as RESERVED; seats are added with addSeat before saving. */
    Reservation(UUID eventId, UUID userId, Instant expiresAt) {
        this.eventId = eventId;
        this.userId = userId;
        this.expiresAt = expiresAt;
        this.status = ReservationStatus.RESERVED;
    }

    void addSeat(UUID seatId, BigDecimal price) {
        seats.add(new ReservationSeat(this, seatId, price));
        totalPrice = totalPrice.add(price);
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

    UUID getUserId() {
        return userId;
    }

    BigDecimal getTotalPrice() {
        return totalPrice;
    }

    ReservationStatus getStatus() {
        return status;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    List<ReservationSeat> getSeats() {
        return seats;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}
