package ro.ticketing.platform.event;

import ro.ticketing.platform.venue.SectorKind;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Everything the booking service needs to sell tickets in one sector of an event, in a single call.
 * For a STANDING sector (e.g. the pitch) booking sells up to "capacity" tickets, without seat numbers.
 * capacity is null for a SEATED sector: there, every ticket is a seat (see EventSeatResponse).
 */
record EventSectorResponse(
        UUID eventId,
        EventStatus eventStatus,
        Instant salesStartAt,
        UUID sectorId,
        String sectorName,
        SectorKind kind,
        Integer capacity,
        BigDecimal price
) {
}
