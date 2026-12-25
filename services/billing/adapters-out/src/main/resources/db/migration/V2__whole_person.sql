-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('purchase', 'person_id');
SELECT allow_whole_person('membership', 'person_id');
SELECT allow_whole_person('invoice', 'person_id');
SELECT allow_whole_person('credit_lot', 'person_id');
SELECT allow_whole_person('credit_entry', 'person_id');
SELECT allow_whole_person('booking_payment', 'person_id');
