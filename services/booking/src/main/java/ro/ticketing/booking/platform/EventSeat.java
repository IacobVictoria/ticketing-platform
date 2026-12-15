package ro.ticketing.booking.platform;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** What platform answers to GET /api/events/{eventId}/seats/{seatId} (EventSeatResponse over there). */
public record EventSeat(
        UUID eventId,
        String eventStatus,
        Instant salesStartAt,
        UUID seatId,
        UUID sectorId,
        String sectorName,
        String rowLabel,
        int seatNumber,
        BigDecimal price
) {
}
