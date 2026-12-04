-- V2__person_ensayo.sql
--
-- Attendance hangs off `person`, not off `"user"` (S5).
--
-- `user_ensayo(id_user, id_ensayo)` becomes `person_ensayo(person_id, ensayo_id)`. The
-- member being marked is the person; the login is only how that person signs in, and a
-- row keyed by the login lies as soon as two logins share a person or a member has none.
--
-- `"user".person_id` is NULLABLE, so a `user_ensayo` row whose user has no person cannot
-- be carried over. Such rows abort the migration before anything is created or dropped:
-- dropping them would destroy attendance history silently, and the operator has to decide
-- whether to attach those users to a person or to discard their rows.
--
-- Flyway runs this file once, inside one transaction, so the file does not need to be
-- idempotent; it is written to be re-runnable during development by resetting the
-- database instead of by re-applying it.
--
-- The two guards below use custom SQLSTATE codes (BNDA1, BNDA2): they are raised with
-- RAISE EXCEPTION deliberately, so a failed run is loud and names the reason instead of
-- leaving a half-migrated schema behind.

-- ---------------------------------------------------------------------------
-- 1. Orphan guard. First statement in the file: nothing has been created or dropped yet.
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    orphan_rows bigint;
    orphan_users text;
BEGIN
    SELECT count(*), string_agg(DISTINCT ue.id_user::text, ', ')
    INTO orphan_rows, orphan_users
    FROM public.user_ensayo ue
             JOIN public."user" u ON u.id = ue.id_user
    WHERE u.person_id IS NULL;

    IF orphan_rows > 0 THEN
        RAISE EXCEPTION
            'person_ensayo_orphans: % user_ensayo row(s) belong to "user" rows with person_id IS NULL (user ids: %)',
            orphan_rows, orphan_users
            USING ERRCODE = 'BNDA1',
                HINT = 'Link those users to a person, or delete their user_ensayo rows, and re-run the migration.';
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Target table
-- ---------------------------------------------------------------------------

CREATE TABLE public.person_ensayo (
    person_id bigint NOT NULL,
    ensayo_id bigint NOT NULL,
    attendance public.attendance NOT NULL DEFAULT 'INVITED'::public.attendance,
    register_at timestamp with time zone,
    CONSTRAINT person_ensayo_pkey PRIMARY KEY (person_id, ensayo_id)
);

-- ---------------------------------------------------------------------------
-- 3. Backfill
--
-- `"user".person_id` is UNIQUE, so each source row maps to exactly one target row and the
-- conflict target can never fire. It stays in place so that a duplicated person reference
-- can never abort the migration after the target table already exists.
-- ---------------------------------------------------------------------------

INSERT INTO public.person_ensayo (person_id, ensayo_id, attendance, register_at)
SELECT u.person_id, ue.id_ensayo, ue.attendance, ue.register_at
FROM public.user_ensayo ue
         JOIN public."user" u ON u.id = ue.id_user
ON CONFLICT (person_id, ensayo_id) DO NOTHING;

-- The backfill is only correct if every source row landed. The orphan guard above makes
-- this equality expected rather than hopeful; aborting here means the data was not
-- migratable and `user_ensayo` must not be dropped.
DO $$
DECLARE
    source_rows bigint;
    target_rows bigint;
BEGIN
    SELECT count(*)
    INTO source_rows
    FROM public.user_ensayo ue
             JOIN public."user" u ON u.id = ue.id_user
    WHERE u.person_id IS NOT NULL;

    SELECT count(*) INTO target_rows FROM public.person_ensayo;

    IF target_rows <> source_rows THEN
        RAISE EXCEPTION
            'person_ensayo_backfill_mismatch: backfilled % row(s) from % source row(s)',
            target_rows, source_rows
            USING ERRCODE = 'BNDA2';
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 4. Foreign keys (same guarded pattern V1 uses)
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT * FROM (VALUES
            ('public.person_ensayo',                     'person_ensayo_person_fk',                                      'FOREIGN KEY (person_id) REFERENCES public.person(id)'),
            ('public.person_ensayo',                     'person_ensayo_ensayo_fk',                                      'FOREIGN KEY (ensayo_id) REFERENCES public.ensayo(id)')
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
-- 5. Retire the old table. Only after the backfill succeeded and was verified.
-- ---------------------------------------------------------------------------

DROP TABLE public.user_ensayo;
