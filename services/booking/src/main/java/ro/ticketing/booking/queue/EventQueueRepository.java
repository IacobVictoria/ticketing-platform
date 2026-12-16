package ro.ticketing.booking.queue;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The writing methods run inside the transaction opened by QueueService (transactionTemplate). */
interface EventQueueRepository extends JpaRepository<EventQueue, UUID> {

    /** Created by the first user who joins. If two users create it at the same moment, the second does nothing. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO event_queues (event_id, sales_start_at, last_position, admitted_up_to, created_at, updated_at)
            VALUES (:eventId, :salesStartAt, 0, 0, :now, :now)
            ON CONFLICT (event_id) DO NOTHING
            """)
    void createIfMissing(@Param("eventId") UUID eventId, @Param("salesStartAt") Instant salesStartAt,
            @Param("now") Instant now);

    /**
     * Gives the next number in the queue: adds 1 to last_position and returns the new value, in ONE statement.
     * Postgres locks the row, so simultaneous joins get 1, 2, 3... one after the other: no duplicates, no gaps.
     * (WITH ... SELECT: the UPDATE ... RETURNING inside a query, so its result can be read.)
     */
    @Query(nativeQuery = true, value = """
            WITH next AS (
                UPDATE event_queues
                SET last_position = last_position + 1, updated_at = :now
                WHERE event_id = :eventId
                RETURNING last_position
            )
            SELECT last_position FROM next
            """)
    long takeNextPosition(@Param("eventId") UUID eventId, @Param("now") Instant now);

    /** Queues whose sale has started and that still have people waiting. */
    @Query("""
            select q from EventQueue q
            where q.salesStartAt <= :now
              and q.admittedUpTo < q.lastPosition
            """)
    List<EventQueue> findReadyToAdmit(@Param("now") Instant now);

    /**
     * Moves admitted_up_to from "from" to "to". The "admittedUpTo = :from" condition makes it safe with several
     * booking instances: if another instance already moved it, this changes 0 rows and the batch is not let in twice.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE event_queues
            SET admitted_up_to = :to, updated_at = :now
            WHERE event_id = :eventId AND admitted_up_to = :from
            """)
    int advanceAdmitted(@Param("eventId") UUID eventId, @Param("from") long from, @Param("to") long to,
            @Param("now") Instant now);

    /**
     * LOTTERY, step 1 of the draw: marks the queue as drawn and returns its last_position, or null if it was
     * already drawn (by another booking instance). The UPDATE also locks the queue's row until the transaction ends,
     * so users who join meanwhile wait and then get numbers after the drawn ones.
     */
    @Query(nativeQuery = true, value = """
            WITH drawn AS (
                UPDATE event_queues
                SET drawn_at = :now, updated_at = :now
                WHERE event_id = :eventId AND drawn_at IS NULL
                RETURNING last_position
            )
            SELECT last_position FROM drawn
            """)
    Long markDrawn(@Param("eventId") UUID eventId, @Param("now") Instant now);
}
