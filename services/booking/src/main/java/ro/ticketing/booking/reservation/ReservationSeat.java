package ro.ticketing.booking.reservation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One seat of a reservation. While releasedAt is null, the seat is taken (the unique index guards this). */
@Entity
@Table(name = "reservation_seats")
class ReservationSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID seatId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    /** Set in bulk by ReservationSeatRepository.releaseSeatsOf when the reservation expires or is cancelled. */
    private Instant releasedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected ReservationSeat() {
    }

    /** Created only through Reservation.addSeat, so a seat always belongs to a reservation of the same event. */
    ReservationSeat(Reservation reservation, UUID seatId, BigDecimal price) {
        this.reservation = reservation;
        this.eventId = reservation.getEventId();
        this.seatId = seatId;
        this.price = price;
    }

    UUID getSeatId() {
        return seatId;
    }

    BigDecimal getPrice() {
        return price;
    }
}
