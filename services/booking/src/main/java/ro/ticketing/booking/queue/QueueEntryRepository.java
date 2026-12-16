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
}
