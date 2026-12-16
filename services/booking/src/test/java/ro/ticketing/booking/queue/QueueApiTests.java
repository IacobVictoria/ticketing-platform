package ro.ticketing.booking.queue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.TestcontainersConfiguration;
import ro.ticketing.booking.platform.EventInfo;
import ro.ticketing.booking.platform.EventSeat;
import ro.ticketing.booking.platform.PlatformClient;

import java.math.BigDecimal;
import java.time.Duration;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * The FIFO virtual queue. Batches of 2 (instead of 100) so a few users are enough to see the batches;
 * the admission job is called by hand (admitNext) instead of waiting for the background one.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"app.queue.admit-per-run=2", "app.queue.admit-interval=1h"})
@AutoConfigureMockMvc
class QueueApiTests {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    QueueService queueService;

    @MockitoBean
    PlatformClient platformClient;

    UUID ana = UUID.randomUUID();
    UUID bogdan = UUID.randomUUID();
    UUID cristi = UUID.randomUUID();
    UUID eventId = UUID.randomUUID();

    /** By default: the event is published and its sale started yesterday; every seat costs 250. */
    @BeforeEach
    void eventIsOnSale() {
        eventSays("PUBLISHED", Instant.now().minus(Duration.ofDays(1)));
        when(platformClient.getSeat(any(), any())).thenAnswer(call -> new EventSeat(
                call.getArgument(0), "PUBLISHED", Instant.now().minus(Duration.ofDays(1)), call.getArgument(1),
                UUID.randomUUID(), "Tribuna 1", "A", 7, new BigDecimal("250.00")));
    }

    @Test
    void usersGetNumbersInArrivalOrder() {
        assertThat(join(ana)).hasStatusOk()
                .bodyJson().extractingPath("$.position").isEqualTo(1);
        assertThat(join(bogdan)).hasStatusOk()
                .bodyJson().extractingPath("$.position").isEqualTo(2);

        MvcTestResult bogdansPlace = status(bogdan);
        assertThat(bogdansPlace).bodyJson().extractingPath("$.status").isEqualTo("WAITING");
        assertThat(bogdansPlace).bodyJson().extractingPath("$.ahead").isEqualTo(1);
    }

    @Test
    void joiningAgainKeepsThePlace() {
        join(ana);
        join(bogdan);

        // Ana reloads the page: she is still number 1, not number 3
        assertThat(join(ana)).bodyJson().extractingPath("$.position").isEqualTo(1);
        assertThat(lastPosition()).isEqualTo(2);
    }

    @Test
    void lettingInHappensInBatchesInArrivalOrder() {
        join(ana);
        join(bogdan);
        join(cristi);

        queueService.admitNext();

        assertThat(status(ana)).bodyJson().extractingPath("$.status").isEqualTo("ADMITTED");
        assertThat(status(bogdan)).bodyJson().extractingPath("$.status").isEqualTo("ADMITTED");
        MvcTestResult cristisPlace = status(cristi);
        assertThat(cristisPlace).bodyJson().extractingPath("$.status").isEqualTo("WAITING");
        assertThat(cristisPlace).bodyJson().extractingPath("$.ahead").isEqualTo(0);

        queueService.admitNext();

        assertThat(status(cristi)).bodyJson().extractingPath("$.status").isEqualTo("ADMITTED");
    }

    @Test
    void nobodyIsLetInBeforeTheSaleStarts() {
        eventSays("PUBLISHED", Instant.now().plus(Duration.ofHours(1)));
        // joining early is allowed: the waiting room fills up before the sale
        assertThat(join(ana)).hasStatusOk();

        queueService.admitNext();

        assertThat(status(ana)).bodyJson().extractingPath("$.status").isEqualTo("WAITING");
    }

    @Test
    void onlyAdmittedUsersCanReserve() {
        // not in the queue at all
        assertThat(reserve(ana))
                .hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.code").isEqualTo("QUEUE_NOT_ADMITTED");

        // in the queue, still waiting
        join(ana);
        assertThat(reserve(ana))
                .hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.code").isEqualTo("QUEUE_NOT_ADMITTED");

        // the turn has come
        queueService.admitNext();
        assertThat(reserve(ana)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void theTurnIsLostAfterTheAdmissionTime() {
        join(ana);
        queueService.admitNext();
        // pretend the 15 minutes are over
        jdbcClient.sql("update queue_entries set admitted_at = now() - interval '16 minutes' where user_id = :userId")
                .param("userId", ana)
                .update();

        assertThat(status(ana)).bodyJson().extractingPath("$.status").isEqualTo("ADMISSION_EXPIRED");
        assertThat(reserve(ana))
                .hasStatus(HttpStatus.FORBIDDEN)
                .bodyJson().extractingPath("$.code").isEqualTo("QUEUE_ADMISSION_EXPIRED");
    }

    @Test
    void statusNeedsToHaveJoined() {
        assertThat(status(ana))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("NOT_IN_QUEUE");
    }

    @Test
    void cannotJoinTheQueueOfACancelledOrUnknownEvent() {
        eventSays("CANCELLED", Instant.now().minus(Duration.ofDays(1)));
        assertThat(join(ana))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_NOT_ON_SALE");

        when(platformClient.getEvent(any()))
                .thenThrow(new BookingException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND", "no such event"));
        assertThat(join(bogdan)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void joiningNeedsALogin() {
        assertThat(mvc.post().uri("/api/queue")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s"}
                        """.formatted(eventId)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    /** 50 users join in the same moment: they get exactly the numbers 1..50, each one once. */
    @Test
    void simultaneousJoinsGetDistinctNumbersWithoutGaps() throws Exception {
        int users = 50;
        CountDownLatch startLine = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(users);
        List<Future<Long>> results = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            results.add(threads.submit(() -> {
                startLine.await();
                return queueService.join(UUID.randomUUID(), eventId).position();
            }));
        }
        startLine.countDown();
        List<Long> positions = new ArrayList<>();
        for (Future<Long> result : results) {
            positions.add(result.get());
        }
        threads.shutdown();

        List<Long> oneToFifty = new ArrayList<>();
        for (long i = 1; i <= users; i++) {
            oneToFifty.add(i);
        }
        assertThat(positions).containsExactlyInAnyOrderElementsOf(oneToFifty);
    }

    private void eventSays(String status, Instant salesStartAt) {
        when(platformClient.getEvent(any())).thenReturn(new EventInfo(eventId, status, salesStartAt));
    }

    private MvcTestResult join(UUID userId) {
        return mvc.post().with(user(userId)).uri("/api/queue")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s"}
                        """.formatted(eventId))
                .exchange();
    }

    private MvcTestResult status(UUID userId) {
        return mvc.get().with(user(userId)).uri("/api/queue").param("eventId", eventId.toString()).exchange();
    }

    private MvcTestResult reserve(UUID userId) {
        return mvc.post().with(user(userId)).uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatIds": ["%s"]}
                        """.formatted(eventId, UUID.randomUUID()))
                .exchange();
    }

    private long lastPosition() {
        return jdbcClient.sql("select last_position from event_queues where event_id = :eventId")
                .param("eventId", eventId)
                .query(Long.class)
                .single();
    }

    private static RequestPostProcessor user(UUID userId) {
        return jwt().jwt(token -> token.subject(userId.toString()));
    }
}
