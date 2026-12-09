package ro.ticketing.booking.reservation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.TestcontainersConfiguration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The anti-double-booking guarantee: many users click the same seat at the same moment, exactly one wins. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ConcurrentReservationTests {

    static final int USERS = 20;

    @Autowired
    ReservationService reservationService;

    @MockitoBean
    PlatformClient platformClient;

    @Test
    void onlyOneOfManySimultaneousUsersGetsTheSeat() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        when(platformClient.getSeat(any(), any())).thenReturn(new EventSeat(eventId, "PUBLISHED",
                Instant.parse("2026-01-01T00:00:00Z"), seatId, UUID.randomUUID(), "Tribuna 1", "A", 1,
                new BigDecimal("250.00")));

        // every thread waits at the "start line" until all are ready, then they all try at once
        CountDownLatch startLine = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(USERS);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            results.add(threads.submit(() -> {
                startLine.await();
                try {
                    reservationService.reserve(UUID.randomUUID(), eventId, seatId);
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

        assertThat(outcomes).filteredOn("OK"::equals).hasSize(1);
        assertThat(outcomes).filteredOn("SEAT_ALREADY_RESERVED"::equals).hasSize(USERS - 1);
    }
}
