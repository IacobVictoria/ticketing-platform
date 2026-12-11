-- The user can give up a reservation before its 10 minutes are over: the seat is free again immediately.
-- A CHECK constraint cannot be edited, so it is dropped and created again with the new value.
ALTER TABLE reservations DROP CONSTRAINT reservations_status_check;
ALTER TABLE reservations ADD CONSTRAINT reservations_status_check
    CHECK (status IN ('RESERVED', 'PAID', 'EXPIRED', 'CANCELLED'));

-- reservations_active_seat_unique needs no change: it only covers RESERVED and PAID,
-- so a CANCELLED row no longer blocks the seat.
