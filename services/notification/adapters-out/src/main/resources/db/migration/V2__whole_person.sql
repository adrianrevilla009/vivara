-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('contact', 'person_id');
SELECT allow_whole_person('subscription', 'person_id');
SELECT allow_whole_person('member', 'person_id');
SELECT allow_whole_person('message', 'person_id');
