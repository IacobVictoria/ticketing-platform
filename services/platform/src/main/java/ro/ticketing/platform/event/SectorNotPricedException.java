package ro.ticketing.platform.event;

import ro.ticketing.platform.error.BusinessRuleException;

import java.util.Map;
import java.util.UUID;

/** The sector exists, but the admin did not give it a price for this event, so its seats are not on sale. */
class SectorNotPricedException extends BusinessRuleException {

    SectorNotPricedException(UUID eventId, UUID sectorId) {
        super("SECTOR_NOT_ON_SALE", "Sector %s has no price for event %s".formatted(sectorId, eventId),
                Map.of("eventId", eventId, "sectorId", sectorId));
    }
}
