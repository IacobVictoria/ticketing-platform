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
import ro.ticketing.booking.TestcontainersConfiguration;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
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

    /** New ids in every test, so tests never fight over the same seat. */
    UUID eventId = UUID.randomUUID();
    UUID seatId = UUID.randomUUID();

    /** By default platform says: the event is published, sales started yesterday, the seat costs 250. */
    @BeforeEach
    void seatIsOnSale() {
        platformAnswers("PUBLISHED", Instant.now().minus(Duration.ofDays(1)));
    }

    @Test
    void reservingAFreeSeatHoldsItForTenMinutes() {
        MvcTestResult result = reserve(ana);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader(HttpHeaders.LOCATION);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RESERVED");
        assertThat(result).bodyJson().extractingPath("$.price").isEqualTo(250.0);

        Instant expiresAt = Instant.parse(JsonPath.read(bodyOf(result), "$.expiresAt"));
        Instant expected = Instant.now().plus(Duration.ofMinutes(10));
        assertThat(expiresAt).isBetween(expected.minusSeconds(5), expected.plusSeconds(5));
    }

    @Test
    void secondUserCannotReserveTheSameSeat() {
        assertThat(reserve(ana)).hasStatus(HttpStatus.CREATED);

        assertThat(reserve(bogdan))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_ALREADY_RESERVED");
    }

    @Test
    void sameSeatAtAnotherEventIsADifferentSeat() {
        assertThat(reserve(ana)).hasStatus(HttpStatus.CREATED);
        eventId = UUID.randomUUID();

        assertThat(reserve(bogdan)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void seatIsFreeAgainWhenTheReservationExpires() {
        String anasReservation = idOf(reserve(ana));
        // pretend the 10 minutes are over (instead of waiting for them)
        moveExpiryToThePast(anasReservation);

        assertThat(reserve(bogdan)).hasStatus(HttpStatus.CREATED);
        assertThat(statusOf(anasReservation)).isEqualTo("EXPIRED");
    }

    @Test
    void overdueReservationIsShownAsExpiredRightAway() {
        String id = idOf(reserve(ana));
        moveExpiryToThePast(id);

        // whether or not the job has run yet, the owner already sees EXPIRED
        assertThat(mvc.get().with(user(ana)).uri("/api/reservations/{id}", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("EXPIRED");
    }

    @Test
    void expiryJobExpiresOnlyOverdueReservations() {
        String overdue = idOf(reserve(ana));
        moveExpiryToThePast(overdue);
        seatId = UUID.randomUUID();
        String stillValid = idOf(reserve(ana));

        reservationService.expireOverdue();

        assertThat(statusOf(overdue)).isEqualTo("EXPIRED");
        assertThat(statusOf(stillValid)).isEqualTo("RESERVED");
    }

    @Test
    void cancellingFreesTheSeatImmediately() {
        String id = idOf(reserve(ana));

        assertThat(cancel(ana, id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
        assertThat(reserve(bogdan)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void onlyTheOwnerCanCancel() {
        String id = idOf(reserve(ana));

        assertThat(cancel(bogdan, id))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_FOUND");
        assertThat(statusOf(id)).isEqualTo("RESERVED");
    }

    @Test
    void cancellingTwiceIsRejected() {
        String id = idOf(reserve(ana));
        cancel(ana, id);

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
    }

    @Test
    void expiredReservationCannotBeCancelled() {
        String id = idOf(reserve(ana));
        moveExpiryToThePast(id);

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
    }

    @Test
    void paidReservationCannotBeCancelled() {
        String id = idOf(reserve(ana));
        // payment does not exist yet, so the test marks it PAID straight in the database
        jdbcClient.sql("update reservations set status = 'PAID' where id = :id")
                .param("id", UUID.fromString(id))
                .update();

        assertThat(cancel(ana, id))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("RESERVATION_NOT_CANCELLABLE");
        assertThat(statusOf(id)).isEqualTo("PAID");
    }

    @Test
    void cannotReserveBeforeSalesStart() {
        platformAnswers("PUBLISHED", Instant.now().plus(Duration.ofHours(1)));

        assertThat(reserve(ana))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SALES_NOT_STARTED");
    }

    @Test
    void cannotReserveAtACancelledEvent() {
        platformAnswers("CANCELLED", Instant.now().minus(Duration.ofDays(1)));

        assertThat(reserve(ana))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_NOT_ON_SALE");
    }

    @Test
    void unknownSeatReturns404() {
        when(platformClient.getSeat(any(), any()))
                .thenThrow(new BookingException(HttpStatus.NOT_FOUND, "SEAT_NOT_FOUND", "no such seat"));

        assertThat(reserve(ana))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_NOT_FOUND");
    }

    @Test
    void onlyTheOwnerSeesTheReservation() {
        String id = idOf(reserve(ana));

        assertThat(mvc.get().with(user(ana)).uri("/api/reservations/{id}", id))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("RESERVED");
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
                        {"eventId": "%s", "seatId": "%s"}
                        """.formatted(eventId, seatId)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private void platformAnswers(String eventStatus, Instant salesStartAt) {
        when(platformClient.getSeat(any(), any())).thenAnswer(call -> new EventSeat(
                call.getArgument(0), eventStatus, salesStartAt, call.getArgument(1), UUID.randomUUID(),
                "Tribuna 1", "A", 7, new BigDecimal("250.00")));
    }

    private MvcTestResult reserve(UUID userId) {
        return mvc.post().with(user(userId)).uri("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId": "%s", "seatId": "%s"}
                        """.formatted(eventId, seatId))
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

    private static String idOf(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return JsonPath.read(bodyOf(result), "$.id");
    }

    private static String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
