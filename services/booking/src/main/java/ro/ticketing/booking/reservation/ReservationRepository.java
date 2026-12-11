package ro.ticketing.booking.reservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The @Modifying methods have no @Transactional of their own: ReservationService always calls them inside
 * transactionTemplate.execute(...), together with ReservationSeatRepository.releaseSeatsOf, so the status
 * change and the release of the seats are saved together or not at all.
 */
interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    /**
     * Only the owner sees a reservation; for anyone else it does not exist.
     * "join fetch" loads the seats and the standing tickets in the same query: the response needs them, and
     * outside a transaction a lazy collection could not be loaded later (LazyInitializationException).
     * Like Laravel's with(['seats', 'standingTickets']).
     */
    @Query("""
            select r from Reservation r
            left join fetch r.seats
            left join fetch r.standingTickets
            where r.id = :id and r.userId = :userId
            """)
    Optional<Reservation> findWithTickets(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Reservations whose 10 minutes are over but are still marked RESERVED (the job's work list). */
    @Query("""
            select r.id from Reservation r
            where r.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and r.expiresAt <= :now
            """)
    List<UUID> findOverdueIds(@Param("now") Instant now);

    /**
     * One UPDATE for all the given reservations. "status = RESERVED" in the WHERE: a reservation that was
     * cancelled in the meantime is left as it is. A bulk UPDATE skips @UpdateTimestamp, so updatedAt is set by hand.
     */
    @Modifying
    @Query("""
            update Reservation r
            set r.status = ro.ticketing.booking.reservation.ReservationStatus.EXPIRED, r.updatedAt = :now
            where r.id in :ids
              and r.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
            """)
    int markExpired(@Param("ids") List<UUID> ids, @Param("now") Instant now);

    /**
     * Cancels the reservation only if it is still active at this moment (RESERVED and not past its expiry).
     * Check and change happen in ONE statement, so nothing can slip in between: if the job expires it
     * (or, later, the payment marks it PAID) a millisecond earlier, this matches 0 rows instead of overwriting it.
     */
    @Modifying
    @Query("""
            update Reservation r
            set r.status = ro.ticketing.booking.reservation.ReservationStatus.CANCELLED, r.updatedAt = :now
            where r.id = :id
              and r.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and r.expiresAt > :now
            """)
    int cancelIfActive(@Param("id") UUID id, @Param("now") Instant now);
}
