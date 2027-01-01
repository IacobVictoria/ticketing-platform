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

    /**
     * The seats of this event that nobody else can reserve right now: paid, or reserved and still within
     * their 10 minutes. A reservation whose time is up counts as free already, even before the job runs (A1).
     * Fast even with many rows: it is served by the unique index (event_id, seat_id) WHERE released_at IS NULL.
     */
    @Query("""
            select s.seatId from ReservationSeat s
            where s.eventId = :eventId
              and s.releasedAt is null
              and (s.reservation.status = ro.ticketing.booking.reservation.ReservationStatus.PAID
                   or s.reservation.expiresAt > :now)
            """)
    List<UUID> findTakenSeatIds(@Param("eventId") UUID eventId, @Param("now") Instant now);

    /**
     * Which of these seats are taken right now (same rule as findTakenSeatIds). Used after a conflict,
     * to tell the user WHICH seat someone else was faster on.
     */
    @Query("""
            select s.seatId from ReservationSeat s
            where s.eventId = :eventId
              and s.seatId in :seatIds
              and s.releasedAt is null
              and (s.reservation.status = ro.ticketing.booking.reservation.ReservationStatus.PAID
                   or s.reservation.expiresAt > :now)
            """)
    List<UUID> findTakenSeatIdsAmong(@Param("eventId") UUID eventId,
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
