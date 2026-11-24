-- Manual migration. Apply after 009_person_active_item_projection.sql.
--
-- Retires the six tables migration 008 renamed to legacy_* once the application
-- runs against the new schema. The inventory API has run green against it, so the
-- previous layout is no longer a rollback path worth keeping in place.
--
-- Preconditions verified before writing this file: the legacy tables have no
-- inbound foreign keys left (009 dropped the last two, from person), and a logical
-- backup of all 29 rows across the six tables was generated and restore-verified.
--
-- Irreversible. Reversal requires restoring from the logical backup.
BEGIN;
SET LOCAL search_path TO public;

-- The retired tables were created with BIGSERIAL-style defaults, so PostgreSQL
-- marks item_seq and serial_code_seq as owned by columns of legacy_instrument.
-- Both sequences are still the identity source for item.id and item.serial_code,
-- so the ownership must be detached first; otherwise dropping the legacy table
-- drops the sequence and breaks the live table.
ALTER SEQUENCE IF EXISTS item_seq OWNED BY NONE;
ALTER SEQUENCE IF EXISTS serial_code_seq OWNED BY NONE;

-- Children first: tags and assignments reference the item tables.
DROP TABLE IF EXISTS legacy_instrument_tag;
DROP TABLE IF EXISTS legacy_uniform_tag;
DROP TABLE IF EXISTS legacy_person_instrument;
DROP TABLE IF EXISTS legacy_person_uniform;
DROP TABLE IF EXISTS legacy_instrument;
DROP TABLE IF EXISTS legacy_uniform;

-- Fail loudly instead of leaving the live table without its default.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                   WHERE n.nspname = 'public' AND c.relkind = 'S' AND c.relname = 'item_seq') THEN
        RAISE EXCEPTION 'item_seq disappeared while retiring the legacy tables';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                   WHERE n.nspname = 'public' AND c.relkind = 'S' AND c.relname = 'serial_code_seq') THEN
        RAISE EXCEPTION 'serial_code_seq disappeared while retiring the legacy tables';
    END IF;
END
$$;

COMMIT;
