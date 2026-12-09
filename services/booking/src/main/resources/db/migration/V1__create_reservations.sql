-- One row = one seat held (or bought) by one user for one event.
-- event_id, seat_id and user_id come from the platform service: no foreign keys,
-- because those tables live in another database (database per service).
CREATE TABLE reservations (
    id         UUID          PRIMARY KEY,
    event_id   UUID          NOT NULL,
    seat_id    UUID          NOT NULL,
    user_id    UUID          NOT NULL,
    -- copied from platform at reservation time: the user pays the price they saw, even if it changes later
    price      NUMERIC(10,2) NOT NULL,
    status     VARCHAR(20)   NOT NULL,
    -- RESERVED until this moment; after it, the seat can be reserved by someone else
    expires_at TIMESTAMPTZ   NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    updated_at TIMESTAMPTZ   NOT NULL,

    CONSTRAINT reservations_status_check CHECK (status IN ('RESERVED', 'PAID', 'EXPIRED')),
    CONSTRAINT reservations_price_check CHECK (price > 0)
);

-- THE anti-double-booking guarantee: at most one RESERVED or PAID row per seat and event.
-- A partial index (WHERE ...): EXPIRED rows are ignored, so a seat can have many expired reservations in its history.
-- Two users clicking at the same millisecond both pass the Java checks, but PostgreSQL lets only one INSERT through.
CREATE UNIQUE INDEX reservations_active_seat_unique
    ON reservations (event_id, seat_id)
    WHERE status IN ('RESERVED', 'PAID');

-- the expiry job looks for RESERVED rows whose time is up
CREATE INDEX reservations_expires_at_idx ON reservations (expires_at) WHERE status = 'RESERVED';

CREATE INDEX reservations_user_id_idx ON reservations (user_id);
