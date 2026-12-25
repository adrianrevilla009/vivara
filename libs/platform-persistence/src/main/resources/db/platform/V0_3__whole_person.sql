-- Lets TenantTransaction.executeAsWholePerson see, change and remove a person's rows in every
-- tenant, for the export and the erasure of their data. Migrations call it for each column that
-- names a person. Rows that name nobody are visible too, because that is what an erasure leaves
-- where others still need the row: statements have to ask for the person themselves.
CREATE FUNCTION allow_whole_person(name text, person_column text) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
  nobody CONSTANT text := '00000000-0000-0000-0000-000000000000';
BEGIN
  EXECUTE format(
    'CREATE POLICY %I ON %I USING (current_setting(''app.whole_person'', true) = ''on'' '
      'AND coalesce(%I, %L::uuid) IN (%L::uuid, nullif(current_setting(''app.person_id'', true), '''')::uuid))',
    'whole_' || person_column, name, person_column, nobody, nobody);
END $$;
