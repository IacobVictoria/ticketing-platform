package ro.ticketing.booking.queue;

/** How the order of the queue is decided (app.queue.strategy). The k6 tests compare them. */
public enum QueueStrategy {
    /** First come, first served: the place is the arrival order. */
    FIFO,
    /** Everyone who joined before the sale opened gets a random place; later arrivals queue up behind them. */
    LOTTERY
}
