package ro.ticketing.booking.queue;

import java.time.Instant;
import java.util.UUID;

/**
 * What the queue page shows: "you are number 1234, 856 people are ahead of you".
 * admissionExpiresAt: set once admitted, until when reservations are allowed.
 */
record QueueStatusResponse(
        UUID eventId,
        long position,
        long ahead,
        QueueStatus status,
        Instant admissionExpiresAt
) {
}
