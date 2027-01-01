package ro.ticketing.booking.reservation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ro.ticketing.booking.BookingException;
import ro.ticketing.booking.platform.EventSeat;
import ro.ticketing.booking.platform.EventSector;
import ro.ticketing.booking.platform.PlatformClient;
import ro.ticketing.booking.queue.QueueService;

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
    private final ReservationStandingTicketRepository standingTicketRepository;
    private final PlatformClient platformClient;
    private final QueueService queueService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration reservationTtl;

    ReservationService(ReservationRepository reservationRepository,
            ReservationSeatRepository reservationSeatRepository,
            ReservationStandingTicketRepository standingTicketRepository, PlatformClient platformClient,
            QueueService queueService, TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.reservation.ttl}") Duration reservationTtl) {
        this.reservationRepository = reservationRepository;
        this.reservationSeatRepository = reservationSeatRepository;
        this.standingTicketRepository = standingTicketRepository;
        this.platformClient = platformClient;
        this.queueService = queueService;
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
        // 0. only users let in by the virtual queue may reserve (checked first: it is the cheapest check)
        queueService.checkAdmitted(userId, eventId);

        // 1. ask platform about every seat: does it exist, what does it cost, is the event on sale?
        Instant now = clock.instant();
        List<EventSeat> seats = new ArrayList<>();
        for (UUID seatId : seatIds) {
            EventSeat seat = platformClient.getSeat(eventId, seatId);
            checkOnSale(seat.eventId(), seat.eventStatus(), seat.salesStartAt(), now);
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
            // the database only says "a seat was taken", not which one: ask which of ours are held now
            List<UUID> taken = reservationSeatRepository.findTakenSeatIdsAmong(eventId, seatIds, now);
            throw new SeatsAlreadyReservedException(taken);
        }
    }

    /**
     * Holds "quantity" tickets in a standing sector (e.g. the pitch) for 10 minutes, without ever selling
     * more than the sector's capacity. Same shape as reserve(): platform first, then one short transaction.
     */
    Reservation reserveStanding(UUID userId, UUID eventId, UUID sectorId, int quantity) {
        // 0. same rule as for seats: the queue decides who may buy
        queueService.checkAdmitted(userId, eventId);

        // 1. ask platform: is it a standing sector, what is its capacity and price, is the event on sale?
        Instant now = clock.instant();
        EventSector sector = platformClient.getSector(eventId, sectorId);
        checkOnSale(sector.eventId(), sector.eventStatus(), sector.salesStartAt(), now);
        if (!"STANDING".equals(sector.kind())) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SECTOR_NOT_STANDING",
                    "Sector %s has numbered seats; reserve its seats instead".formatted(sectorId));
        }

        Reservation reservation = new Reservation(eventId, userId, now.plus(reservationTtl));
        reservation.addStandingTickets(sectorId, quantity, sector.price());

        // 2. one transaction: give back the tickets of overdue reservations, take ours from the counter, save.
        //    If there are not enough tickets left, the exception rolls everything back: nothing is reserved.
        return transactionTemplate.execute(transaction -> {
            List<UUID> overdue = standingTicketRepository.findOverdueReservationsHolding(eventId, sectorId, now);
            expire(overdue, now);

            standingTicketRepository.createCounterIfMissing(eventId, sectorId, sector.capacity(), now);
            if (standingTicketRepository.takeTickets(eventId, sectorId, quantity, now) == 0) {
                throw new BookingException(HttpStatus.CONFLICT, "SECTOR_SOLD_OUT",
                        "Not enough tickets left in sector " + sector.sectorName());
            }
            return reservationRepository.saveAndFlush(reservation);
        });
    }

    Reservation getForUser(UUID reservationId, UUID userId) {
        return reservationRepository.findWithTickets(reservationId, userId)
                .orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                        "Reservation not found: " + reservationId));
    }

    /**
     * The owner gives up everything in the reservation: someone else can take it right away.
     * Only an active reservation can be cancelled; a PAID one needs a refund (comes with the payment service).
     */
    Reservation cancel(UUID reservationId, UUID userId) {
        // 1. 404 if it does not exist or belongs to someone else
        Reservation reservation = getForUser(reservationId, userId);

        // 2. in one transaction: mark it CANCELLED (only if still active) and free its seats and tickets
        Instant now = clock.instant();
        Integer cancelled = transactionTemplate.execute(transaction -> {
            int changed = reservationRepository.cancelIfActive(reservationId, now);
            if (changed == 1) {
                release(List.of(reservationId), now);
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

    /** Taken tickets per standing sector, for "X tickets left". Sectors where nobody bought anything are missing. */
    List<TakenStandingTickets> takenStandingTickets(UUID eventId) {
        return standingTicketRepository.countTakenTickets(eventId, clock.instant());
    }

    /** Marks every RESERVED reservation whose time is up as EXPIRED and frees what it held. Returns how many. */
    int expireOverdue() {
        Instant now = clock.instant();
        return transactionTemplate.execute(transaction -> expire(reservationRepository.findOverdueIds(now), now));
    }

    /** Must run inside a transaction: the status change and the release go together. */
    private int expire(List<UUID> reservationIds, Instant now) {
        if (reservationIds.isEmpty()) {
            return 0;
        }
        int expired = reservationRepository.markExpired(reservationIds, now);
        release(reservationIds, now);
        return expired;
    }

    /** Frees the seats and gives the standing tickets back to their sectors. Must run inside a transaction. */
    private void release(List<UUID> reservationIds, Instant now) {
        reservationSeatRepository.releaseSeatsOf(reservationIds, now);
        standingTicketRepository.releaseTicketsOf(reservationIds, now);
    }

    private static void checkOnSale(UUID eventId, String eventStatus, Instant salesStartAt, Instant now) {
        if (!"PUBLISHED".equals(eventStatus)) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "EVENT_NOT_ON_SALE",
                    "Event %s is not on sale".formatted(eventId));
        }
        if (now.isBefore(salesStartAt)) {
            throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "SALES_NOT_STARTED",
                    "Ticket sales start at " + salesStartAt);
        }
    }
}
