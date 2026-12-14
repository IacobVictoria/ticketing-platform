package ro.ticketing.booking.reservation;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.TestcontainersConfiguration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The real PlatformClient (no mock) against a fake platform: a tiny HTTP server from the JDK that counts
 * how many requests really reach it. This is how we see the cache working.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PlatformClientCacheTests {

    /** How many requests reached the fake platform. */
    static final AtomicInteger requests = new AtomicInteger();

    /** Started before Spring, so its random port can be given to the application below. */
    static final HttpServer fakePlatform = startFakePlatform();

    /** Points booking's app.platform-url to the fake platform instead of localhost:8081. */
    @DynamicPropertySource
    static void platformUrl(DynamicPropertyRegistry registry) {
        registry.add("app.platform-url", () -> "http://localhost:" + fakePlatform.getAddress().getPort());
    }

    @Autowired
    PlatformClient platformClient;

    @Autowired
    CacheManager cacheManager;

    UUID eventId = UUID.randomUUID();

    @BeforeEach
    void startFromAnEmptyCache() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
        requests.set(0);
    }

    @AfterAll
    static void stopFakePlatform() {
        fakePlatform.stop(0);
    }

    @Test
    void sameSeatIsAskedOnlyOnce() {
        UUID seatId = UUID.randomUUID();

        EventSeat first = platformClient.getSeat(eventId, seatId);
        EventSeat second = platformClient.getSeat(eventId, seatId);

        assertThat(requests.get()).isEqualTo(1);
        assertThat(second).isEqualTo(first);
        assertThat(second.price()).isEqualByComparingTo("250.00");
    }

    @Test
    void differentSeatsAreAskedSeparately() {
        platformClient.getSeat(eventId, UUID.randomUUID());
        platformClient.getSeat(eventId, UUID.randomUUID());

        assertThat(requests.get()).isEqualTo(2);
    }

    @Test
    void sameSectorIsAskedOnlyOnce() {
        UUID sectorId = UUID.randomUUID();

        platformClient.getSector(eventId, sectorId);
        EventSector sector = platformClient.getSector(eventId, sectorId);

        assertThat(requests.get()).isEqualTo(1);
        assertThat(sector.kind()).isEqualTo("STANDING");
        assertThat(sector.capacity()).isEqualTo(1000);
    }

    @Test
    void notFoundIsNotCached() {
        UUID missingSeat = UUID.fromString("00000000-0000-0000-0000-000000000404");

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> platformClient.getSeat(eventId, missingSeat))
                    .isInstanceOf(BookingException.class)
                    .extracting("code").isEqualTo("SEAT_NOT_FOUND");
        }
        // asked both times: a seat (or a published event) that appears later is found right away
        assertThat(requests.get()).isEqualTo(2);
    }

    @Test
    void platformErrorsAreNotCached() {
        UUID brokenSeat = UUID.fromString("00000000-0000-0000-0000-000000000500");

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> platformClient.getSeat(eventId, brokenSeat))
                    .isInstanceOf(BookingException.class)
                    .extracting("code").isEqualTo("PLATFORM_UNAVAILABLE");
        }
        assertThat(requests.get()).isEqualTo(2);
    }

    /**
     * The fake platform answers like the real one: a seat or a sector on sale for 250 / 150,
     * 404 for the id ...0404 and 500 for the id ...0500.
     */
    private static HttpServer startFakePlatform() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);   // 0 = any free port
            server.createContext("/api/events/", PlatformClientCacheTests::answer);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Paths: /api/events/{eventId}/seats/{seatId} or /api/events/{eventId}/sectors/{sectorId} */
    private static void answer(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        String[] parts = exchange.getRequestURI().getPath().split("/");
        String eventId = parts[3];
        String kind = parts[4];
        String id = parts[5];

        if (id.endsWith("0404")) {
            send(exchange, 404, "{}");
        } else if (id.endsWith("0500")) {
            send(exchange, 500, "{}");
        } else if (kind.equals("seats")) {
            send(exchange, 200, """
                    {"eventId": "%s", "eventStatus": "PUBLISHED", "salesStartAt": "2026-01-01T00:00:00Z",
                     "seatId": "%s", "sectorId": "%s", "sectorName": "Tribuna 1", "rowLabel": "A",
                     "seatNumber": 7, "price": 250.00}
                    """.formatted(eventId, id, UUID.randomUUID()));
        } else {
            send(exchange, 200, """
                    {"eventId": "%s", "eventStatus": "PUBLISHED", "salesStartAt": "2026-01-01T00:00:00Z",
                     "sectorId": "%s", "sectorName": "Gazon", "kind": "STANDING", "capacity": 1000,
                     "price": 150.00}
                    """.formatted(eventId, id));
        }
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
