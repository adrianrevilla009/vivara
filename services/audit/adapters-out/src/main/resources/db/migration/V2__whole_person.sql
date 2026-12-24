-- The export of a person's data (platform-privacy): what they did, and what was done to them.
-- Entries are never erased: they are the proof of who looked at what, also after somebody has gone.
-- They name people by id only, and the name behind an id goes with the account.
CREATE POLICY whole_person ON audit_entry FOR SELECT USING (
  current_setting('app.whole_person', true) = 'on'
    AND current_setting('app.person_id', true) IN (actor_id, target_id, details->>'personId', details->>'person')
);
