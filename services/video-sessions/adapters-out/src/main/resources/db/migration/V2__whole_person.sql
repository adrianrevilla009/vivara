-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('offer', 'professional');
SELECT allow_whole_person('appointment', 'professional');
SELECT allow_whole_person('appointment', 'client');
SELECT allow_whole_person('attendance', 'person_id');
SELECT allow_whole_person('answers', 'professional');
SELECT allow_whole_person('answers', 'client');
SELECT allow_whole_person('private_note', 'professional');
SELECT allow_whole_person('summary', 'professional');
SELECT allow_whole_person('summary', 'client');
SELECT allow_whole_person('health_consent', 'person_id');
SELECT allow_whole_person('member', 'person_id');
