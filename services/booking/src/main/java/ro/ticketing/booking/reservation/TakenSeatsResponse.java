package ro.ticketing.booking.reservation;

import java.util.List;
import java.util.UUID;

/** The seats of the event that are paid or reserved right now; every other seat with a price is free. */
record TakenSeatsResponse(UUID eventId, List<UUID> seatIds) {
}
