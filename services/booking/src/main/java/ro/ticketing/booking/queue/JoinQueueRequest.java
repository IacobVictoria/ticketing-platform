package ro.ticketing.booking.queue;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** The user comes from the JWT, like for reservations. */
record JoinQueueRequest(@NotNull UUID eventId) {
}
