package ro.ticketing.booking.reservation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * expiresAt lets the frontend show a countdown ("you have 9:41 left to pay").
 * seats: numbered seats; standingTickets: tickets in standing sectors. One of the two lists is empty.
 */
record ReservationResponse(
        UUID id,
        UUID eventId,
        BigDecimal totalPrice,
        ReservationStatus status,
        Instant expiresAt,
        Instant createdAt,
        List<SeatLine> seats,
        List<StandingLine> standingTickets
) {

    record SeatLine(UUID seatId, BigDecimal price) {
    }

    record StandingLine(UUID sectorId, int quantity, BigDecimal unitPrice) {
    }

    /** now: the status is computed for this moment (see Reservation.currentStatus). */
    static ReservationResponse from(Reservation reservation, Instant now) {
        List<SeatLine> seats = reservation.getSeats().stream()
                .map(seat -> new SeatLine(seat.getSeatId(), seat.getPrice()))
                .toList();
        List<StandingLine> standingTickets = reservation.getStandingTickets().stream()
                .map(tickets -> new StandingLine(tickets.getSectorId(), tickets.getQuantity(), tickets.getUnitPrice()))
                .toList();
        return new ReservationResponse(
                reservation.getId(),
                reservation.getEventId(),
                reservation.getTotalPrice(),
                reservation.currentStatus(now),
                reservation.getExpiresAt(),
                reservation.getCreatedAt(),
                seats,
                standingTickets);
    }
}
