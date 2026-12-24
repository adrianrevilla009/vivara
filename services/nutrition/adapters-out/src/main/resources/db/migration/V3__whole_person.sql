-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('diary_day', 'person_id');
SELECT allow_whole_person('diary_entry', 'person_id');
SELECT allow_whole_person('target', 'person_id');
SELECT allow_whole_person('recipe', 'author_id');
SELECT allow_whole_person('health_consent', 'person_id');
