package ro.ticketing.platform.event;

import ro.ticketing.platform.error.BusinessRuleException;

import java.util.Map;
import java.util.UUID;

class EventVenueMissingException extends BusinessRuleException {

    EventVenueMissingException(UUID eventId) {
        super("EVENT_VENUE_MISSING", "The event has no venue yet", Map.of("eventId", eventId));
    }
}
