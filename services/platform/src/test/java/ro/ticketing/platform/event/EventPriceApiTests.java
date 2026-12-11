package ro.ticketing.platform.event;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ro.ticketing.platform.TestcontainersConfiguration;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** Ticket prices per sector, and the seat lookup the booking service uses. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class EventPriceApiTests {

    static final RequestPostProcessor ADMIN = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

    @Autowired
    MockMvcTester mvc;

    String venueId;
    String tribuneId;
    String lawnId;
    String seatId;
    String eventId;

    /** A venue with a seated sector "Tribuna 1" (row A, 5 seats) and a standing sector "Gazon", and a draft event there. */
    @BeforeEach
    void createVenueAndEvent() {
        venueId = idOf(post("/api/venues", """
                {"name": "Arena", "city": "Cluj-Napoca"}
                """));
        tribuneId = idOf(post("/api/venues/" + venueId + "/sectors", """
                {"name": "Tribuna 1", "kind": "SEATED"}
                """));
        lawnId = idOf(post("/api/venues/" + venueId + "/sectors", """
                {"name": "Gazon", "kind": "STANDING", "capacity": 1000}
                """));
        MvcTestResult row = post("/api/venues/" + venueId + "/sectors/" + tribuneId + "/rows", """
                {"rowLabel": "A", "seats": 5}
                """);
        seatId = JsonPath.read(bodyOf(row), "$[0].id");
        eventId = idOf(post("/api/events", """
                {"name": "Concert", "startsAt": "%s", "salesStartAt": "2026-01-01T00:00:00Z", "venueId": "%s"}
                """.formatted(Instant.now().plus(Duration.ofDays(30)), venueId)));
    }

    @Test
    void adminSetsAndChangesSectorPrices() {
        assertThat(setPrice(tribuneId, "250.00"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.price").isEqualTo(250.0);
        setPrice(lawnId, "150");
        setPrice(tribuneId, "300.50");

        MvcTestResult prices = mvc.get().with(ADMIN).uri("/api/events/{id}/prices", eventId).exchange();
        assertThat(prices).hasStatusOk();
        assertThat(prices).bodyJson().extractingPath("$.length()").isEqualTo(2);
        assertThat(prices).bodyJson().extractingPath("$[?(@.sectorId == '%s')].price".formatted(tribuneId))
                .asArray().containsExactly(300.5);
    }

    @Test
    void invalidPricesAreRejected() {
        assertThat(setPrice(tribuneId, "0")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(setPrice(tribuneId, "-10")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(setPrice(tribuneId, "12.345")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void sectorOfAnotherVenueCannotGetAPrice() {
        String otherVenue = idOf(post("/api/venues", """
                {"name": "Alta sala", "city": "Iasi"}
                """));
        String otherSector = idOf(post("/api/venues/" + otherVenue + "/sectors", """
                {"name": "Balcon", "kind": "STANDING", "capacity": 100}
                """));

        assertThat(setPrice(otherSector, "100"))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_NOT_FOUND");
    }

    @Test
    void pricesCannotChangeAfterPublishing() {
        setPrice(tribuneId, "250");
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        assertThat(setPrice(tribuneId, "999"))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_INVALID_STATE");
    }

    @Test
    void changingTheVenueRemovesThePrices() {
        setPrice(tribuneId, "250");
        String otherVenue = idOf(post("/api/venues", """
                {"name": "Alta sala", "city": "Iasi"}
                """));

        mvc.put().with(ADMIN).uri("/api/events/{id}/venue", eventId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"venueId": "%s"}
                        """.formatted(otherVenue))
                .exchange();

        assertThat(mvc.get().with(ADMIN).uri("/api/events/{id}/prices", eventId))
                .hasStatusOk()
                .bodyJson().extractingPath("$.length()").isEqualTo(0);
    }

    @Test
    void seatLookupReturnsSectorPriceAndSalesStart() {
        setPrice(tribuneId, "250");
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        // no token: this is what the booking service sees
        MvcTestResult result = mvc.get().uri("/api/events/{id}/seats/{seatId}", eventId, seatId).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.eventStatus").isEqualTo("PUBLISHED");
        assertThat(result).bodyJson().extractingPath("$.salesStartAt").isEqualTo("2026-01-01T00:00:00Z");
        assertThat(result).bodyJson().extractingPath("$.sectorId").isEqualTo(tribuneId);
        assertThat(result).bodyJson().extractingPath("$.sectorName").isEqualTo("Tribuna 1");
        assertThat(result).bodyJson().extractingPath("$.rowLabel").isEqualTo("A");
        assertThat(result).bodyJson().extractingPath("$.seatNumber").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.price").isEqualTo(250.0);
    }

    @Test
    void seatOfASectorWithoutPriceIsNotOnSale() {
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        assertThat(mvc.get().uri("/api/events/{id}/seats/{seatId}", eventId, seatId))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_NOT_ON_SALE");
    }

    @Test
    void unknownSeatAndDraftEventReturn404() {
        setPrice(tribuneId, "250");

        // the event is still a draft: visitors (and booking) do not see it
        assertThat(mvc.get().uri("/api/events/{id}/seats/{seatId}", eventId, seatId))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_NOT_FOUND");

        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();
        assertThat(mvc.get().uri("/api/events/{id}/seats/{seatId}", eventId, UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("SEAT_NOT_FOUND");
    }

    @Test
    void standingSectorLookupReturnsCapacityPriceAndSalesStart() {
        setPrice(lawnId, "150");
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        // no token: this is what the booking service sees
        MvcTestResult result = mvc.get().uri("/api/events/{id}/sectors/{sectorId}", eventId, lawnId).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.eventStatus").isEqualTo("PUBLISHED");
        assertThat(result).bodyJson().extractingPath("$.salesStartAt").isEqualTo("2026-01-01T00:00:00Z");
        assertThat(result).bodyJson().extractingPath("$.sectorId").isEqualTo(lawnId);
        assertThat(result).bodyJson().extractingPath("$.sectorName").isEqualTo("Gazon");
        assertThat(result).bodyJson().extractingPath("$.kind").isEqualTo("STANDING");
        assertThat(result).bodyJson().extractingPath("$.capacity").isEqualTo(1000);
        assertThat(result).bodyJson().extractingPath("$.price").isEqualTo(150.0);
    }

    @Test
    void seatedSectorLookupHasNoCapacity() {
        setPrice(tribuneId, "250");
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        MvcTestResult result = mvc.get().uri("/api/events/{id}/sectors/{sectorId}", eventId, tribuneId).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.kind").isEqualTo("SEATED");
        assertThat(result).bodyJson().extractingPath("$.capacity").isNull();
    }

    @Test
    void sectorWithoutPriceIsNotOnSale() {
        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();

        assertThat(mvc.get().uri("/api/events/{id}/sectors/{sectorId}", eventId, lawnId))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_NOT_ON_SALE");
    }

    @Test
    void unknownSectorAndDraftEventReturn404() {
        setPrice(lawnId, "150");

        // the event is still a draft: visitors (and booking) do not see it
        assertThat(mvc.get().uri("/api/events/{id}/sectors/{sectorId}", eventId, lawnId))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("EVENT_NOT_FOUND");

        mvc.post().with(ADMIN).uri("/api/events/{id}/publish", eventId).exchange();
        assertThat(mvc.get().uri("/api/events/{id}/sectors/{sectorId}", eventId, UUID.randomUUID()))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.code").isEqualTo("SECTOR_NOT_FOUND");
    }

    @Test
    void onlyAdminsSetPrices() {
        assertThat(mvc.put().uri("/api/events/{id}/prices/{sectorId}", eventId, tribuneId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"price": 10}
                        """))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    private MvcTestResult setPrice(String sectorId, String price) {
        return mvc.put().with(ADMIN).uri("/api/events/{id}/prices/{sectorId}", eventId, sectorId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"price": %s}
                        """.formatted(price))
                .exchange();
    }

    private MvcTestResult post(String uri, String json) {
        MvcTestResult result = mvc.post().with(ADMIN).uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private static String idOf(MvcTestResult result) {
        return JsonPath.read(bodyOf(result), "$.id");
    }

    private static String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
