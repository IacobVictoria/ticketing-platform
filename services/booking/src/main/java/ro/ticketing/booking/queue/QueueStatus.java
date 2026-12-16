package ro.ticketing.booking.queue;

public enum QueueStatus {
    /** LOTTERY only: in the waiting room, the places are drawn when the sale opens. */
    WAITING_FOR_DRAW,
    /** In the queue, the turn has not come yet. */
    WAITING,
    /** Let in: may reserve until admissionExpiresAt. */
    ADMITTED,
    /** Was let in but did not reserve in time; the turn is lost. */
    ADMISSION_EXPIRED
}
