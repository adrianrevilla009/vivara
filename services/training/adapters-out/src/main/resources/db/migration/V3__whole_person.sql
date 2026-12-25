-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('assignment', 'person_id');
SELECT allow_whole_person('workout', 'person_id');
SELECT allow_whole_person('work_set', 'person_id');
SELECT allow_whole_person('result', 'person_id');
SELECT allow_whole_person('visibility', 'person_id');
SELECT allow_whole_person('figure', 'person_id');
SELECT allow_whole_person('health_consent', 'person_id');
SELECT allow_whole_person('member', 'person_id');
