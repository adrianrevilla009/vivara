-- The export and the erasure of a person's data (platform-privacy).
SELECT allow_whole_person('booking', 'person_id');
SELECT allow_whole_person('member', 'person_id');
SELECT allow_whole_person('weekly_class', 'instructor_id');
SELECT allow_whole_person('session', 'instructor_id');
-- The export says which class was booked.
CREATE POLICY whole_timetable ON session FOR SELECT USING (current_setting('app.whole_person', true) = 'on');
