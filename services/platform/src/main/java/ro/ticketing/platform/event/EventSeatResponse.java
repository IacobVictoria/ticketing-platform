package ro.ticketing.platform.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Everything the booking service needs to know about one seat at one event, in a single call:
 * does the seat belong to the event's venue, what does it cost, and is the event on sale.
 */
record EventSeatResponse(
        UUID eventId,
        EventStatus eventStatus,
        Instant salesStartAt,
        UUID seatId,
        UUID sectorId,
        String sectorName,
        String rowLabel,
        int seatNumber,
        BigDecimal price
) {
}
