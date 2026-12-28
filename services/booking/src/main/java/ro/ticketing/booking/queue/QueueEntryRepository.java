package ro.ticketing.booking.queue;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface QueueEntryRepository extends JpaRepository<QueueEntry, UUID> {

    /** Served by the unique index (event_id, user_id). */
    Optional<QueueEntry> findByEventIdAndUserId(UUID eventId, UUID userId);

    /** Lets in one batch: positions from+1 ... to (served by the unique index on event_id, position). */
    @Modifying
    @Query("""
            update QueueEntry e
            set e.admittedAt = :now, e.updatedAt = :now
            where e.eventId = :eventId
              and e.position > :from and e.position <= :to
            """)
    int markAdmitted(@Param("eventId") UUID eventId, @Param("from") long from, @Param("to") long to,
            @Param("now") Instant now);

    /**
     * LOTTERY: the last arrival number given before the sale opened (0 if nobody came early).
     * Arrival numbers grow with the arrival time, so the users who came before the sale are exactly 1..this number;
     * those who came later (even if before the draw) keep their numbers after them, in arrival order.
     */
    @Query("""
            select coalesce(max(e.position), 0) from QueueEntry e
            where e.eventId = :eventId and e.createdAt < :salesStartAt
            """)
    long lastPositionBefore(@Param("eventId") UUID eventId, @Param("salesStartAt") Instant salesStartAt);

    /**
     * LOTTERY, step 2 of the draw: moves the places 1..drawnUpTo out of the way (to -1..-drawnUpTo).
     * Needed because the unique index (event_id, position) is checked row by row: shuffling in place
     * would briefly give two users the same number.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE queue_entries
            SET position = -position
            WHERE event_id = :eventId AND position BETWEEN 1 AND :drawnUpTo
            """)
    int setAsideForDraw(@Param("eventId") UUID eventId, @Param("drawnUpTo") long drawnUpTo);

    /**
     * LOTTERY, step 3 of the draw: gives the set-aside users the places 1..N in a random order.
     * row_number() OVER (ORDER BY random()) numbers the rows 1, 2, 3... after sorting them randomly.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE queue_entries e
            SET position = drawn.new_position, updated_at = :now
            FROM (
                SELECT id, row_number() OVER (ORDER BY random()) AS new_position
                FROM queue_entries
                WHERE event_id = :eventId AND position < 0
            ) drawn
            WHERE e.id = drawn.id
            """)
    int drawPlaces(@Param("eventId") UUID eventId, @Param("now") Instant now);
}
