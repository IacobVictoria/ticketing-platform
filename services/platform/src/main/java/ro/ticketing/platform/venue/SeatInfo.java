package ro.ticketing.platform.venue;

import java.util.UUID;

/** A seat with its sector, as the venue module shows it to other modules (Seat itself stays package-private). */
public record SeatInfo(UUID seatId, UUID sectorId, String sectorName, String rowLabel, int seatNumber) {
}
