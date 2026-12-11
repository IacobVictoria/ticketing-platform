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

/**
 * "quantity tickets in a standing sector" inside a reservation (no seat numbers).
 * While releasedAt is null, they are counted in standing_sector_counters.held.
 */
@Entity
@Table(name = "reservation_standing_tickets")
class ReservationStandingTicket {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private UUID sectorId;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    /** Set in bulk by ReservationStandingTicketRepository.releaseTicketsOf, together with the counter. */
    private Instant releasedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected ReservationStandingTicket() {
    }

    /** Created only through Reservation.addStandingTickets. */
    ReservationStandingTicket(Reservation reservation, UUID sectorId, int quantity, BigDecimal unitPrice) {
        this.reservation = reservation;
        this.eventId = reservation.getEventId();
        this.sectorId = sectorId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
    }

    UUID getSectorId() {
        return sectorId;
    }

    int getQuantity() {
        return quantity;
    }

    BigDecimal getUnitPrice() {
        return unitPrice;
    }
}
