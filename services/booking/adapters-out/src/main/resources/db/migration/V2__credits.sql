-- What a seat costs, and bookings that wait for their payment (ADR 0013).
ALTER TABLE class_type ADD COLUMN credits int NOT NULL DEFAULT 0;
ALTER TABLE session ADD COLUMN credits int NOT NULL DEFAULT 0;
ALTER TABLE booking ADD COLUMN paying_since timestamptz;
ALTER TABLE booking ADD COLUMN moved_up boolean NOT NULL DEFAULT false;
CREATE INDEX booking_paying ON booking (paying_since) WHERE paying_since IS NOT NULL;

DROP INDEX one_booking_per_person;
CREATE UNIQUE INDEX one_booking_per_person ON booking (session_id, person_id)
  WHERE status IN ('PAYING', 'BOOKED', 'WAITING', 'ATTENDED', 'MISSED');

-- The scheduler looks for payments that nobody answered.
CREATE POLICY scheduler ON booking FOR SELECT USING (current_setting('app.all_tenants', true) = 'on');
