package ro.ticketing.platform.event;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ro.ticketing.platform.venue.SeatInfo;
import ro.ticketing.platform.venue.SectorInfo;
import ro.ticketing.platform.venue.VenueService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class EventService {

    private final EventRepository eventRepository;
    private final EventSectorPriceRepository priceRepository;
    private final VenueService venueService;
    private final Clock clock;

    EventService(EventRepository eventRepository, EventSectorPriceRepository priceRepository,
            VenueService venueService, Clock clock) {
        this.eventRepository = eventRepository;
        this.priceRepository = priceRepository;
        this.venueService = venueService;
        this.clock = clock;
    }

    @Transactional
    Event create(String name, String description, Instant startsAt, Instant salesStartAt, UUID venueId) {
        if (!startsAt.isAfter(clock.instant())) {
            throw new EventStartInPastException(startsAt);
        }
        if (!salesStartAt.isBefore(startsAt)) {
            throw new SalesStartInvalidException(salesStartAt, startsAt);
        }
        if (venueId != null) {
            venueService.requireExists(venueId);
        }
        return eventRepository.save(new Event(name, description, startsAt, salesStartAt, venueId));
    }

    Event getById(UUID id) {
        return eventRepository.findById(id).orElseThrow(() -> new EventNotFoundException(id));
    }

    /** Drafts are not public yet: to anyone who may not see them, they do not exist (404, not 403). */
    Event getVisible(UUID id, boolean canSeeDrafts) {
        Event event = getById(id);
        if (event.getStatus() == EventStatus.DRAFT && !canSeeDrafts) {
            throw new EventNotFoundException(id);
        }
        return event;
    }

    List<Event> listPublished() {
        return eventRepository.findByStatusOrderByStartsAtAsc(EventStatus.PUBLISHED);
    }

    @Transactional
    Event publish(UUID id) {
        Event event = getById(id);
        event.publish();
        return event;
    }

    /** The old prices belonged to the old venue's sectors, so a new venue starts without prices. */
    @Transactional
    Event assignVenue(UUID id, UUID venueId) {
        Event event = getById(id);
        venueService.requireExists(venueId);
        boolean venueChanged = !venueId.equals(event.getVenueId());
        event.assignVenue(venueId);
        if (venueChanged) {
            priceRepository.deleteByEventId(id);
        }
        return event;
    }

    @Transactional
    Event cancel(UUID id) {
        Event event = getById(id);
        event.cancel();
        return event;
    }

    /** Creates the price of a sector, or changes it if it already has one. */
    @Transactional
    EventSectorPrice setPrice(UUID eventId, UUID sectorId, BigDecimal price) {
        Event event = getById(eventId);
        event.checkPricesCanChange();
        venueService.requireSectorInVenue(event.getVenueId(), sectorId);

        Optional<EventSectorPrice> existing = priceRepository.findByEventIdAndSectorId(eventId, sectorId);
        if (existing.isPresent()) {
            existing.get().changePrice(price);
            return existing.get();
        }
        return priceRepository.save(new EventSectorPrice(eventId, sectorId, price));
    }

    List<EventSectorPrice> prices(UUID eventId, boolean canSeeDrafts) {
        getVisible(eventId, canSeeDrafts);
        return priceRepository.findByEventId(eventId);
    }

    /** Used by the booking service before it sells tickets in a sector (mainly STANDING sectors). */
    EventSectorResponse getSector(UUID eventId, UUID sectorId, boolean canSeeDrafts) {
        Event event = getVisible(eventId, canSeeDrafts);
        if (event.getVenueId() == null) {
            throw new EventVenueMissingException(eventId);
        }
        SectorInfo sector = venueService.findSector(event.getVenueId(), sectorId);
        EventSectorPrice price = priceRepository.findByEventIdAndSectorId(eventId, sectorId)
                .orElseThrow(() -> new SectorNotPricedException(eventId, sectorId));

        return new EventSectorResponse(event.getId(), event.getStatus(), event.getSalesStartAt(),
                sector.sectorId(), sector.name(), sector.kind(), sector.capacity(), price.getPrice());
    }

    /** Used by the booking service before it reserves a seat. */
    EventSeatResponse getSeat(UUID eventId, UUID seatId, boolean canSeeDrafts) {
        Event event = getVisible(eventId, canSeeDrafts);
        if (event.getVenueId() == null) {
            throw new EventVenueMissingException(eventId);
        }
        SeatInfo seat = venueService.findSeat(event.getVenueId(), seatId);
        EventSectorPrice price = priceRepository.findByEventIdAndSectorId(eventId, seat.sectorId())
                .orElseThrow(() -> new SectorNotPricedException(eventId, seat.sectorId()));

        return new EventSeatResponse(event.getId(), event.getStatus(), event.getSalesStartAt(),
                seat.seatId(), seat.sectorId(), seat.sectorName(), seat.rowLabel(), seat.seatNumber(),
                price.getPrice());
    }
}
