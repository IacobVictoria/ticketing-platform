package ro.ticketing.booking.reservation;

import com.jayway.jsonpath.JsonPath;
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
import ro.ticketing.booking.TestcontainersConfiguration;
import ro.ticketing.booking.platform.EventSeat;
import ro.ticketing.booking.platform.PlatformClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** GET /api/taken-seats: what the seat map shows as taken. */
@Import(TestcontainersConfiguration.class)
// the queue is switched off: these tests check the reservations alone (the queue has QueueApiTests)
@SpringBootTest(properties = "app.queue.enabled=false")
@AutoConfigureMockMvc
class TakenSeatsApiTests {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbcClient;

    @MockitoBean
    PlatformClient platformClient;

    UUID ana = UUID.randomUUID();
    UUID eventId = UUID.randomUUID();
    UUID seatA = UUID.randomUUID();
    UUID seatB = UUID.randomUUID();
    UUID seatC = UUID.randomUUID();

    @BeforeEach
    void seatsAreOnSale() {
        when(platformClient.getSeat(any(), any())).thenAnswer(call -> new EventSeat(
                call.getArgument(0), "PUBLISHED", Instant.now().minus(Duration.ofDays(1)), call.getArgument(1),
                UUID.randomUUID(), "Tribuna 1", "A", 7, new BigDecimal("250.00")));
    }

    @Test
    void listsReservedSeatsWithoutALogin() {
        reserve(seatA, seatB);

        // no .with(user(...)): the seat map is public
        assertThat(takenSeats())
                .hasStatusOk()
                .bodyJson().extractingPath("$.seatIds").asArray()
                .containsExactlyInAnyOrder(seatA.toString(), seatB.toString());
    }

    @Test
    void eventWithoutReservationsHasNoTakenSeats() {
        assertThat(takenSeats())
                .hasStatusOk()
                .bodyJson().extractingPath("$.seatIds").asArray().isEmpty();
    }

    @Test
    void cancelledSeatsAreFreeAgain() {
        String id = reserve(seatA, seatB);
        mvc.post().with(jwt().jwt(token -> token.subject(ana.toString())))
                .uri("/api/reservations/{id}/cancel", id).exchange();

        assertThat(takenSeats()).bodyJson().extractingPath("$.seatIds").asArray().isEmpty();
    }

    @Test
    void overdueSeatsAreFreeEvenBeforeTheJobRuns() {
        String overdue = reserve(seatA);
        reserve(seatB);
        sql("update reservations set expires_at = now() - interval '1 minute' where id = :id", overdue);

        assertThat(takenSeats())
                .bodyJson().extractingPath("$.seatIds").asArray().containsExactly(seatB.toString());
    }

    @Test
    void paidSeatsStayTakenAfterTheTenMinutes() {
        String paid = reserve(seatC);
        // payment does not exist yet: the test marks it PAID (and long past its expiry) straight in the database
        sql("update reservations set status = 'PAID', expires_at = now() - interval '1 hour' where id = :id", paid);

        assertThat(takenSeats())
                .bodyJson().extractingPath("$.seatIds").asArray().containsExactly(seatC.toString());
    }

    @Test
    void seatsOfOtherEventsAreNotListed() {
        reserve(seatA);
        eventId = UUID.randomUUID();

        assertThat(takenSeats()).bodyJson().extractingPath("$.seatIds").asArray().isEmpty();
    }

    @Test
    void missingOrInvalidEventIdReturns400() {
        assertThat(mvc.get().uri("/api/taken-seats")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/taken-seats").param("eventId", "not-a-uuid"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult takenSeats() {
        return mvc.get().uri("/api/taken-seats").param("eventId", eventId.toString()).exchange();
    }

    /** Ana reserves these seats; returns the reservation id. */
    private String reserve(UUID... seatIds) {
        String seatList = Arrays.stream(seatIds)
                .map(seatId -> "\"" + seatId + "\"")
                .collect(Collectors.joining(", "));
        MvcTestResult result = mvc.post().with(jwt().jwt(token -> token.subject(ana.toString())))
                .uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatIds": [%s]}
                        """.formatted(eventId, seatList))
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return JsonPath.read(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$.id");
    }

    private void sql(String statement, String reservationId) {
        jdbcClient.sql(statement).param("id", UUID.fromString(reservationId)).update();
    }
}
