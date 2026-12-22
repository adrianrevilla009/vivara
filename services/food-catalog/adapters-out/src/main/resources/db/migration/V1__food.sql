CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- unaccent() depends on a dictionary that could change, so PostgreSQL does not
-- call it immutable. Ours never changes; naming it makes the index possible.
CREATE FUNCTION plain(value text) RETURNS text LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS
$$ SELECT lower(public.unaccent('public.unaccent'::regdictionary, value)) $$;

-- Stems in both languages plus the words as they are, for the beginning of a word.
CREATE FUNCTION food_words(value text) RETURNS tsvector LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
$$ SELECT to_tsvector('pg_catalog.simple', value) || to_tsvector('pg_catalog.spanish', value)
       || to_tsvector('pg_catalog.english', value) $$;

-- Every word has to be there in some form; the last one may be unfinished.
-- Words that say nothing in either language ("de", "with") are left out.
CREATE FUNCTION food_query(words text[]) RETURNS tsquery LANGUAGE plpgsql IMMUTABLE PARALLEL SAFE AS $$
DECLARE
  result tsquery; -- stays null, which matches nothing, when no word says anything
  word text;
  part tsquery;
BEGIN
  FOR i IN 1 .. cardinality(words) LOOP
    word := words[i];
    CONTINUE WHEN numnode(plainto_tsquery('pg_catalog.spanish', word)) = 0
               OR numnode(plainto_tsquery('pg_catalog.english', word)) = 0;
    part := plainto_tsquery('pg_catalog.simple', word) || plainto_tsquery('pg_catalog.spanish', word)
         || plainto_tsquery('pg_catalog.english', word);
    IF i = cardinality(words) AND length(word) >= 3 THEN
      part := part || to_tsquery('pg_catalog.simple', quote_literal(word) || ':*');
    END IF;
    result := coalesce(result && part, part);
  END LOOP;
  RETURN result;
END $$;

-- Foods for everybody. The policies let all read and only the platform write. The
-- one for reading is a plain "true" on purpose: PostgreSQL does not use a search
-- index below a policy that has to look at the row first.
CREATE TABLE global_food (
  id          uuid        PRIMARY KEY,
  tenant_id   uuid        NOT NULL,
  source      text        NOT NULL,
  source_id   text        NOT NULL,
  name        text        NOT NULL,
  other_name  text,
  brand       text,
  barcode     char(14),
  basis       text        NOT NULL,
  nutrition   jsonb       NOT NULL,
  servings    jsonb       NOT NULL,
  loaded_at   timestamptz NOT NULL,
  name_key    text        GENERATED ALWAYS AS (plain(name)) STORED,
  names_key   text        GENERATED ALWAYS AS (plain(name || ' ' || coalesce(other_name, ''))) STORED,
  words       tsvector    GENERATED ALWAYS AS (
    food_words(plain(name || ' ' || coalesce(other_name, '') || ' ' || coalesce(brand, '')))) STORED,
  UNIQUE (source, source_id)
);
CREATE INDEX global_food_words ON global_food USING gin (words);
CREATE INDEX global_food_typing ON global_food USING gin (names_key gin_trgm_ops);
CREATE INDEX global_food_name ON global_food (name_key text_pattern_ops);
CREATE INDEX global_food_barcode ON global_food (barcode) WHERE barcode IS NOT NULL;

ALTER TABLE global_food ENABLE ROW LEVEL SECURITY;
ALTER TABLE global_food FORCE ROW LEVEL SECURITY;
CREATE POLICY read ON global_food FOR SELECT USING (true);
CREATE POLICY add ON global_food FOR INSERT
  WITH CHECK (tenant_id = '00000000-0000-0000-0000-000000000000'
    AND current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000');
CREATE POLICY change ON global_food FOR UPDATE
  USING (current_setting('app.tenant_id', true) = '00000000-0000-0000-0000-000000000000')
  WITH CHECK (tenant_id = '00000000-0000-0000-0000-000000000000');

-- Foods of a person, or of their tenant when shared.
CREATE TABLE own_food (
  id          uuid        PRIMARY KEY,
  tenant_id   uuid        NOT NULL,
  author_id   uuid        NOT NULL,
  shared      boolean     NOT NULL,
  name        text        NOT NULL,
  other_name  text,
  brand       text,
  barcode     char(14),
  basis       text        NOT NULL,
  nutrition   jsonb       NOT NULL,
  servings    jsonb       NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  name_key    text        GENERATED ALWAYS AS (plain(name)) STORED,
  names_key   text        GENERATED ALWAYS AS (plain(name || ' ' || coalesce(other_name, ''))) STORED,
  words       tsvector    GENERATED ALWAYS AS (
    food_words(plain(name || ' ' || coalesce(other_name, '') || ' ' || coalesce(brand, '')))) STORED
);
CREATE INDEX own_food_owner ON own_food (tenant_id, author_id);

ALTER TABLE own_food ENABLE ROW LEVEL SECURITY;
ALTER TABLE own_food FORCE ROW LEVEL SECURITY;
CREATE POLICY owner ON own_food
  USING (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
    AND (shared OR author_id = nullif(current_setting('app.person_id', true), '')::uuid));
