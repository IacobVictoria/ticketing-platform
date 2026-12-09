package ro.ticketing.platform.event;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import ro.ticketing.platform.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** The ticket price of one sector at one event. */
@Entity
@Table(name = "event_sector_prices")
class EventSectorPrice extends BaseEntity {

    @Column(nullable = false)
    private UUID eventId;

    /** Sectors live in the venue module, so we keep only their id (the DB still has a foreign key). */
    @Column(nullable = false)
    private UUID sectorId;

    /** BigDecimal, not double: 0.1 + 0.2 is exactly 0.3 only with BigDecimal. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    protected EventSectorPrice() {
    }

    EventSectorPrice(UUID eventId, UUID sectorId, BigDecimal price) {
        this.eventId = eventId;
        this.sectorId = sectorId;
        this.price = price;
    }

    void changePrice(BigDecimal price) {
        this.price = price;
    }

    UUID getEventId() {
        return eventId;
    }

    UUID getSectorId() {
        return sectorId;
    }

    BigDecimal getPrice() {
        return price;
    }
}
