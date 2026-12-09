package ro.ticketing.booking;

import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns a BookingException into a JSON error: {"status": 409, "detail": "...", "code": "SEAT_ALREADY_RESERVED"}. */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(BookingException.class)
    ProblemDetail handleBookingException(BookingException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setProperty("code", ex.getCode());
        return problem;
    }
}
