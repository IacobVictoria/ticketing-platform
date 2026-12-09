package ro.ticketing.booking.reservation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** expiresAt lets the frontend show a countdown ("you have 9:41 left to pay"). */
record ReservationResponse(
        UUID id,
        UUID eventId,
        UUID seatId,
        BigDecimal price,
        ReservationStatus status,
        Instant expiresAt,
        Instant createdAt
) {

    static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getEventId(),
                reservation.getSeatId(),
                reservation.getPrice(),
                reservation.getStatus(),
                reservation.getExpiresAt(),
                reservation.getCreatedAt());
    }
}
