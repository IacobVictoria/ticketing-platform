package ro.ticketing.platform.event;

import java.math.BigDecimal;
import java.util.UUID;

record PriceResponse(UUID sectorId, BigDecimal price) {

    static PriceResponse from(EventSectorPrice price) {
        return new PriceResponse(price.getSectorId(), price.getPrice());
    }
}
