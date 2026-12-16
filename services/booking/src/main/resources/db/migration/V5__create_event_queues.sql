-- The virtual queue (B1: FIFO). Users join before or after the sale opens and get a number in arrival order;
-- after salesStartAt a job lets them in batch by batch. Only admitted users can reserve.

-- One row per event: the two numbers that describe the whole queue.
--   last_position  = the number given to the last user who joined (1, 2, 3...)
--   admitted_up_to = everyone with position <= this number has been let in
-- "How many are ahead of me" is then position - admitted_up_to - 1: no need to count rows.
CREATE TABLE event_queues (
    event_id       UUID        PRIMARY KEY,
    -- copied from platform when the queue is created: nobody is let in before it
    sales_start_at TIMESTAMPTZ NOT NULL,
    last_position  BIGINT      NOT NULL,
    admitted_up_to BIGINT      NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL,

    CONSTRAINT event_queues_positions_check CHECK (admitted_up_to >= 0 AND admitted_up_to <= last_position)
);

-- One row per user in the queue of an event.
CREATE TABLE queue_entries (
    id          UUID        PRIMARY KEY,
    event_id    UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    position    BIGINT      NOT NULL,
    -- NULL while waiting; set by the admission job when the user's turn comes
    admitted_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL,

    -- a user is in the queue of an event only once: joining again keeps the first place
    CONSTRAINT queue_entries_event_user_unique UNIQUE (event_id, user_id),
    -- two users never get the same number (and the admission job finds a batch by position fast)
    CONSTRAINT queue_entries_event_position_unique UNIQUE (event_id, position)
);
