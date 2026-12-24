-- When it was made: somebody who books and cancels all day writes to the professional each time.
ALTER TABLE appointment ADD COLUMN booked_at timestamptz NOT NULL DEFAULT now();
