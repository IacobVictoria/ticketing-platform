-- B2: the lottery. With app.queue.strategy=LOTTERY, everyone who joined before the sale opened gets a random place
-- (a draw), so arriving early or having a faster connection no longer matters. Users who join after the draw are
-- added at the end, in arrival order (like Ticketmaster's Smart Queue).

-- When the draw was made; NULL = not yet (or a FIFO queue, which never draws). Set once, by the admission job.
ALTER TABLE event_queues ADD COLUMN drawn_at TIMESTAMPTZ;
