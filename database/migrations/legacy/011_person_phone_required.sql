-- Manual migration. Apply after 010_retire_legacy_tables.sql.
--
-- Requires every existing person to have a non-blank phone before enforcing the
-- same invariant for new rows. The transaction rolls back if any row is invalid.
--
-- Reversal:
--   ALTER TABLE public.person DROP CONSTRAINT IF EXISTS person_phone_not_blank;
--   ALTER TABLE public.person ALTER COLUMN phone DROP NOT NULL;
BEGIN;
SET LOCAL search_path TO public;

DO $$
DECLARE invalid_phone_count bigint;
BEGIN
    SELECT count(*) INTO invalid_phone_count
    FROM public.person
    WHERE phone IS NULL OR btrim(phone) = '';

    IF invalid_phone_count > 0 THEN
        RAISE EXCEPTION 'person.phone requires a value: % row(s) have a null or blank phone', invalid_phone_count;
    END IF;
END
$$;

ALTER TABLE public.person
    ALTER COLUMN phone SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.person'::regclass
          AND conname = 'person_phone_not_blank'
    ) THEN
        ALTER TABLE public.person
            ADD CONSTRAINT person_phone_not_blank CHECK (btrim(phone) <> '');
    END IF;
END
$$;

COMMIT;
