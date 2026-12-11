package ro.ticketing.booking.reservation;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Clock;
import java.util.UUID;

@RestController
@RequestMapping("/api/reservations")
class ReservationController {

    private final ReservationService reservationService;
    private final Clock clock;

    ReservationController(ReservationService reservationService, Clock clock) {
        this.reservationService = reservationService;
        this.clock = clock;
    }

    /** @AuthenticationPrincipal Jwt = the already checked token; its "sub" is the user's id (set by platform). */
    @PostMapping
    ResponseEntity<ReservationResponse> create(@Valid @RequestBody CreateReservationRequest request,
            @AuthenticationPrincipal Jwt jwt, UriComponentsBuilder uriBuilder) {
        UUID userId = UUID.fromString(jwt.getSubject());
        Reservation reservation = reservationService.reserve(userId, request.eventId(), request.seatIds());
        URI location = uriBuilder.path("/api/reservations/{id}").buildAndExpand(reservation.getId()).toUri();
        return ResponseEntity.created(location).body(ReservationResponse.from(reservation, clock.instant()));
    }

    /** Tickets in a standing sector (no seat numbers): {eventId, sectorId, quantity}. */
    @PostMapping("/standing")
    ResponseEntity<ReservationResponse> createStanding(@Valid @RequestBody CreateStandingReservationRequest request,
            @AuthenticationPrincipal Jwt jwt, UriComponentsBuilder uriBuilder) {
        UUID userId = UUID.fromString(jwt.getSubject());
        Reservation reservation = reservationService.reserveStanding(userId, request.eventId(), request.sectorId(),
                request.quantity());
        URI location = uriBuilder.path("/api/reservations/{id}").buildAndExpand(reservation.getId()).toUri();
        return ResponseEntity.created(location).body(ReservationResponse.from(reservation, clock.instant()));
    }

    @GetMapping("/{id}")
    ReservationResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return ReservationResponse.from(reservationService.getForUser(id, userId), clock.instant());
    }

    /** POST .../cancel (not DELETE): the reservation is not deleted, it stays in the history as CANCELLED. */
    @PostMapping("/{id}/cancel")
    ReservationResponse cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return ReservationResponse.from(reservationService.cancel(id, userId), clock.instant());
    }
}
