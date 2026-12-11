package ro.ticketing.booking.reservation;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/**
 * The user id is not in the body: it comes from the JWT, so nobody can reserve in someone else's name.
 * Set, not List: the same seat sent twice counts once.
 */
record CreateReservationRequest(
        @NotNull UUID eventId,
        @NotEmpty @Size(max = CreateReservationRequest.MAX_SEATS) Set<@NotNull UUID> seatIds
) {

    /** At most this many seats in one reservation (a group of friends, not a reseller). */
    static final int MAX_SEATS = 10;
}
