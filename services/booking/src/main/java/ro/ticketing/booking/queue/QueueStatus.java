package ro.ticketing.booking.queue;

public enum QueueStatus {
    /** In the queue, the turn has not come yet. */
    WAITING,
    /** Let in: may reserve until admissionExpiresAt. */
    ADMITTED,
    /** Was let in but did not reserve in time; the turn is lost. */
    ADMISSION_EXPIRED
}
