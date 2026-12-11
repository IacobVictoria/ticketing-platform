package ro.ticketing.booking.reservation;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * GET /api/taken-seats?eventId=... : which seats to show as taken on the seat map. Public, like the event page.
 * The path starts with /api/taken-seats (not /api/events/...) because /api/events belongs to platform:
 * every service has its own path prefixes, so the Angular proxy (and later a gateway) can route by prefix.
 */
@RestController
class TakenSeatsController {

    private final ReservationService reservationService;

    TakenSeatsController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /** A missing or malformed eventId is answered with 400 by Spring. */
    @GetMapping("/api/taken-seats")
    TakenSeatsResponse takenSeats(@RequestParam UUID eventId) {
        return new TakenSeatsResponse(eventId, reservationService.takenSeats(eventId));
    }
}
