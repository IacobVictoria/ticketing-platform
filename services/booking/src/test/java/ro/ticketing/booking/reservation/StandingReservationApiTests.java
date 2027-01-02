package ro.ticketing.booking.reservation;

import com.jayway.jsonpath.JsonPath;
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
import ro.ticketing.booking.TestcontainersConfiguration;
import ro.ticketing.booking.platform.EventSector;
import ro.ticketing.booking.platform.PlatformClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** POST /api/reservations/standing: tickets in a standing sector, never more than its capacity. */
@Import(TestcontainersConfiguration.class)
// the queue is switched off: these tests check the reservations alone (the queue has QueueApiTests)
@SpringBootTest(properties = "app.queue.enabled=false")
@AutoConfigureMockMvc
class StandingReservationApiTests {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    ReservationService reservationService;

    @MockitoBean
    PlatformClient platformClient;

    UUID ana = UUID.randomUUID();
    UUID bogdan = UUID.randomUUID();
    UUID eventId = UUID.randomUUID();
    UUID lawn = UUID.randomUUID();

    @Test
    void reservesStandingTickets() {
        platformSays("STANDING", 1000);

        MvcTestResult result = reserve(ana, 3);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RESERVED");
        assertThat(result).bodyJson().extractingPath("$.totalPrice").isEqualTo(450.0);
        assertThat(result).bodyJson().extractingPath("$.standingTickets[0].sectorId").isEqualTo(lawn.toString());
        assertThat(result).bodyJson().extractingPath("$.standingTickets[0].quantity").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.standingTickets[0].unitPrice").isEqualTo(150.0);
        assertThat(result).bodyJson().extractingPath("$.seats").asArray().isEmpty();
        assertThat(held()).isEqualTo(3);
    }

    @Test
    void neverSellsMoreThanTheCapacity() {
        platformSays("STANDING", 5);

        assertThat(reserve(ana, 3)).hasStatus(HttpStatus.CREATED);
        // only 2 left: asking for 3 gets nothing at all (not 2 of the 3)
        assertThat(reserve(bogdan, 3))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_SOLD_OUT");
        assertThat(reserve(bogdan, 2)).hasStatus(HttpStatus.CREATED);
        assertThat(reserve(bogdan, 1)).hasStatus(HttpStatus.CONFLICT);

        assertThat(held()).isEqualTo(5);
        assertThat(reservationsOf(bogdan)).isEqualTo(1);
    }

