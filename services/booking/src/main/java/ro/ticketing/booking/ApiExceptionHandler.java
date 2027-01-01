package ro.ticketing.booking;

import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ro.ticketing.booking.reservation.SeatsAlreadyReservedException;

/** Turns a BookingException into a JSON error: {"status": 409, "detail": "...", "code": "SEAT_ALREADY_RESERVED"}. */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(BookingException.class)
    ProblemDetail handleBookingException(BookingException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setProperty("code", ex.getCode());
        // a seat conflict also says which seats were taken: "takenSeatIds": ["...", "..."]
        if (ex instanceof SeatsAlreadyReservedException conflict) {
            problem.setProperty("takenSeatIds", conflict.getTakenSeatIds());
        }
        return problem;
    }
}
