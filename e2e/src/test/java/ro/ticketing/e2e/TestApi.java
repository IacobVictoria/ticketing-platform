package ro.ticketing.e2e;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.options.RequestOptions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Prepares test data straight through the API, so each test only clicks through the part it checks.
 * Paths starting with /api go through the Angular proxy (localhost:4200 -> 8081).
 */
class TestApi {

    static final String ADMIN_EMAIL = "admin@ticketing.local";
    static final String ADMIN_PASSWORD = "admin-local-password";

    /** The password of every user made by verifiedUser(). */
    static final String USER_PASSWORD = "parola-buna-123";

    private static final String MAILPIT = "http://localhost:8025";

    /** A new address on every run, so tests never collide with accounts from earlier runs. */
    static String uniqueEmail() {
        return "e2e-" + System.nanoTime() + "@test.local";
    }

    static void register(APIRequestContext request, String email, String password, String firstName) {
        APIResponse response = request.post("/api/auth/register", RequestOptions.create().setData(Map.of(
                "email", email,
                "password", password,
                "confirmPassword", password,
                "firstName", firstName,
                "lastName", "Test")));
        assertEquals(202, response.status());
    }

    /**
     * Reads the confirmation link from the email in Mailpit.
     * The email leaves in the background (@Async), so we ask a few times before giving up.
     */
    static String verificationLink(APIRequestContext request, String email) {
        for (int attempt = 0; attempt < 20; attempt++) {
            String search = request.get(MAILPIT + "/api/v1/search",
                    RequestOptions.create().setQueryParam("query", "to:" + email)).text();
            String messageId = find(search, "\"ID\"\\s*:\\s*\"([^\"]+)\"");
            if (messageId != null) {
                String message = request.get(MAILPIT + "/api/v1/message/" + messageId).text();
                return find(message, "(http://localhost:4200/verify-email\\?token=[A-Za-z0-9_-]+)");
            }
            sleep(500);
        }
        fail("No verification email arrived for " + email);
        return null;
    }

    /**
     * A new user whose email is already confirmed, ready to log in. Returns the email.
     * Same steps as a real user (register, link from Mailpit, confirm with the password), but through the API.
     */
    static String verifiedUser(APIRequestContext request, String firstName) {
        String email = uniqueEmail();
        register(request, email, USER_PASSWORD, firstName);
        String link = verificationLink(request, email);
        String token = link.substring(link.indexOf("token=") + "token=".length());

        APIResponse response = request.post("/api/auth/verify-email", RequestOptions.create()
                .setData(Map.of("token", token, "password", USER_PASSWORD)));
        assertEquals(204, response.status(), response.text());
        return email;
    }

    /** Logs in through the API and returns the access token (for requests made "as" that user). */
    static String accessToken(APIRequestContext request, String email, String password) {
        APIResponse response = request.post("/api/auth/login", RequestOptions.create()
                .setData(Map.of("email", email, "password", password)));
        assertEquals(200, response.status(), response.text());
        return find(response.text(), "\"accessToken\"\\s*:\\s*\"([^\"]+)\"");
    }

    /**
     * The id of a seat of "Tribuna 1", e.g. row "A", seat 3. Needs three GETs: event -> venue -> the sector's seats.
     * This JSON has lists, so instead of a regex we read it with Gson (it comes with Playwright).
     */
    static String seatId(APIRequestContext request, String eventId, String rowLabel, int seatNumber) {
        String venueId = json(request.get("/api/events/" + eventId)).get("venueId").getAsString();

        String sectorId = null;
        for (JsonElement sector : json(request.get("/api/venues/" + venueId)).getAsJsonArray("sectors")) {
            if (sector.getAsJsonObject().get("name").getAsString().equals("Tribuna 1")) {
                sectorId = sector.getAsJsonObject().get("id").getAsString();
            }
        }

        APIResponse seats = request.get("/api/venues/" + venueId + "/sectors/" + sectorId + "/seats");
        for (JsonElement element : JsonParser.parseString(seats.text()).getAsJsonArray()) {
            JsonObject seat = element.getAsJsonObject();
            if (seat.get("rowLabel").getAsString().equals(rowLabel) && seat.get("seatNumber").getAsInt() == seatNumber) {
                return seat.get("id").getAsString();
            }
        }
        fail("No seat " + rowLabel + seatNumber + " in Tribuna 1");
        return null;
    }

