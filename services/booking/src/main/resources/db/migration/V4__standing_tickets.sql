-- Standing sectors (e.g. the pitch at a concert): no numbered seats, just a capacity.
-- A reservation there holds "N tickets in sector X", and the sector must never sell more than its capacity.

-- The counter: how many tickets of a standing sector are held right now (reserved within 10 minutes, or paid).
-- One row per (event, sector), created by the first reservation in that sector, with the capacity from platform.
CREATE TABLE standing_sector_counters (
    event_id   UUID        NOT NULL,
    sector_id  UUID        NOT NULL,
    capacity   INT         NOT NULL,
    held       INT         NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (event_id, sector_id),
    -- the safety net: even a bug in the Java code cannot sell more than the capacity (or go below zero)
    CONSTRAINT standing_sector_counters_held_check CHECK (held >= 0 AND held <= capacity)
);

-- The standing tickets of a reservation: like reservation_seats, but a quantity instead of one seat.
CREATE TABLE reservation_standing_tickets (
    id             UUID          PRIMARY KEY,
    reservation_id UUID          NOT NULL REFERENCES reservations (id),
    event_id       UUID          NOT NULL,
    sector_id      UUID          NOT NULL,
    quantity       INT           NOT NULL,
    unit_price     NUMERIC(10,2) NOT NULL,
    -- NULL = the tickets still count in the sector's counter. Set when the reservation expires or is cancelled,
    -- in the same statement that gives the tickets back to the counter.
    released_at    TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,

    CONSTRAINT reservation_standing_tickets_quantity_check CHECK (quantity BETWEEN 1 AND 10),
    CONSTRAINT reservation_standing_tickets_unit_price_check CHECK (unit_price > 0)
);

CREATE INDEX reservation_standing_tickets_reservation_id_idx ON reservation_standing_tickets (reservation_id);

-- finds the tickets still held in a sector (to expire overdue reservations right before a new one)
CREATE INDEX reservation_standing_tickets_held_idx
    ON reservation_standing_tickets (event_id, sector_id)
    WHERE released_at IS NULL;
