package ro.ticketing.booking.reservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    /** Only the owner sees a reservation; for anyone else it does not exist. */
    Optional<Reservation> findByIdAndUserId(UUID id, UUID userId);

    /**
     * One UPDATE for all overdue reservations (not "load each one, change it, save it").
     * A bulk UPDATE skips @UpdateTimestamp, so updatedAt is set by hand. Returns how many rows changed.
     */
    @Transactional
    @Modifying
    @Query("""
            update Reservation r
            set r.status = ro.ticketing.booking.reservation.ReservationStatus.EXPIRED, r.updatedAt = :now
            where r.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and r.expiresAt <= :now
            """)
    int expireAllOverdue(@Param("now") Instant now);

    /** The same, for a single seat: run right before reserving it, so we never wait for the job. */
    @Transactional
    @Modifying
    @Query("""
            update Reservation r
            set r.status = ro.ticketing.booking.reservation.ReservationStatus.EXPIRED, r.updatedAt = :now
            where r.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and r.expiresAt <= :now
              and r.eventId = :eventId
              and r.seatId = :seatId
            """)
    int expireOverdueForSeat(@Param("eventId") UUID eventId, @Param("seatId") UUID seatId, @Param("now") Instant now);
}
