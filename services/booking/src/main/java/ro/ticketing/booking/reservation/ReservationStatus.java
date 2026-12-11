package ro.ticketing.booking.reservation;

/**
 * RESERVED -> PAID        the user paid within 10 minutes (comes with the payment service)
 * RESERVED -> EXPIRED     10 minutes passed without payment; the seat is free again
 * RESERVED -> CANCELLED   the user gave up the seat before the 10 minutes were over; free again immediately
 */
public enum ReservationStatus {
    RESERVED,
    PAID,
    EXPIRED,
    CANCELLED
}
