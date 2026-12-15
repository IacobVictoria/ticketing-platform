package ro.ticketing.booking.platform;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * What platform answers to GET /api/events/{eventId}/sectors/{sectorId} (EventSectorResponse over there).
 * kind is "SEATED" or "STANDING"; capacity is set only for STANDING sectors.
 */
public record EventSector(
        UUID eventId,
        String eventStatus,
        Instant salesStartAt,
        UUID sectorId,
        String sectorName,
        String kind,
        Integer capacity,
        BigDecimal price
) {
}
