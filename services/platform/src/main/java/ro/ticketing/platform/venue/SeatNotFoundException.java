package ro.ticketing.platform.venue;

import ro.ticketing.platform.error.NotFoundException;

import java.util.Map;
import java.util.UUID;

class SeatNotFoundException extends NotFoundException {

    SeatNotFoundException(UUID venueId, UUID seatId) {
        super("SEAT_NOT_FOUND", "Seat %s not found in venue %s".formatted(seatId, venueId),
                Map.of("venueId", venueId, "seatId", seatId));
    }
}
