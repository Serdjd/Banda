-- V5__primary_instrument.sql
--
-- The member's primary played instrument (S10).
--
-- `person.primary_played_instrument_type_id` is a nullable foreign key to the instrument
-- catalogue. A single nullable column on `person` is what enforces "at most one primary":
-- there is no join-table flag to keep in sync and no partial unique index to break, and the
-- plain `@ManyToMany` on `Person` keeps working untouched.
--
-- The trade-off is explicit. The column cannot state by itself that the instrument is one
-- the member actually plays, because that pair lives in `person_played_instrument_type`, so
-- the service refuses a primary the member does not play on write (400) and the guard at the
-- end of this file refuses to leave the migration in that state. Clearing to NULL stays
-- allowed: "no primary" is a legitimate answer, and NULL is the only way to say it.
--
-- This is not the legacy `main_instrument` column that migration 009 removed coming back:
-- that one was dead, unconstrained and unread. This one has a foreign key, is validated
-- against the join table and is what the profile reads.
--
-- No index on the column. It is only ever read as part of a row already fetched by primary
-- key, and PostgreSQL does not create one for a foreign key automatically — the same choice
-- V1 makes for every other reference in this schema.
--
-- Flyway runs this file once, inside one transaction, so it is not written to be re-runnable.

-- ---------------------------------------------------------------------------
-- 1. Column and foreign key
-- ---------------------------------------------------------------------------

ALTER TABLE public.person
    ADD COLUMN primary_played_instrument_type_id bigint NULL;

-- Guarded like V1/V3, not because the column can already exist — it is added one statement
-- above — but so the constraint name is stable and a re-run of the file on a database that
-- already has it fails on the ADD COLUMN instead of halfway through.
DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT * FROM (VALUES
            ('public.person', 'person_primary_played_instrument_type_fk',
             'FOREIGN KEY (primary_played_instrument_type_id) REFERENCES public.played_instrument_type(id)')
        ) AS t(tbl, name, def)
    LOOP
        IF NOT EXISTS (
            SELECT 1 FROM pg_constraint
            WHERE conname = fk.name
              AND conrelid = fk.tbl::regclass
        ) THEN
            EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I %s', fk.tbl, fk.name, fk.def);
        END IF;
    END LOOP;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Backfill
--
-- Every member who plays at least one instrument gets the lowest
-- `played_instrument_type_id` of their own instruments. Lowest id is not a ranking of
-- importance — nothing in the data ranks instruments — it is the only choice that is stable,
-- total and reproducible: the same member gets the same primary on every database, and no
-- migration run depends on row order.
--
-- A member who plays nothing is not touched, so the column stays NULL for them: there is no
-- instrument to name and inventing one would be a lie about the member.
-- ---------------------------------------------------------------------------

UPDATE public.person p
SET primary_played_instrument_type_id = (
    SELECT min(ppit.played_instrument_type_id)
    FROM public.person_played_instrument_type ppit
    WHERE ppit.person_id = p.id
)
WHERE p.primary_played_instrument_type_id IS NULL
  AND EXISTS (
      SELECT 1 FROM public.person_played_instrument_type ppit WHERE ppit.person_id = p.id
  );

-- ---------------------------------------------------------------------------
-- 3. Backfill guard
--
-- The column cannot express the pair (person, instrument), so the backfill is the one place
-- it could silently produce a primary the member does not play. These two counts are what
-- "the backfill is correct" means, and a non-zero value aborts the migration loudly instead
-- of leaving a member whose profile flags an instrument it does not list.
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    plays_without_primary bigint;
    primary_not_played bigint;
BEGIN
    SELECT count(*) INTO plays_without_primary
    FROM public.person p
    WHERE p.primary_played_instrument_type_id IS NULL
      AND EXISTS (
          SELECT 1 FROM public.person_played_instrument_type ppit WHERE ppit.person_id = p.id
      );

    SELECT count(*) INTO primary_not_played
    FROM public.person p
    WHERE p.primary_played_instrument_type_id IS NOT NULL
      AND NOT EXISTS (
          SELECT 1 FROM public.person_played_instrument_type ppit
          WHERE ppit.person_id = p.id
            AND ppit.played_instrument_type_id = p.primary_played_instrument_type_id
      );

    IF plays_without_primary > 0 OR primary_not_played > 0 THEN
        RAISE EXCEPTION
            'primary_instrument_backfill: % person(s) play an instrument but have no primary, % person(s) have a primary they do not play',
            plays_without_primary, primary_not_played
            USING ERRCODE = 'BNDA3',
                HINT = 'The backfill and the join table disagree; fix the data before re-running V5.';
    END IF;

    RAISE NOTICE 'primary_instrument_backfill: % person(s) have a primary instrument',
        (SELECT count(*) FROM public.person WHERE primary_played_instrument_type_id IS NOT NULL);
END $$;
