-- V7__member_response.sql
--
-- The answer and the mark are two facts, so they are two columns (S8, S9).
--
-- `person_ensayo.attendance` held `INVITED | CONFIRMED | DENIED | ATTENDED | MISSES` in one
-- column written by two different actors: the member answered `CONFIRMED`/`DENIED` through
-- `PUT /rehearsals/{id}/response`, and the leader recorded `ATTENDED`/`MISSES` through
-- `PUT /rehearsals/{id}/attendance`. With one column the leader's mark erased the answer — the
-- fact that somebody had said they would come — and could not be counted separately. The owner
-- asked for both, verbatim: «Para tener un control de lo que dijo que iba a hacer y lo que
-- terminó haciendo.»
--
-- What the file does, in order:
--
--   1. Creates `member_response` and `attendance_mark`, each guarded by `duplicate_object` so
--      the file is re-runnable, the same way V1 creates its enum types.
--   2. Renames the old column to `attendance_legacy` and drops its NOT NULL. It is **kept** and
--      never dropped: the rows it holds are the only evidence of what the old schema said, and
--      dropping them is not this migration's decision to make. The old `public.attendance` type
--      stays too, because the legacy column is still of that type.
--   3. Adds `response` and `attendance` with the defaults a fresh convocation carries, so the
--      columns are NOT NULL from the moment they exist.
--   4. Backfills every existing row from the one column that still knows:
--
--        CONFIRMED -> response = CONFIRMED, attendance = PENDING
--        DENIED    -> response = DENIED,    attendance = PENDING
--        ATTENDED  -> response = INVITED,   attendance = ATTENDED
--        MISSES    -> response = INVITED,   attendance = MISSES
--        (anything else, INVITED included) keeps the defaults INVITED + PENDING
--
--      The marked rows cannot recover their answer: the old column stored one value, and
--      writing a mark overwrote whatever the member had answered. `INVITED` means "no answer
--      recorded", which is the truth for them; fabricating `CONFIRMED` would invent a promise
--      nobody made. `CONFIRMED` and `DENIED` were answers, so they become the answer and leave
--      the mark at `PENDING` — nobody has recorded whether those members turned up.
--
-- Flyway runs this file once, inside one transaction, so it is not written to be re-runnable;
-- the guards it does carry are for the enum types (V1's pattern) and for the columns added, so
-- a re-run against an already-migrated schema cannot fail on the first statement.

-- ---------------------------------------------------------------------------
-- 1. Enum types, guarded like V1's
-- ---------------------------------------------------------------------------

DO $$ BEGIN
    CREATE TYPE public.member_response AS ENUM ('INVITED', 'CONFIRMED', 'DENIED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
    CREATE TYPE public.attendance_mark AS ENUM ('PENDING', 'ATTENDED', 'MISSES');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

-- ---------------------------------------------------------------------------
-- 2. The old column stops being the answer and the mark
--
-- Renamed, not dropped, and made nullable: nothing writes it any more, and a row inserted by
-- the application has no legacy value at all.
-- ---------------------------------------------------------------------------

ALTER TABLE public.person_ensayo RENAME COLUMN attendance TO attendance_legacy;

ALTER TABLE public.person_ensayo ALTER COLUMN attendance_legacy DROP NOT NULL;

-- ---------------------------------------------------------------------------
-- 3. The two facts, with the defaults a new convocation carries
-- ---------------------------------------------------------------------------

ALTER TABLE public.person_ensayo
    ADD COLUMN IF NOT EXISTS response public.member_response NOT NULL DEFAULT 'INVITED'::public.member_response;

ALTER TABLE public.person_ensayo
    ADD COLUMN IF NOT EXISTS attendance public.attendance_mark NOT NULL DEFAULT 'PENDING'::public.attendance_mark;

-- ---------------------------------------------------------------------------
-- 4. Backfill, only where the legacy column records something better than the defaults
--
-- Written as explicit statements instead of one CASE so each mapping is greppable and the
-- rows it touches are separable; the defaults already hold everywhere else.
-- ---------------------------------------------------------------------------

UPDATE public.person_ensayo
SET response = 'CONFIRMED'::public.member_response
WHERE attendance_legacy = 'CONFIRMED'::public.attendance;

UPDATE public.person_ensayo
SET response = 'DENIED'::public.member_response
WHERE attendance_legacy = 'DENIED'::public.attendance;

UPDATE public.person_ensayo
SET attendance = 'ATTENDED'::public.attendance_mark
WHERE attendance_legacy = 'ATTENDED'::public.attendance;

UPDATE public.person_ensayo
SET attendance = 'MISSES'::public.attendance_mark
WHERE attendance_legacy = 'MISSES'::public.attendance;

-- ---------------------------------------------------------------------------
-- 5. The backfill is only correct if every row landed in one of the five pairs
--
-- The check counts rows whose legacy value is not one the mapping above handles; a row it
-- cannot explain means the schema knew a value this file does not, and guessing is worse than
-- stopping. SQLSTATE BNDA5 continues the V1/V2/V5 guard series.
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    unexplained bigint;
    values_seen text;
BEGIN
    SELECT count(*), string_agg(DISTINCT attendance_legacy::text, ', ')
    INTO unexplained, values_seen
    FROM public.person_ensayo
    WHERE attendance_legacy IS NOT NULL
      AND attendance_legacy::text NOT IN ('INVITED', 'CONFIRMED', 'DENIED', 'ATTENDED', 'MISSES');

    IF unexplained > 0 THEN
        RAISE EXCEPTION
            'person_ensayo_response_backfill_unexplained: % row(s) carry a legacy value this migration does not map (%)',
            unexplained, values_seen
            USING ERRCODE = 'BNDA5',
                HINT = 'Add the mapping to the backfill and re-run against a copy, or correct those rows; the old column was left in place, so nothing is lost yet.';
    END IF;
END $$;
