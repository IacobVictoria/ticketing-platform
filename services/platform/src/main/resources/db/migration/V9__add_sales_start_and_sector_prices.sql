-- when the tickets go on sale (the virtual queue opens at this moment); must be before the event starts
ALTER TABLE events ADD COLUMN sales_start_at TIMESTAMPTZ;

-- events created before this column existed: on sale since they were created (or 1 hour before they start)
UPDATE events SET sales_start_at = LEAST(created_at, starts_at - INTERVAL '1 hour');

ALTER TABLE events ALTER COLUMN sales_start_at SET NOT NULL;
ALTER TABLE events ADD CONSTRAINT events_sales_start_check CHECK (sales_start_at < starts_at);

-- the price of a ticket in one sector, for one event.
-- Not a column on sectors: the same venue hosts many events, each with its own prices.
-- A sector without a row here is not on sale for that event.
CREATE TABLE event_sector_prices (
    id         UUID          PRIMARY KEY,
    event_id   UUID          NOT NULL REFERENCES events (id),
    sector_id  UUID          NOT NULL REFERENCES sectors (id),
    -- in RON, with 2 decimals (NUMERIC is exact; never store money as a floating point number)
    price      NUMERIC(10,2) NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    updated_at TIMESTAMPTZ   NOT NULL,

    CONSTRAINT event_sector_prices_unique UNIQUE (event_id, sector_id),
    CONSTRAINT event_sector_prices_price_check CHECK (price > 0)
);

CREATE INDEX event_sector_prices_sector_id_idx ON event_sector_prices (sector_id);
