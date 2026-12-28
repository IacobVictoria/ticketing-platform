package ro.ticketing.booking.queue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import ro.ticketing.booking.TestcontainersConfiguration;
import ro.ticketing.booking.platform.EventInfo;
import ro.ticketing.booking.platform.PlatformClient;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * The lottery queue (B2). Everyone joins while the sale has not started (the waiting room); then the test
 * "opens" the sale by moving sales_start_at into the past and runs the admission job by hand, which makes the draw.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"app.queue.strategy=LOTTERY", "app.queue.admit-per-run=2", "app.queue.admit-interval=1h"})
@AutoConfigureMockMvc
class LotteryQueueApiTests {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    QueueService queueService;

    @MockitoBean
    PlatformClient platformClient;

    UUID eventId = UUID.randomUUID();

    /** The sale opens in an hour: users who join now are in the waiting room. */
    @BeforeEach
    void saleOpensLater() {
        when(platformClient.getEvent(any()))
                .thenReturn(new EventInfo(eventId, "PUBLISHED", Instant.now().plus(Duration.ofHours(1))));
    }

    @Test
    void beforeTheDrawThereIsNoPlaceYet() {
        UUID ana = UUID.randomUUID();

        MvcTestResult joined = join(ana);

        assertThat(joined).hasStatusOk();
        assertThat(joined).bodyJson().extractingPath("$.status").isEqualTo("WAITING_FOR_DRAW");
        assertThat(joined).bodyJson().extractingPath("$.position").isNull();
        assertThat(joined).bodyJson().extractingPath("$.ahead").isNull();
    }

    @Test
    void theDrawGivesEveryoneInTheWaitingRoomADistinctPlace() {
        List<UUID> users = joinMany(20);

        openTheSale();
        queueService.admitNext();

        // every user has exactly one of the places 1..20
        assertThat(positionsByUser().keySet()).containsExactlyInAnyOrderElementsOf(users);
        assertThat(positionsByUser().values()).containsExactlyInAnyOrderElementsOf(oneTo(20));
        // and the first batch (2 places) is let in
        assertThat(admittedCount()).isEqualTo(2);
        assertThat(status(users.getFirst())).bodyJson().extractingPath("$.status").isNotEqualTo("WAITING_FOR_DRAW");
    }

    /**
     * The order is really shuffled. With 50 users, the draw keeping the arrival order by chance has a probability
     * of 1 in 50! (about 1 in 10^64), so in practice this test never fails by bad luck.
     */
    @Test
    void theDrawDoesNotKeepTheArrivalOrder() {
        List<UUID> users = joinMany(50);

        openTheSale();
        queueService.admitNext();

        Map<UUID, Long> positions = positionsByUser();
        List<Long> positionsInArrivalOrder = new ArrayList<>();
        for (UUID user : users) {
            positionsInArrivalOrder.add(positions.get(user));
        }
        assertThat(positionsInArrivalOrder).isNotEqualTo(oneTo(50));
    }

    @Test
    void theDrawHappensOnlyOnce() {
        joinMany(10);
        openTheSale();
        queueService.admitNext();
        Map<UUID, Long> afterTheDraw = positionsByUser();

        queueService.admitNext();
        queueService.admitNext();

        // the next runs only let more people in; nobody's place changes again
        assertThat(positionsByUser()).isEqualTo(afterTheDraw);
        assertThat(admittedCount()).isEqualTo(6);
    }

    @Test
    void usersWhoJoinAfterTheDrawQueueBehindInArrivalOrder() {
        joinMany(5);
        openTheSale();
        queueService.admitNext();

        UUID late = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        MvcTestResult lateJoined = join(late);

        assertThat(lateJoined).bodyJson().extractingPath("$.position").isEqualTo(6);
        assertThat(lateJoined).bodyJson().extractingPath("$.status").isEqualTo("WAITING");
        // 2 of the 5 were let in, so 3 are still ahead
        assertThat(lateJoined).bodyJson().extractingPath("$.ahead").isEqualTo(3);
        assertThat(join(later)).bodyJson().extractingPath("$.position").isEqualTo(7);
    }

    /**
     * The job runs every few seconds, so the draw can come a little after the sale opened. Who joins in that gap
     * is not in the draw: arriving after the start means FIFO, behind everyone from the waiting room.
     */
    @Test
    void usersWhoJoinAfterTheSaleOpensButBeforeTheDrawAreNotInIt() {
        List<UUID> early = joinMany(5);
        openTheSale();

        UUID afterTheStart = UUID.randomUUID();
        MvcTestResult joined = join(afterTheStart);
        // not waiting for the draw: the number is already the final one, behind the 5 from the waiting room
        assertThat(joined).bodyJson().extractingPath("$.status").isEqualTo("WAITING");
        assertThat(joined).bodyJson().extractingPath("$.position").isEqualTo(6);
        assertThat(joined).bodyJson().extractingPath("$.ahead").isEqualTo(5);

        queueService.admitNext();

        Map<UUID, Long> positions = positionsByUser();
        assertThat(positions.get(afterTheStart)).isEqualTo(6);
        List<Long> earlyPositions = new ArrayList<>();
        for (UUID user : early) {
            earlyPositions.add(positions.get(user));
        }
        assertThat(earlyPositions).containsExactlyInAnyOrderElementsOf(oneTo(5));
    }

    @Test
    void nobodyCanReserveWhileWaitingForTheDraw() {
        UUID ana = UUID.randomUUID();
        join(ana);

        assertThat(mvc.post().with(jwt().jwt(token -> token.subject(ana.toString()))).uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatIds": ["%s"]}
                        """.formatted(eventId, UUID.randomUUID())))
                .hasStatus(403)
                .bodyJson().extractingPath("$.code").isEqualTo("QUEUE_NOT_ADMITTED");
    }

    private List<UUID> joinMany(int count) {
        List<UUID> users = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID user = UUID.randomUUID();
            join(user);
            users.add(user);
        }
        return users;
    }

    /**
     * The sale opens now (instead of in an hour): right after the last user who has joined so far.
     * Taken from the users' own created_at, so the test does not depend on the database's clock matching Java's.
     */
    private void openTheSale() {
        jdbcClient.sql("""
                        update event_queues
                        set sales_start_at = (select max(created_at) + interval '1 millisecond'
                                              from queue_entries where event_id = :eventId)
                        where event_id = :eventId
                        """)
                .param("eventId", eventId)
                .update();
    }

    private Map<UUID, Long> positionsByUser() {
        return jdbcClient.sql("select user_id, position from queue_entries where event_id = :eventId")
                .param("eventId", eventId)
                .query((row, rowNumber) -> Map.entry(row.getObject("user_id", UUID.class), row.getLong("position")))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private long admittedCount() {
        return jdbcClient.sql("select count(*) from queue_entries where event_id = :eventId and admitted_at is not null")
                .param("eventId", eventId)
                .query(Long.class)
                .single();
    }

    private static List<Long> oneTo(int count) {
        List<Long> numbers = new ArrayList<>();
        for (long i = 1; i <= count; i++) {
            numbers.add(i);
        }
        return numbers;
    }

    private MvcTestResult join(UUID userId) {
        return mvc.post().with(jwt().jwt(token -> token.subject(userId.toString()))).uri("/api/queue")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s"}
                        """.formatted(eventId))
                .exchange();
    }

    private MvcTestResult status(UUID userId) {
        return mvc.get().with(jwt().jwt(token -> token.subject(userId.toString())))
                .uri("/api/queue").param("eventId", eventId.toString()).exchange();
    }
}
