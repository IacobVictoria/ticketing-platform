package ro.ticketing.booking.reservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Standing tickets and the sector counters. The counter table has no entity: it is only changed with
 * the three native SQL statements below, each one atomic. Like the other repositories, the @Modifying
 * methods run inside the transaction opened by ReservationService.
 */
interface ReservationStandingTicketRepository extends JpaRepository<ReservationStandingTicket, UUID> {

    /** Reservations that still hold tickets in this sector although their 10 minutes are over. */
    @Query("""
            select distinct t.reservation.id from ReservationStandingTicket t
            where t.eventId = :eventId
              and t.sectorId = :sectorId
              and t.releasedAt is null
              and t.reservation.status = ro.ticketing.booking.reservation.ReservationStatus.RESERVED
              and t.reservation.expiresAt <= :now
            """)
    List<UUID> findOverdueReservationsHolding(@Param("eventId") UUID eventId, @Param("sectorId") UUID sectorId,
            @Param("now") Instant now);

    /**
     * How many tickets each standing sector of the event has taken right now: paid, or reserved and still
     * within their 10 minutes. Same rule as the taken seats (A4): an overdue reservation already counts as free.
     * Computed from the tickets, not from the counter, which still includes overdue tickets until they are given back.
     */
    @Query("""
            select new ro.ticketing.booking.reservation.TakenStandingTickets(t.sectorId, sum(t.quantity))
            from ReservationStandingTicket t
            where t.eventId = :eventId
              and t.releasedAt is null
              and (t.reservation.status = ro.ticketing.booking.reservation.ReservationStatus.PAID
                   or t.reservation.expiresAt > :now)
            group by t.sectorId
            """)
    List<TakenStandingTickets> countTakenTickets(@Param("eventId") UUID eventId, @Param("now") Instant now);

    /**
     * Creates the counter of the sector the first time someone reserves there.
     * ON CONFLICT DO NOTHING: if it already exists (or another request creates it at the same moment), nothing happens.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO standing_sector_counters (event_id, sector_id, capacity, held, created_at, updated_at)
            VALUES (:eventId, :sectorId, :capacity, 0, :now, :now)
            ON CONFLICT (event_id, sector_id) DO NOTHING
            """)
    void createCounterIfMissing(@Param("eventId") UUID eventId, @Param("sectorId") UUID sectorId,
            @Param("capacity") int capacity, @Param("now") Instant now);

    /**
     * THE anti-overselling guarantee: takes "quantity" tickets only if they still fit in the capacity.
     * Check and change are ONE statement: Postgres locks the counter row, so simultaneous requests
     * go one after the other and each one sees the value left by the previous one.
     * Returns 1 if the tickets were taken, 0 if there are not enough left.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE standing_sector_counters
            SET held = held + :quantity, updated_at = :now
            WHERE event_id = :eventId AND sector_id = :sectorId
              AND held + :quantity <= capacity
            """)
    int takeTickets(@Param("eventId") UUID eventId, @Param("sectorId") UUID sectorId,
            @Param("quantity") int quantity, @Param("now") Instant now);

    /**
     * Gives the tickets of these reservations back to their sector counters, in ONE statement:
     *   1. "released" marks the not-yet-released tickets as released and returns them;
     *   2. the main UPDATE subtracts exactly those quantities from the counters.
     * If the job and a new reservation release the same reservation at the same moment, the second
     * statement waits for the first, then finds released_at already set: the tickets are given back only once.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            WITH released AS (
                UPDATE reservation_standing_tickets
                SET released_at = :now, updated_at = :now
                WHERE reservation_id IN (:reservationIds) AND released_at IS NULL
                RETURNING event_id, sector_id, quantity
            )
            UPDATE standing_sector_counters c
            SET held = c.held - r.total, updated_at = :now
            FROM (SELECT event_id, sector_id, SUM(quantity) AS total
                  FROM released
                  GROUP BY event_id, sector_id) r
            WHERE c.event_id = r.event_id AND c.sector_id = r.sector_id
            """)
    int releaseTicketsOf(@Param("reservationIds") List<UUID> reservationIds, @Param("now") Instant now);
}
