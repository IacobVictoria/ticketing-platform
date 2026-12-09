package ro.ticketing.booking.reservation;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** The user id is not in the body: it comes from the JWT, so nobody can reserve in someone else's name. */
record CreateReservationRequest(
        @NotNull UUID eventId,
        @NotNull UUID seatId
) {
}
