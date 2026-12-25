-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('analysis', 'person_id');
SELECT allow_whole_person('job', 'person_id');
SELECT allow_whole_person('photo', 'person_id');
SELECT allow_whole_person('usage_day', 'person_id');
SELECT allow_whole_person('health_consent', 'person_id');
