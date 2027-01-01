package ro.ticketing.booking.reservation;

import org.springframework.http.HttpStatus;
import ro.ticketing.booking.BookingException;

import java.util.List;
import java.util.UUID;

/**
 * 409 SEAT_ALREADY_RESERVED, plus the seats that were taken, so the frontend can name them
 * ("Tribuna 1, rândul A, locul 7 was just reserved by someone else") instead of "one of your seats".
 * The list can be empty: the other reservation may have been cancelled in the meantime.
 */
public class SeatsAlreadyReservedException extends BookingException {

    private final List<UUID> takenSeatIds;

    SeatsAlreadyReservedException(List<UUID> takenSeatIds) {
        super(HttpStatus.CONFLICT, "SEAT_ALREADY_RESERVED",
                "At least one of the seats is already reserved; nothing was reserved");
        this.takenSeatIds = takenSeatIds;
    }

    public List<UUID> getTakenSeatIds() {
        return takenSeatIds;
    }
}
