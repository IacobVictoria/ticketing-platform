package ro.ticketing.booking.reservation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** "quantity tickets in this standing sector". Same limit as for seats: at most 10 in one reservation. */
record CreateStandingReservationRequest(
        @NotNull UUID eventId,
        @NotNull UUID sectorId,
        @NotNull @Min(1) @Max(CreateReservationRequest.MAX_SEATS) Integer quantity
) {
}
