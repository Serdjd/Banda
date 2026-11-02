-- Manual migration. Create and verify a full database backup before applying.
-- Apply after 002_inventory_catalogs_and_history.sql.
BEGIN;

ALTER TABLE public.person_instrument
    ALTER COLUMN assigned_by DROP NOT NULL,
    ADD COLUMN IF NOT EXISTS assigned_by_user_id BIGINT;

ALTER TABLE public.person_uniform
    ALTER COLUMN assigned_by DROP NOT NULL,
    ADD COLUMN IF NOT EXISTS assigned_by_user_id BIGINT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.person_instrument'::regclass
          AND conname = 'person_instrument_assigned_by_user_fk'
    ) THEN
        ALTER TABLE public.person_instrument
            ADD CONSTRAINT person_instrument_assigned_by_user_fk
            FOREIGN KEY (assigned_by_user_id) REFERENCES public."user" (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.person_uniform'::regclass
          AND conname = 'person_uniform_assigned_by_user_fk'
    ) THEN
        ALTER TABLE public.person_uniform
            ADD CONSTRAINT person_uniform_assigned_by_user_fk
            FOREIGN KEY (assigned_by_user_id) REFERENCES public."user" (id);
    END IF;
END
$$;

COMMIT;
