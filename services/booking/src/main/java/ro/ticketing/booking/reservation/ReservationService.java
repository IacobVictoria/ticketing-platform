package ro.ticketing.booking.reservation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ro.ticketing.booking.BookingException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
class ReservationService {

    private final ReservationRepository reservationRepository;
    private final ReservationSeatRepository reservationSeatRepository;
    private final PlatformClient platformClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration reservationTtl;

    ReservationService(ReservationRepository reservationRepository,
            ReservationSeatRepository reservationSeatRepository, PlatformClient platformClient,
            TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.reservation.ttl}") Duration reservationTtl) {
        this.reservationRepository = reservationRepository;
        this.reservationSeatRepository = reservationSeatRepository;
        this.platformClient = platformClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.reservationTtl = reservationTtl;
    }

    /**
     * Holds all the seats for this user for 10 minutes, or none of them.
     * No @Transactional on the method: the HTTP calls to platform must not keep a database connection busy.
     * Only the database part runs in a transaction, with transactionTemplate.execute(...) (= DB::transaction).
     */
    Reservation reserve(UUID userId, UUID eventId, Set<UUID> seatIds) {
        // 1. ask platform about every seat: does it exist, what does it cost, is the event on sale?
        Instant now = clock.instant();
        List<EventSeat> seats = new ArrayList<>();
        for (UUID seatId : seatIds) {
            EventSeat seat = platformClient.getSeat(eventId, seatId);
            checkOnSale(seat, now);
            seats.add(seat);
        }

        Reservation reservation = new Reservation(eventId, userId, now.plus(reservationTtl));
        for (EventSeat seat : seats) {
            reservation.addSeat(seat.seatId(), seat.price());
        }

        // 2. one transaction: free the seats whose old reservation is over, then insert the header + all seats.
        //    If ANY seat is still held by someone, the unique index reservation_seats_held_unique rejects its
        //    INSERT, the whole transaction is rolled back, and no seat is reserved: all or nothing.
        try {
            return transactionTemplate.execute(transaction -> {
                List<UUID> overdue = reservationSeatRepository.findOverdueReservationsHolding(eventId, seatIds, now);
                expire(overdue, now);
                return reservationRepository.saveAndFlush(reservation);
            });
        } catch (DataIntegrityViolationException e) {
            throw new BookingException(HttpStatus.CONFLICT, "SEAT_ALREADY_RESERVED",
                    "At least one of the seats is already reserved; nothing was reserved");
        }
    }

    Reservation getForUser(UUID reservationId, UUID userId) {
        return reservationRepository.findWithSeats(reservationId, userId)
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                        "Reservation not found: " + reservationId));
    }

    /**
     * The owner gives up all the seats: they can be reserved by someone else right away.
     * Only an active reservation can be cancelled; a PAID one needs a refund (comes with the payment service).
     */
    Reservation cancel(UUID reservationId, UUID userId) {
        // 1. 404 if it does not exist or belongs to someone else
        Reservation reservation = getForUser(reservationId, userId);

        // 2. in one transaction: mark it CANCELLED (only if still active) and free its seats
        Instant now = clock.instant();
        Integer cancelled = transactionTemplate.execute(transaction -> {
            int changed = reservationRepository.cancelIfActive(reservationId, now);
            if (changed == 1) {
                reservationSeatRepository.releaseSeatsOf(List.of(reservationId), now);
            }
            return changed;
        });
        if (cancelled == 0) {
            throw new BookingException(HttpStatus.CONFLICT, "RESERVATION_NOT_CANCELLABLE",
                    "Only an active reservation can be cancelled; this one is " + reservation.currentStatus(now));
        }

        // 3. read it again: the UPDATE changed the row in the database, not the object loaded at step 1
        return getForUser(reservationId, userId);
    }

    /**
     * The ids of the taken seats of an event, for the seat map. Only ids: who took them stays private.
     * An unknown event simply has no taken seats (no call to platform, so this stays cheap under load).
     */
    List<UUID> takenSeats(UUID eventId) {
        return reservationSeatRepository.findTakenSeatIds(eventId, clock.instant());
    }

    /** Marks every RESERVED reservation whose time is up as EXPIRED and frees its seats. Returns how many. */
    int expireOverdue() {
        Instant now = clock.instant();
        return transactionTemplate.execute(transaction -> expire(reservationRepository.findOverdueIds(now), now));
    }

    /** Must run inside a transaction: the status change and the release of the seats go together. */
    private int expire(List<UUID> reservationIds, Instant now) {
        if (reservationIds.isEmpty()) {
            return 0;
        }
        int expired = reservationRepository.markExpired(reservationIds, now);
        reservationSeatRepository.releaseSeatsOf(reservationIds, now);
        return expired;
    }

    private static void checkOnSale(EventSeat seat, Instant now) {
        if (!"PUBLISHED".equals(seat.eventStatus())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "EVENT_NOT_ON_SALE",
                    "Event %s is not on sale".formatted(seat.eventId()));
        }
        if (now.isBefore(seat.salesStartAt())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SALES_NOT_STARTED",
                    "Ticket sales start at " + seat.salesStartAt());
        }
    }
}
