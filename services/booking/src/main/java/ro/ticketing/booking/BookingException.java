package ro.ticketing.booking;

import org.springframework.http.HttpStatus;

/**
 * Every business error of the booking service: an HTTP status, a stable code the frontend can rely on
 * (e.g. SEAT_ALREADY_RESERVED) and a message. One class is enough for now; platform has a class per error.
 */
public class BookingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BookingException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
