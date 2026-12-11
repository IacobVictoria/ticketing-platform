package ro.ticketing.booking.reservation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A unit test: no Spring, no database, just the Reservation class. Runs in milliseconds.
 * The times are fixed, so the test gives the same result whenever it runs.
 */
class ReservationTests {

    static final Instant EXPIRES_AT = Instant.parse("2026-12-09T12:10:00Z");

    @Test
    void isReservedBeforeItsExpiry() {
        Reservation reservation = reservationExpiringAt(EXPIRES_AT);

        assertThat(reservation.currentStatus(EXPIRES_AT.minusSeconds(1))).isEqualTo(ReservationStatus.RESERVED);
    }

    @Test
    void isExpiredFromTheExactExpiryMoment() {
        Reservation reservation = reservationExpiringAt(EXPIRES_AT);

        assertThat(reservation.currentStatus(EXPIRES_AT)).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(reservation.currentStatus(EXPIRES_AT.plusSeconds(60))).isEqualTo(ReservationStatus.EXPIRED);
    }

    @Test
    void storedStatusIsNotChanged() {
        Reservation reservation = reservationExpiringAt(EXPIRES_AT);

        reservation.currentStatus(EXPIRES_AT.plusSeconds(60));

        // only the job (or the next reservation of the seat) writes EXPIRED to the database
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @Test
    void totalPriceIsTheSumOfTheSeats() {
        Reservation reservation = new Reservation(UUID.randomUUID(), UUID.randomUUID(), EXPIRES_AT);

        reservation.addSeat(UUID.randomUUID(), new BigDecimal("250.00"));
        reservation.addSeat(UUID.randomUUID(), new BigDecimal("150.50"));

        assertThat(reservation.getTotalPrice()).isEqualByComparingTo("400.50");
        assertThat(reservation.getSeats()).hasSize(2);
    }

    private static Reservation reservationExpiringAt(Instant expiresAt) {
        Reservation reservation = new Reservation(UUID.randomUUID(), UUID.randomUUID(), expiresAt);
        reservation.addSeat(UUID.randomUUID(), new BigDecimal("250.00"));
        return reservation;
    }
}
