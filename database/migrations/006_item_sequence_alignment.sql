-- Manual migration. Create and verify a full database backup before applying.
-- Apply after 002_inventory_catalogs_and_history.sql.
--
-- The Item entity declares @SequenceGenerator(name = "item_seq", sequenceName = "item_seq")
-- with TABLE_PER_CLASS inheritance, so both instrument and uniform rely on one shared
-- identifier sequence named item_seq. The deployed database exposes that same shared
-- sequence as item_id_seq, which made schema validation fail with
-- "missing sequence [item_seq]" at startup.
--
-- Renaming keeps a single generator for both tables and preserves the stored column
-- defaults, which PostgreSQL rebinds to the sequence by identity during the rename.
BEGIN;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind = 'S' AND c.relname = 'item_id_seq'
    ) AND NOT EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind = 'S' AND c.relname = 'item_seq'
    ) THEN
        ALTER SEQUENCE public.item_id_seq RENAME TO item_seq;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relkind = 'S' AND c.relname = 'item_seq'
    ) THEN
        CREATE SEQUENCE public.item_seq;
    END IF;
END
$$;

-- Keep the shared sequence ahead of any identifier already stored in either subtype table.
SELECT setval(
    'public.item_seq',
    GREATEST(
        COALESCE((SELECT MAX(id) FROM public.instrument), 0),
        COALESCE((SELECT MAX(id) FROM public.uniform), 0)
    ) + 1,
    FALSE
);

COMMIT;