    /** Reserves seats as the given user, straight through booking (e.g. "someone else took this seat"). */
    static void reserveSeats(APIRequestContext request, String token, String eventId, List<String> seatIds) {
        APIResponse response = request.post("/api/reservations", RequestOptions.create()
                .setHeader("Authorization", "Bearer " + token)
                .setData(Map.of("eventId", eventId, "seatIds", seatIds)));
        assertEquals(201, response.status(), response.text());
    }

    /** Creates a venue (one standing + one seated sector) and an event there. Returns the event id. */
    static String createEvent(APIRequestContext request, String eventName, boolean publish) {
        // sale already open, both sectors priced: Gazon 150, Tribuna 1 250
        return createEvent(request, eventName, publish, Instant.now(), 250);
    }

    /**
     * Same, with a chosen sales start and seated price.
     * seatedPrice = null: "Tribuna 1" gets no price, so it is not on sale (only "Gazon" is).
     */
    static String createEvent(APIRequestContext request, String eventName, boolean publish,
            Instant salesStartAt, Integer seatedPrice) {
        String token = adminToken(request);

        String venueId = idFrom(request.post("/api/venues", asAdmin(token)
                .setData(Map.of("name", "Sala E2E", "city", "Cluj-Napoca", "address", "Str. Testelor 1"))));

        String standingId = idFrom(request.post("/api/venues/" + venueId + "/sectors", asAdmin(token)
                .setData(Map.of("name", "Gazon", "kind", "STANDING", "capacity", 5000))));
        String seatedId = idFrom(request.post("/api/venues/" + venueId + "/sectors", asAdmin(token)
                .setData(Map.of("name", "Tribuna 1", "kind", "SEATED"))));
        idFrom(request.post("/api/venues/" + venueId + "/sectors/" + seatedId + "/rows", asAdmin(token)
                .setData(Map.of("rowLabel", "A", "seats", 20))));

        String startsAt = Instant.now().plus(30, ChronoUnit.DAYS).toString();
        String eventId = idFrom(request.post("/api/events", asAdmin(token)
                .setData(Map.of("name", eventName, "description", "Creat de testele E2E",
                        "startsAt", startsAt, "salesStartAt", salesStartAt.toString(), "venueId", venueId))));

        setPrice(request, token, eventId, standingId, 150);
        if (seatedPrice != null) {
            setPrice(request, token, eventId, seatedId, seatedPrice);
        }

        if (publish) {
            APIResponse published = request.post("/api/events/" + eventId + "/publish", asAdmin(token));
            assertEquals(200, published.status(), published.text());
        }
        return eventId;
    }

    private static void setPrice(APIRequestContext request, String token, String eventId, String sectorId, int price) {
        APIResponse response = request.put("/api/events/" + eventId + "/prices/" + sectorId,
                asAdmin(token).setData(Map.of("price", price)));
        assertEquals(200, response.status(), response.text());
    }

    /** Request options with the admin's access token in the Authorization header. */
    private static RequestOptions asAdmin(String token) {
        return RequestOptions.create().setHeader("Authorization", "Bearer " + token);
    }

    private static String adminToken(APIRequestContext request) {
        return accessToken(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    private static JsonObject json(APIResponse response) {
        assertEquals(200, response.status(), response.text());
        return JsonParser.parseString(response.text()).getAsJsonObject();
    }

    /** The first "id" in a JSON response is the id of the created object. */
    private static String idFrom(APIResponse response) {
        assertEquals(201, response.status(), response.text());
        return find(response.text(), "\"id\"\\s*:\\s*\"([^\"]+)\"");
    }

    /** Returns the first group of the regex, or null when nothing matches. */
    private static String find(String text, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
