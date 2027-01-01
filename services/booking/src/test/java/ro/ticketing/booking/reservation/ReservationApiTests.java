package ro.ticketing.booking.reservation;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.platform.EventSeat;
import ro.ticketing.booking.platform.PlatformClient;
import ro.ticketing.booking.TestcontainersConfiguration;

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

@Import(TestcontainersConfiguration.class)
// the queue is switched off: these tests check the reservations alone (the queue has QueueApiTests)
@SpringBootTest(properties = "app.queue.enabled=false")
@AutoConfigureMockMvc
class ReservationApiTests {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    ReservationService reservationService;

    /** A fake platform: these tests check booking alone, without starting the platform service. */
    @MockitoBean
    PlatformClient platformClient;

    UUID ana = UUID.randomUUID();
    UUID bogdan = UUID.randomUUID();

    /** New ids in every test, so tests never fight over the same seats. */
    UUID eventId = UUID.randomUUID();
    UUID seatA = UUID.randomUUID();
    UUID seatB = UUID.randomUUID();
    UUID seatC = UUID.randomUUID();

    /** By default platform says: the event is published, sales started yesterday, every seat costs 250. */
    @BeforeEach
    void seatsAreOnSale() {
        platformAnswers("PUBLISHED", Instant.now().minus(Duration.ofDays(1)));
    }

    @Test
    void reservingAFreeSeatHoldsItForTenMinutes() {
        MvcTestResult result = reserve(ana, seatA);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader(HttpHeaders.LOCATION);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RESERVED");
        assertThat(result).bodyJson().extractingPath("$.totalPrice").isEqualTo(250.0);
        assertThat(result).bodyJson().extractingPath("$.seats[0].seatId").isEqualTo(seatA.toString());

        Instant expiresAt = Instant.parse(JsonPath.read(bodyOf(result), "$.expiresAt"));
        Instant expected = Instant.now().plus(Duration.ofMinutes(10));
        assertThat(expiresAt).isBetween(expected.minusSeconds(5), expected.plusSeconds(5));
    }

