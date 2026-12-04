-- Manual migration. Create and verify a full database backup before applying.
-- Apply after 001_invitation_group_binding.sql and 002_inventory_catalogs_and_history.sql.
BEGIN;

ALTER TABLE public."group"
    ADD COLUMN IF NOT EXISTS leader_user_id BIGINT;

CREATE UNIQUE INDEX IF NOT EXISTS group_leader_user_uq
    ON public."group" (leader_user_id)
    WHERE leader_user_id IS NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public."group"'::regclass
          AND conname = 'group_leader_user_fk'
    ) THEN
        ALTER TABLE public."group"
            ADD CONSTRAINT group_leader_user_fk
            FOREIGN KEY (leader_user_id) REFERENCES public."user" (id);
    END IF;
END
$$;

COMMIT;
