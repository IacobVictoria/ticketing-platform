package ro.ticketing.booking.platform;

import java.time.Instant;
import java.util.UUID;

/** The part of platform's GET /api/events/{id} (EventResponse over there) that booking needs. */
public record EventInfo(UUID id, String status, Instant salesStartAt) {
}