    @Test
    void cancellingGivesTheTicketsBack() {
        platformSays("STANDING", 2);
        String id = idOf(reserve(ana, 2));

        assertThat(mvc.post().with(user(ana)).uri("/api/reservations/{id}/cancel", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.standingTickets[0].quantity").isEqualTo(2);

        assertThat(held()).isZero();
        assertThat(reserve(bogdan, 2)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void overdueTicketsAreGivenBackToTheNextBuyer() {
        platformSays("STANDING", 2);
        String anasReservation = idOf(reserve(ana, 2));
        moveExpiryToThePast(anasReservation);

        // the sector looks sold out, but Ana's 10 minutes are over: Bogdan gets her tickets right away
        assertThat(reserve(bogdan, 2)).hasStatus(HttpStatus.CREATED);
        assertThat(statusOf(anasReservation)).isEqualTo("EXPIRED");
        assertThat(held()).isEqualTo(2);
    }

    @Test
    void expiryJobGivesTheTicketsBack() {
        platformSays("STANDING", 10);
        String overdue = idOf(reserve(ana, 4));
        moveExpiryToThePast(overdue);
        reserve(bogdan, 1);

        reservationService.expireOverdue();
        // a second run finds nothing more to give back: the tickets are returned only once
        reservationService.expireOverdue();

        assertThat(statusOf(overdue)).isEqualTo("EXPIRED");
        assertThat(held()).isEqualTo(1);
    }

    @Test
    void paidTicketsStayCounted() {
        platformSays("STANDING", 2);
        String id = idOf(reserve(ana, 2));
        jdbcClient.sql("update reservations set status = 'PAID', expires_at = now() - interval '1 hour' where id = :id")
                .param("id", UUID.fromString(id))
                .update();

        reservationService.expireOverdue();

        assertThat(reserve(bogdan, 1)).hasStatus(HttpStatus.CONFLICT);
        assertThat(held()).isEqualTo(2);
    }

    @Test
    void seatedSectorIsRejected() {
        platformSays("SEATED", null);

        assertThat(reserve(ana, 2))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_NOT_STANDING");
    }

    @Test
    void cannotReserveBeforeSalesStart() {
        when(platformClient.getSector(any(), any())).thenReturn(new EventSector(eventId, "PUBLISHED",
                Instant.now().plus(Duration.ofHours(1)), lawn, "Gazon", "STANDING", 100, new BigDecimal("150.00")));

        assertThat(reserve(ana, 1))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SALES_NOT_STARTED");
    }

    @Test
    void quantityMustBeBetween1And10() {
        platformSays("STANDING", 1000);

        assertThat(reserve(ana, 0)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reserve(ana, 11)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    /** Found by exploring: 2.5 used to be cut to 2 tickets without a word. Now it is refused. */
    @Test
    void quantityMustBeAWholeNumber() {
        platformSays("STANDING", 1000);

        for (String quantity : new String[] {"2.5", "2.9"}) {
            assertThat(mvc.post().with(user(ana)).uri("/api/reservations/standing")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"eventId": "%s", "sectorId": "%s", "quantity": %s}
                            """.formatted(eventId, lawn, quantity)))
                    .hasStatus(HttpStatus.BAD_REQUEST);
        }
        assertThat(reservationsOf(ana)).isZero();
    }

    @Test
    void ownerSeesTheStandingTickets() {
        platformSays("STANDING", 1000);
        String id = idOf(reserve(ana, 2));

        assertThat(mvc.get().with(user(ana)).uri("/api/reservations/{id}", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.standingTickets[0].quantity").isEqualTo(2);
    }

    @Test
    void takenStandingTicketsArePublicAndSkipOverdueOnes() {
        platformSays("STANDING", 100);
        reserve(ana, 3);
        String overdue = idOf(reserve(bogdan, 4));
        moveExpiryToThePast(overdue);

        // no login; Bogdan's 4 tickets are past their 10 minutes, so only Ana's 3 count
        assertThat(mvc.get().uri("/api/taken-standing-tickets").param("eventId", eventId.toString()))
                .hasStatusOk()
                .bodyJson().extractingPath("$[0].taken").isEqualTo(3);
    }

    @Test
    void eventWithoutStandingReservationsHasNoTakenTickets() {
        assertThat(mvc.get().uri("/api/taken-standing-tickets").param("eventId", eventId.toString()))
                .hasStatusOk()
                .bodyJson().extractingPath("$").asArray().isEmpty();
    }

    private void platformSays(String kind, Integer capacity) {
        when(platformClient.getSector(any(), any())).thenReturn(new EventSector(eventId, "PUBLISHED",
                Instant.now().minus(Duration.ofDays(1)), lawn, "Gazon", kind, capacity, new BigDecimal("150.00")));
    }

    private MvcTestResult reserve(UUID userId, int quantity) {
        return mvc.post().with(user(userId)).uri("/api/reservations/standing")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "sectorId": "%s", "quantity": %d}
                        """.formatted(eventId, lawn, quantity))
                .exchange();
    }

    private static RequestPostProcessor user(UUID userId) {
        return jwt().jwt(token -> token.subject(userId.toString()));
    }

    /** The sector counter: how many tickets are held right now. */
    private int held() {
        return jdbcClient.sql("select held from standing_sector_counters where event_id = :eventId and sector_id = :sectorId")
                .param("eventId", eventId)
                .param("sectorId", lawn)
                .query(Integer.class)
                .single();
    }

    private long reservationsOf(UUID userId) {
        return jdbcClient.sql("select count(*) from reservations where user_id = :userId")
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    private void moveExpiryToThePast(String reservationId) {
        jdbcClient.sql("update reservations set expires_at = now() - interval '1 minute' where id = :id")
                .param("id", UUID.fromString(reservationId))
                .update();
    }

    private String statusOf(String reservationId) {
        return jdbcClient.sql("select status from reservations where id = :id")
                .param("id", UUID.fromString(reservationId))
                .query(String.class)
                .single();
    }

    private static String idOf(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return JsonPath.read(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$.id");
    }
}
