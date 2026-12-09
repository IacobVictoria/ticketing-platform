package ro.ticketing.platform.event;

import ro.ticketing.platform.error.BusinessRuleException;

import java.time.Instant;
import java.util.Map;

class SalesStartInvalidException extends BusinessRuleException {

    SalesStartInvalidException(Instant salesStartAt, Instant startsAt) {
        super("EVENT_SALES_START_INVALID", "Ticket sales must start before the event starts",
                Map.of("salesStartAt", salesStartAt, "startsAt", startsAt));
    }
}
