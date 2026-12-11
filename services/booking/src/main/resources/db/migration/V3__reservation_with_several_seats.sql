-- One reservation can now hold several seats (friends buy 2-4 tickets together), all or nothing.
--   reservations       = the "header": who, which event, status, until when, total to pay
--   reservation_seats  = one row per seat of the reservation, with its price
-- Like an order and its order lines.

CREATE TABLE reservation_seats (
    id             UUID          PRIMARY KEY,
    reservation_id UUID          NOT NULL REFERENCES reservations (id),
    -- copied from the reservation: the anti-double-booking index below needs it on this table
    event_id       UUID          NOT NULL,
    seat_id        UUID          NOT NULL,
    price          NUMERIC(10,2) NOT NULL,
    -- NULL = the seat is held by this reservation (RESERVED or PAID).
    -- Set when the reservation expires or is cancelled: from that moment the seat is free again.
    released_at    TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,

    CONSTRAINT reservation_seats_price_check CHECK (price > 0)
);

-- existing reservations (one seat each) become a header + one seat row
INSERT INTO reservation_seats (id, reservation_id, event_id, seat_id, price, released_at, created_at, updated_at)
SELECT gen_random_uuid(), id, event_id, seat_id, price,
       CASE WHEN status IN ('RESERVED', 'PAID') THEN NULL ELSE updated_at END,
       created_at, updated_at
FROM reservations;

-- THE anti-double-booking guarantee moves to the seat rows:
-- at most one row per (event, seat) that still holds the seat. Released rows stay as history.
DROP INDEX reservations_active_seat_unique;
CREATE UNIQUE INDEX reservation_seats_held_unique
    ON reservation_seats (event_id, seat_id)
    WHERE released_at IS NULL;

CREATE INDEX reservation_seats_reservation_id_idx ON reservation_seats (reservation_id);

-- the header no longer has one seat; its price becomes the total of all seats
ALTER TABLE reservations DROP COLUMN seat_id;
ALTER TABLE reservations RENAME COLUMN price TO total_price;
ALTER TABLE reservations RENAME CONSTRAINT reservations_price_check TO reservations_total_price_check;
