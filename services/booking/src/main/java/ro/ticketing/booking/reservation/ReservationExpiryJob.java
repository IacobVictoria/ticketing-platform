package ro.ticketing.booking.reservation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every 30 seconds: unpaid reservations whose 10 minutes are over become EXPIRED.
 * Like a Laravel scheduled command ($schedule->command(...)->everyThirtySeconds()), but inside the app.
 */
@Component
class ReservationExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryJob.class);

    private final ReservationService reservationService;

    ReservationExpiryJob(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    /** fixedDelay: the next run starts 30 s after the previous one ended, so two runs never overlap. */
    @Scheduled(fixedDelayString = "${app.reservation.expiry-check-interval}")
    void expireOverdueReservations() {
        int expired = reservationService.expireOverdue();
        if (expired > 0) {
            log.info("Expired {} unpaid reservations", expired);
        }
    }
}
