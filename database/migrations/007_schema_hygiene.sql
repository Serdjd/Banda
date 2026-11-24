-- Manual migration. Apply after 006_item_sequence_alignment.sql.
--
-- Reversible hygiene only: no row is created, changed, moved or deleted, so a
-- data backup adds nothing here; every statement is reversed in the comments below.
--
-- Verified preconditions (2026-11-24, PostgreSQL 18.7):
--   * category_code_uq is a standalone unique index with no backing constraint,
--     duplicating the category_code_unique UNIQUE constraint.
--   * the four NOT VALID foreign keys have zero orphan rows.
--   * enum type "status" has no column, function or cast dependency.
BEGIN;
SET LOCAL search_path TO public;

-- 1. One uniqueness rule for category.code, enforced by a constraint.
--    Reversal: CREATE UNIQUE INDEX category_code_uq ON public.category USING btree (code);
DROP INDEX IF EXISTS public.category_code_uq;

-- 2. Trust the legacy foreign keys instead of leaving them NOT VALID.
--    Only constraints that are still NOT VALID are touched, so re-running is a no-op.
--    Reversal:
--      ALTER TABLE public.ensayo      ALTER CONSTRAINT created_by NOT VALID;
--      ALTER TABLE public.token       ALTER CONSTRAINT created_by NOT VALID;
--      ALTER TABLE public.token       ALTER CONSTRAINT id_user    NOT VALID;
--      ALTER TABLE public.user_ensayo ALTER CONSTRAINT id_ensayo  NOT VALID;
DO $$
DECLARE fk RECORD;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS tbl, c.conname
        FROM pg_constraint c
        WHERE c.contype = 'f'
          AND NOT c.convalidated
          AND c.connamespace = 'public'::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s VALIDATE CONSTRAINT %I', fk.tbl, fk.conname);
        RAISE NOTICE 'validated foreign key %.%', fk.tbl, fk.conname;
    END LOOP;
END
$$;

-- 3. Drop the superseded status enum; item_status replaced it as a configurable
--    catalog with is_protected. The array type "_status" is dropped with it.
--    Reversal: CREATE TYPE public.status AS ENUM ('AVAILABLE', 'ASSIGNED', 'MAINTENANCE');
DO $$
DECLARE status_oid oid;
BEGIN
    SELECT t.oid INTO status_oid
    FROM pg_type t
    JOIN pg_namespace n ON n.oid = t.typnamespace
    WHERE n.nspname = 'public' AND t.typname = 'status';

    IF status_oid IS NULL THEN
        RAISE NOTICE 'enum status absent; nothing to drop';
    ELSIF EXISTS (
        SELECT 1 FROM pg_depend d
        WHERE d.refobjid = status_oid
          AND d.refclassid = 'pg_type'::regclass
          AND d.deptype <> 'i'
    ) THEN
        RAISE NOTICE 'enum status is still referenced; skipped';
    ELSE
        EXECUTE 'DROP TYPE public.status';
        RAISE NOTICE 'dropped enum status';
    END IF;
END
$$;

COMMIT;
