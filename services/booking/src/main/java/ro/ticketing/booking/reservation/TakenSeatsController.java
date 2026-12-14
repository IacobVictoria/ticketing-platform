package ro.ticketing.booking.reservation;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * What the event page needs to show what is still free. Public, like the event page; only ids and numbers.
 * The paths start with /api/taken-... (not /api/events/...) because /api/events belongs to platform:
 * every service has its own path prefixes, so the Angular proxy (and later a gateway) can route by prefix.
 */
@RestController
class TakenSeatsController {

    private final ReservationService reservationService;

    TakenSeatsController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /** GET /api/taken-seats?eventId=... : the seats to show as taken on the seat map. */
    @GetMapping("/api/taken-seats")
    TakenSeatsResponse takenSeats(@RequestParam UUID eventId) {
        return new TakenSeatsResponse(eventId, reservationService.takenSeats(eventId));
    }

    /** GET /api/taken-standing-tickets?eventId=... : how many tickets each standing sector has taken. */
    @GetMapping("/api/taken-standing-tickets")
    List<TakenStandingTickets> takenStandingTickets(@RequestParam UUID eventId) {
        return reservationService.takenStandingTickets(eventId);
    }
}
