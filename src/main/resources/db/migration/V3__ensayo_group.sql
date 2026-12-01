-- V3__ensayo_group.sql
--
-- Convocation is by section (S6).
--
-- `ensayo_group(ensayo_id, group_id)` records which sections a rehearsal was convoked over.
-- Creating a rehearsal inserts one `person_ensayo` row in INVITED for every person of the
-- chosen sections; this table records the choice itself, so the convocation can be read back
-- instead of guessed from the invited people.
--
-- `person` has no `active` column, so the fan-out has no such filter: the sections the caller
-- chose are the only criterion.
--
-- No backfill. The rehearsals that predate this table were convoked by naming people, and the
-- sections they covered were never recorded. Deriving a section from `person_ensayo` would
-- report as a decision what is only an inference, so a pre-existing rehearsal keeps an empty
-- convocation and its attendance rows untouched. That is the truth: the information never
-- existed, and inventing it would make this table lie about history.
--
-- Flyway runs this file once, inside one transaction, so it is not written to be re-runnable.
-- The foreign keys use the same guarded pattern as V1/V2, because `group` is a reserved word
-- in SQL and every reference to it has to quote it, not because anything already exists.

CREATE TABLE public.ensayo_group (
    ensayo_id bigint NOT NULL,
    group_id bigint NOT NULL,
    CONSTRAINT ensayo_group_pkey PRIMARY KEY (ensayo_id, group_id)
);

-- ---------------------------------------------------------------------------
-- Foreign keys
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT * FROM (VALUES
            ('public.ensayo_group',                      'ensayo_group_ensayo_fk',                                       'FOREIGN KEY (ensayo_id) REFERENCES public.ensayo(id)'),
            ('public.ensayo_group',                      'ensayo_group_group_fk',                                        'FOREIGN KEY (group_id) REFERENCES public."group"(id)')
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
