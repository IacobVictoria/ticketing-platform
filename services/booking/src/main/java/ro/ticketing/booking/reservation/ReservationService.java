package ro.ticketing.booking.reservation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import ro.ticketing.booking.BookingException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
class ReservationService {

    private final ReservationRepository reservationRepository;
    private final PlatformClient platformClient;
    private final Clock clock;
    private final Duration reservationTtl;

    ReservationService(ReservationRepository reservationRepository, PlatformClient platformClient, Clock clock,
            @Value("${app.reservation.ttl}") Duration reservationTtl) {
        this.reservationRepository = reservationRepository;
        this.platformClient = platformClient;
        this.clock = clock;
        this.reservationTtl = reservationTtl;
    }

    /**
     * Holds the seat for this user for 10 minutes.
     * No @Transactional on purpose: the HTTP call to platform must not keep a database connection busy,
     * and each repository call below runs in its own short transaction.
     */
    Reservation reserve(UUID userId, UUID eventId, UUID seatId) {
        // 1. ask platform: does the seat exist, what does it cost, is the event on sale?
        EventSeat seat = platformClient.getSeat(eventId, seatId);
        Instant now = clock.instant();
        if (!"PUBLISHED".equals(seat.eventStatus())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "EVENT_NOT_ON_SALE",
                    "Event %s is not on sale".formatted(eventId));
        }
        if (now.isBefore(seat.salesStartAt())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SALES_NOT_STARTED",
                    "Ticket sales start at " + seat.salesStartAt());
        }

        // 2. a reservation of this seat whose 10 minutes are over no longer counts
        reservationRepository.expireOverdueForSeat(eventId, seatId, now);

        // 3. try to take the seat. If someone holds it (RESERVED) or bought it (PAID), the unique index
        //    reservations_active_seat_unique rejects the INSERT, even if both users clicked at the same moment.
        try {
            Reservation reservation = new Reservation(eventId, seatId, userId, seat.price(), now.plus(reservationTtl));
            return reservationRepository.saveAndFlush(reservation);
        } catch (DataIntegrityViolationException e) {
            throw new BookingException(HttpStatus.CONFLICT, "SEAT_ALREADY_RESERVED",
                    "Seat %s is already reserved".formatted(seatId));
        }
    }

    Reservation getForUser(UUID reservationId, UUID userId) {
        return reservationRepository.findByIdAndUserId(reservationId, userId)
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                        "Reservation not found: " + reservationId));
    }

    /**
     * The owner gives up the seat: it can be reserved by someone else right away.
     * Only an active reservation can be cancelled; a PAID one needs a refund (comes with the payment service).
     */
    Reservation cancel(UUID reservationId, UUID userId) {
        // 1. 404 if it does not exist or belongs to someone else
        Reservation reservation = getForUser(reservationId, userId);

        // 2. change it only if it is still RESERVED and not past its expiry (one atomic UPDATE)
        Instant now = clock.instant();
        int cancelled = reservationRepository.cancelIfActive(reservationId, now);
        if (cancelled == 0) {
            throw new BookingException(HttpStatus.CONFLICT, "RESERVATION_NOT_CANCELLABLE",
                    "Only an active reservation can be cancelled; this one is " + reservation.currentStatus(now));
        }

        // 3. read it again: the UPDATE changed the row in the database, not the object loaded at step 1
        return getForUser(reservationId, userId);
    }

    /** Marks every RESERVED row whose time is up as EXPIRED. Returns how many there were. */
    int expireOverdue() {
        return reservationRepository.expireAllOverdue(clock.instant());
    }
}
