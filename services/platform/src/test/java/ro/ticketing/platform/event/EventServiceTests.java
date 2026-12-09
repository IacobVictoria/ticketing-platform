package ro.ticketing.platform.event;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import ro.ticketing.platform.TestcontainersConfiguration;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class EventServiceTests {

    /** A moment in the past: tickets are already on sale for every event created with it. */
    static final Instant SALES_OPEN = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    EventService eventService;

    @Autowired
    JdbcClient jdbcClient;

    UUID venueId;

    /** Venue creation is internal to the venue module, so test data is inserted directly. */
    @BeforeEach
    void createVenue() {
        venueId = UUID.randomUUID();
        jdbcClient.sql("""
                        insert into venues (id, name, city, created_at, updated_at)
                        values (:id, 'Arena Nationala', 'Bucuresti', now(), now())
                        """)
                .param("id", venueId)
                .update();
    }

    @Test
    void createdEventStartsAsDraft() {
        Event event = eventService.create("Concert", "Open air", inDays(30), SALES_OPEN, venueId);

        Event loaded = eventService.getById(event.getId());
        assertThat(loaded.getStatus()).isEqualTo(EventStatus.DRAFT);
        assertThat(loaded.getVenueId()).isEqualTo(venueId);
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    @Test
    void rejectsEventInThePast() {
        assertThatThrownBy(() -> eventService.create("Old", null, Instant.now().minusSeconds(60), SALES_OPEN, venueId))
                .isInstanceOf(EventStartInPastException.class);
    }

    @Test
    void rejectsSalesStartingAfterTheEvent() {
        Instant startsAt = inDays(30);

        assertThatThrownBy(() -> eventService.create("Concert", null, startsAt, startsAt.plusSeconds(1), venueId))
                .isInstanceOf(SalesStartInvalidException.class);
        assertThatThrownBy(() -> eventService.create("Concert", null, startsAt, startsAt, venueId))
                .isInstanceOf(SalesStartInvalidException.class);
    }

    @Test
    void createdEventKeepsItsSalesStart() {
        // whole seconds: Java keeps nanoseconds, PostgreSQL only microseconds
        Instant salesStartAt = inDays(7).truncatedTo(ChronoUnit.SECONDS);

        Event event = eventService.create("Concert", null, inDays(30), salesStartAt, venueId);

        assertThat(eventService.getById(event.getId()).getSalesStartAt()).isEqualTo(salesStartAt);
    }

    @Test
    void rejectsUnknownVenue() {
        assertThatThrownBy(() -> eventService.create("Concert", null, inDays(30), SALES_OPEN, UUID.randomUUID()))
                .hasFieldOrPropertyWithValue("code", "VENUE_NOT_FOUND");
    }

    @Test
    void publishedEventsAreListedByStartDate() {
        Event later = eventService.create("Later", null, inDays(60), SALES_OPEN, venueId);
        Event sooner = eventService.create("Sooner", null, inDays(10), SALES_OPEN, venueId);
        Event draft = eventService.create("Draft", null, inDays(5), SALES_OPEN, venueId);
        eventService.publish(later.getId());
        eventService.publish(sooner.getId());

        assertThat(eventService.listPublished())
                .extracting(Event::getId)
                .containsSubsequence(sooner.getId(), later.getId())
                .doesNotContain(draft.getId());
    }

    @Test
    void cannotPublishTwice() {
        Event event = eventService.create("Concert", null, inDays(30), SALES_OPEN, venueId);
        eventService.publish(event.getId());

        assertThatThrownBy(() -> eventService.publish(event.getId()))
                .isInstanceOf(InvalidEventStateException.class);
    }

    @Test
    void cannotPublishWithoutVenue() {
        Event event = eventService.create("Concert", null, inDays(30), SALES_OPEN, null);

        assertThatThrownBy(() -> eventService.publish(event.getId()))
                .isInstanceOf(EventVenueMissingException.class);
    }

    @Test
    void unknownIdThrowsNotFound() {
        assertThatThrownBy(() -> eventService.getById(UUID.randomUUID()))
                .isInstanceOf(EventNotFoundException.class);
    }

    private static Instant inDays(int days) {
        return Instant.now().plus(Duration.ofDays(days));
    }
}
