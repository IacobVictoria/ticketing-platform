package ro.ticketing.booking.reservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Like ReservationRepository, the @Modifying method runs inside the transaction opened by ReservationService. */
interface ReservationSeatRepository extends JpaRepository<ReservationSeat, UUID> {

    /**
     * Reservations that still hold one of these seats although their 10 minutes are over.
     * They are expired right before a new reservation, so the new user never waits for the job.
     */
    @Query("""
            select distinct s.reservation.id from ReservationSeat s
            where s.eventId = :eventId
              and s.seatId in :seatIds
              and s.releasedAt is null
              and s.reservation.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and s.reservation.expiresAt <= :now
            """)
    List<UUID> findOverdueReservationsHolding(@Param("eventId") UUID eventId,
            @Param("seatIds") Collection<UUID> seatIds, @Param("now") Instant now);

    /** Frees ALL seats of these reservations at once: from now on, others can reserve them. */
    @Modifying
    @Query("""
            update ReservationSeat s
            set s.releasedAt = :now, s.updatedAt = :now
            where s.reservation.id in :reservationIds
              and s.releasedAt is null
            """)
    int releaseSeatsOf(@Param("reservationIds") List<UUID> reservationIds, @Param("now") Instant now);
}
