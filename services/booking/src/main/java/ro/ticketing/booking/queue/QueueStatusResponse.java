package ro.ticketing.booking.queue;

import java.time.Instant;
import java.util.UUID;

/**
 * What the queue page shows: "you are number 1234, 856 people are ahead of you".
 * position and ahead: null while WAITING_FOR_DRAW (the lottery has not given places yet).
 * admissionExpiresAt: set once admitted, until when reservations are allowed.
 */
record QueueStatusResponse(
        UUID eventId,
        Long position,
        Long ahead,
        QueueStatus status,
        Instant admissionExpiresAt
) {
}