    @Test
    void reservesSeveralSeatsAtOnce() {
        MvcTestResult result = reserve(ana, seatA, seatB, seatC);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.seats.length()").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.totalPrice").isEqualTo(750.0);
        assertThat(heldSeats()).isEqualTo(3);
    }

    @Test
    void allOrNothingWhenOneSeatIsTaken() {
        assertThat(reserve(bogdan, seatB)).hasStatus(HttpStatus.CREATED);

        // Ana wants A, B and C together, but B is Bogdan's: she gets none of them
        MvcTestResult conflict = reserve(ana, seatA, seatB, seatC);
        assertThat(conflict)
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_ALREADY_RESERVED");
        // and the answer says which one was the problem: only B (A and C were free)
        assertThat(conflict).bodyJson().extractingPath("$.takenSeatIds").asArray()
                .containsExactly(seatB.toString());
        assertThat(reservationsOf(ana)).isZero();
        assertThat(heldSeats()).isEqualTo(1);

        // A and C were not kept by the failed attempt: someone else can take them
        assertThat(reserve(bogdan, seatA, seatC)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void sameSeatSentTwiceCountsOnce() {
        MvcTestResult result = reserve(ana, seatA, seatA);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.seats.length()").isEqualTo(1);
    }

    @Test
    void tooManyOrNoSeatsReturn400() {
        UUID[] elevenSeats = new UUID[CreateReservationRequest.MAX_SEATS + 1];
        Arrays.setAll(elevenSeats, i -> UUID.randomUUID());

        assertThat(reserve(ana, elevenSeats)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reserve(ana)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void secondUserCannotReserveTheSameSeat() {
        assertThat(reserve(ana, seatA)).hasStatus(HttpStatus.CREATED);

        assertThat(reserve(bogdan, seatA))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_ALREADY_RESERVED");
    }

    @Test
    void sameSeatAtAnotherEventIsADifferentSeat() {
        assertThat(reserve(ana, seatA)).hasStatus(HttpStatus.CREATED);
        eventId = UUID.randomUUID();

        assertThat(reserve(bogdan, seatA)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void allSeatsAreFreeAgainWhenTheReservationExpires() {
        String anasReservation = idOf(reserve(ana, seatA, seatB));
        // pretend the 10 minutes are over (instead of waiting for them)
        moveExpiryToThePast(anasReservation);

        // Bogdan asks only for B: Ana's whole reservation expires, so A is free too
        assertThat(reserve(bogdan, seatB)).hasStatus(HttpStatus.CREATED);
        assertThat(statusOf(anasReservation)).isEqualTo("EXPIRED");
        assertThat(reserve(bogdan, seatA)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void overdueReservationIsShownAsExpiredRightAway() {
        String id = idOf(reserve(ana, seatA));
        moveExpiryToThePast(id);

        // whether or not the job has run yet, the owner already sees EXPIRED
        assertThat(mvc.get().with(user(ana)).uri("/api/reservations/{id}", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("EXPIRED");
    }

    @Test
    void expiryJobExpiresOnlyOverdueReservationsAndFreesTheirSeats() {
        String overdue = idOf(reserve(ana, seatA, seatB));
        moveExpiryToThePast(overdue);
        String stillValid = idOf(reserve(ana, seatC));

        reservationService.expireOverdue();

        assertThat(statusOf(overdue)).isEqualTo("EXPIRED");
        assertThat(statusOf(stillValid)).isEqualTo("RESERVED");
        assertThat(heldSeats()).isEqualTo(1);
    }

    @Test
    void cancellingFreesAllSeatsImmediately() {
        String id = idOf(reserve(ana, seatA, seatB));

        assertThat(cancel(ana, id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
        assertThat(reserve(bogdan, seatA, seatB)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void onlyTheOwnerCanCancel() {
        String id = idOf(reserve(ana, seatA));

        assertThat(cancel(bogdan, id))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_FOUND");
        assertThat(statusOf(id)).isEqualTo("RESERVED");
    }

    @Test
    void cancellingTwiceIsRejected() {
        String id = idOf(reserve(ana, seatA));
        cancel(ana, id);

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
    }

    @Test
    void expiredReservationCannotBeCancelled() {
        String id = idOf(reserve(ana, seatA));
        moveExpiryToThePast(id);

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
    }

    @Test
    void paidReservationCannotBeCancelled() {
        String id = idOf(reserve(ana, seatA));
        // payment does not exist yet, so the test marks it PAID straight in the database
        jdbcClient.sql("update reservations set status = 'PAID' where id = :id")
                .param("id", UUID.fromString(id))
                .update();

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
        assertThat(statusOf(id)).isEqualTo("PAID");
        assertThat(heldSeats()).isEqualTo(1);
    }

    @Test
    void cannotReserveBeforeSalesStart() {
        platformAnswers("PUBLISHED", Instant.now().plus(Duration.ofHours(1)));

        assertThat(reserve(ana, seatA))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SALES_NOT_STARTED");
    }

    @Test
    void cannotReserveAtACancelledEvent() {
        platformAnswers("CANCELLED", Instant.now().minus(Duration.ofDays(1)));

        assertThat(reserve(ana, seatA))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_NOT_ON_SALE");
    }

    @Test
    void unknownSeatReturns404() {
        when(platformClient.getSeat(any(), any()))
                .thenThrow(new BookingException(HttpStatus.NOT_FOUND, "SEAT_NOT_FOUND", "no such seat"));

        assertThat(reserve(ana, seatA))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_NOT_FOUND");
    }

    @Test
    void onlyTheOwnerSeesTheReservation() {
        String id = idOf(reserve(ana, seatA, seatB));

        assertThat(mvc.get().with(user(ana)).uri("/api/reservations/{id}", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.seats.length()").isEqualTo(2);
        assertThat(mvc.get().with(user(bogdan)).uri("/api/reservations/{id}", id))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_FOUND");
    }

    @Test
    void missingFieldsReturn400() {
        assertThat(mvc.post().with(user(ana)).uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void reservingNeedsALogin() {
        assertThat(mvc.post().uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatIds": ["%s"]}
                        """.formatted(eventId, seatA)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private void platformAnswers(String eventStatus, Instant salesStartAt) {
        when(platformClient.getSeat(any(), any())).thenAnswer(call -> new EventSeat(
                call.getArgument(0), eventStatus, salesStartAt, call.getArgument(1), UUID.randomUUID(),
                "Tribuna 1", "A", 7, new BigDecimal("250.00")));
    }

    private MvcTestResult reserve(UUID userId, UUID... seatIds) {
        String seatList = Arrays.stream(seatIds)
                .map(seatId -> "\"" + seatId + "\"")
                .collect(Collectors.joining(", "));
        return mvc.post().with(user(userId)).uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatIds": [%s]}
                        """.formatted(eventId, seatList))
                .exchange();
    }

    private MvcTestResult cancel(UUID userId, String reservationId) {
        return mvc.post().with(user(userId)).uri("/api/reservations/{id}/cancel", reservationId).exchange();
    }

    /** A fake, already checked JWT whose "sub" is this user id (what platform puts in real tokens). */
    private static RequestPostProcessor user(UUID userId) {
        return jwt().jwt(token -> token.subject(userId.toString()));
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

    /** How many seats of this test's event are taken right now. */
    private long heldSeats() {
        return jdbcClient.sql("select count(*) from reservation_seats where event_id = :eventId and released_at is null")
                .param("eventId", eventId)
                .query(Long.class)
                .single();
    }

    private long reservationsOf(UUID userId) {
        return jdbcClient.sql("select count(*) from reservations where user_id = :userId")
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    private static String idOf(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return JsonPath.read(bodyOf(result), "$.id");
    }

    private static String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
