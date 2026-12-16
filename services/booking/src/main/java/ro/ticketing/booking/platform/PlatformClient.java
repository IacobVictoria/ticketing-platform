package ro.ticketing.booking.platform;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import ro.ticketing.booking.BookingException;

import java.time.Duration;
import java.util.UUID;

/**
 * Talks to the platform service over HTTP. Booking never reads platform's database (database per service).
 * Like Laravel's Http::get(...), but typed: the JSON answer becomes an EventSeat record.
 */
@Component
public class PlatformClient {

    private final RestClient restClient;

    PlatformClient(@Value("${app.platform-url}") String platformUrl) {
        // without timeouts, a platform that stops answering would block our request threads forever
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));

        this.restClient = RestClient.builder()
                .baseUrl(platformUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * @Cacheable: the first call for (eventId, seatId) asks platform; the next ones, for 30 seconds, get the
     * same answer from memory (Laravel: Cache::remember("...", 30, fn () => Http::get(...))).
     * Errors are not cached: a 404 or a platform that is down is asked again next time.
     */
    @Cacheable("event-seats")
    public EventSeat getSeat(UUID eventId, UUID seatId) {
        try {
            return restClient.get()
                    .uri("/api/events/{eventId}/seats/{seatId}", eventId, seatId)
                    .retrieve()
                    .body(EventSeat.class);
        } catch (HttpClientErrorException.NotFound e) {
            // unknown event, draft event, or a seat that is not in the event's venue
            throw new BookingException(HttpStatus.NOT_FOUND, "SEAT_NOT_FOUND",
                    "Seat %s does not exist for event %s".formatted(seatId, eventId));
        } catch (HttpClientErrorException e) {
            // e.g. 422 SECTOR_NOT_ON_SALE: the seat's sector has no price for this event
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SEAT_NOT_ON_SALE",
                    "Seat %s is not on sale for event %s".formatted(seatId, eventId));
        } catch (RestClientException e) {
            // platform is down, too slow, or answered 5xx
            throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "PLATFORM_UNAVAILABLE",
                    "Cannot check the seat right now, try again");
        }
    }

    /** The event's status and sales start, for the queue. Same 30-second cache as the other lookups. */
    @Cacheable("events")
    public EventInfo getEvent(UUID eventId) {
        try {
            return restClient.get()
                    .uri("/api/events/{eventId}", eventId)
                    .retrieve()
                    .body(EventInfo.class);
        } catch (HttpClientErrorException.NotFound e) {
            // unknown or draft event
            throw new BookingException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND", "Event not found: " + eventId);
        } catch (RestClientException e) {
            throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "PLATFORM_UNAVAILABLE",
                    "Cannot check the event right now, try again");
        }
    }

    /** Same error rules and the same 30-second cache as getSeat, for a whole sector (used for standing sectors). */
    @Cacheable("event-sectors")
    public EventSector getSector(UUID eventId, UUID sectorId) {
        try {
            return restClient.get()
                    .uri("/api/events/{eventId}/sectors/{sectorId}", eventId, sectorId)
                    .retrieve()
                    .body(EventSector.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new BookingException(HttpStatus.NOT_FOUND, "SECTOR_NOT_FOUND",
                    "Sector %s does not exist for event %s".formatted(sectorId, eventId));
        } catch (HttpClientErrorException e) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SECTOR_NOT_ON_SALE",
                    "Sector %s is not on sale for event %s".formatted(sectorId, eventId));
        } catch (RestClientException e) {
            throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "PLATFORM_UNAVAILABLE",
                    "Cannot check the sector right now, try again");
        }
    }
}
