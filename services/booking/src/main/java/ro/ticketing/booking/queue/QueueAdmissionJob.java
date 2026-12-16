package ro.ticketing.booking.queue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every admit-interval (10 s), lets the next batch of every open queue in. Like ReservationExpiryJob. */
@Component
class QueueAdmissionJob {

    private static final Logger log = LoggerFactory.getLogger(QueueAdmissionJob.class);

    private final QueueService queueService;

    QueueAdmissionJob(QueueService queueService) {
        this.queueService = queueService;
    }

    @Scheduled(fixedDelayString = "${app.queue.admit-interval}")
    void admitNextBatch() {
        int admitted = queueService.admitNext();
        if (admitted > 0) {
            log.info("Let {} users in from the queues", admitted);
        }
    }
}
