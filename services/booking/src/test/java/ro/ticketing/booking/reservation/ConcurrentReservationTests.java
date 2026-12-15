package ro.ticketing.booking.reservation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.platform.EventSeat;
import ro.ticketing.booking.platform.EventSector;
import ro.ticketing.booking.platform.PlatformClient;
import ro.ticketing.booking.TestcontainersConfiguration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The anti-double-booking guarantee: many users click the same seats at the same moment. */
@Import(TestcontainersConfiguration.class)
// the queue is switched off: these tests check the reservations alone (the queue has QueueApiTests)
@SpringBootTest(properties = "app.queue.enabled=false")
class ConcurrentReservationTests {

    static final int USERS = 20;

    @Autowired
    ReservationService reservationService;

    @Autowired
    JdbcClient jdbcClient;

    @MockitoBean
    PlatformClient platformClient;

    UUID eventId = UUID.randomUUID();

    /** Platform says every seat asked about is on sale, for 250. */
    @BeforeEach
    void seatsAreOnSale() {
        when(platformClient.getSeat(any(), any())).thenAnswer(call -> new EventSeat(
                call.getArgument(0), "PUBLISHED", Instant.parse("2026-01-01T00:00:00Z"), call.getArgument(1),
                UUID.randomUUID(), "Tribuna 1", "A", 1, new BigDecimal("250.00")));
    }

    @Test
    void onlyOneOfManySimultaneousUsersGetsTheSeat() throws Exception {
        UUID seat = UUID.randomUUID();
        List<Set<UUID>> requests = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            requests.add(Set.of(seat));
        }

        List<String> outcomes = reserveAllAtTheSameTime(requests);

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(1);
        assertThat(outcomes).filteredOn("SEAT_ALREADY_RESERVED"::equals).hasSize(USERS - 1);
    }

    /**
     * Half the users want seats {A, B}, the other half {B, C}. Every request contains B, so exactly one wins,
     * and the losers must not keep anything: in the end only the winner's 2 seats are taken.
     */
    @Test
    void overlappingGroupsNeverKeepAPartialReservation() throws Exception {
        UUID seatA = UUID.randomUUID();
        UUID seatB = UUID.randomUUID();
        UUID seatC = UUID.randomUUID();
        List<Set<UUID>> requests = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            requests.add(i % 2 == 0 ? Set.of(seatA, seatB) : Set.of(seatB, seatC));
        }

        List<String> outcomes = reserveAllAtTheSameTime(requests);

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(1);
        long heldSeats = jdbcClient.sql("""
                        select count(*) from reservation_seats where event_id = :eventId and released_at is null
                        """)
                .param("eventId", eventId)
                .query(Long.class)
                .single();
        assertThat(heldSeats).isEqualTo(2);
    }

    /**
     * 30 users want 3 standing tickets each at the same moment, but the sector holds only 10.
     * Exactly 3 users get tickets (9 tickets), nobody gets a partial order, and the counter never passes 10.
     */
    @Test
    void standingSectorIsNeverOversold() throws Exception {
        UUID lawn = UUID.randomUUID();
        when(platformClient.getSector(any(), any())).thenReturn(new EventSector(eventId, "PUBLISHED",
                Instant.parse("2026-01-01T00:00:00Z"), lawn, "Gazon", "STANDING", 10, new BigDecimal("150.00")));

        CountDownLatch startLine = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(30);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            results.add(threads.submit(() -> {
                startLine.await();
                try {
                    reservationService.reserveStanding(UUID.randomUUID(), eventId, lawn, 3);
                    return "OK";
                } catch (BookingException e) {
                    return e.getCode();
                }
            }));
        }
        startLine.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> result : results) {
            outcomes.add(result.get());
        }
        threads.shutdown();

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(3);
        assertThat(outcomes).filteredOn("SECTOR_SOLD_OUT"::equals).hasSize(27);
        long ticketsInReservations = jdbcClient.sql("""
                        select coalesce(sum(quantity), 0) from reservation_standing_tickets
                        where event_id = :eventId and released_at is null
                        """)
                .param("eventId", eventId)
                .query(Long.class)
                .single();
        assertThat(ticketsInReservations).isEqualTo(9);
    }

    /**
     * Every thread waits at the "start line" until all are ready, then they all try at once.
     * Returns "OK" or the error code for each request.
     */
    private List<String> reserveAllAtTheSameTime(List<Set<UUID>> requests) throws Exception {
        CountDownLatch startLine = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(requests.size());
        List<Future<String>> results = new ArrayList<>();
        for (Set<UUID> seatIds : requests) {
            results.add(threads.submit(() -> {
                startLine.await();
                try {
                    reservationService.reserve(UUID.randomUUID(), eventId, seatIds);
                    return "OK";
                } catch (BookingException e) {
                    return e.getCode();
                }
            }));
        }
        startLine.countDown();

        List<String> outcomes = new ArrayList<>();
        for (Future<String> result : results) {
            outcomes.add(result.get());
        }
        threads.shutdown();
        return outcomes;
    }
}
