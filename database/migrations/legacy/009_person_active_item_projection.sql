-- Manual migration. Apply after 008_item_unification.sql.
--
-- Removes the redundant person item pointers. Person listings now derive their
-- instrument, uniform and active-item count from item_assignment instead.
--
-- Retired data (recorded here for manual restoration):
--   main_instrument:
--     Ana Sofía Ramírez = Clarinete
--     Diego Salazar = Redoblante
--     María José Herrera = Saxo tenor
--     Carlos Mendoza = Trompeta
--     Luis Fernando Ortega = Trombón de varas
--   jacket:
--     Ana Sofía Ramírez = Camisa blanca (size M)
--
-- Reversal:
--   ALTER TABLE person ADD COLUMN main_instrument BIGINT REFERENCES item_instrument(id);
--   ALTER TABLE person ADD COLUMN jacket BIGINT REFERENCES item_uniform(id);
--   UPDATE person AS p SET main_instrument = ii.id
--     FROM item_instrument AS ii JOIN item AS it ON it.id = ii.id
--     WHERE p.fullname = 'Ana Sofía Ramírez' AND it.name = 'Clarinete';
--   UPDATE person AS p SET main_instrument = ii.id
--     FROM item_instrument AS ii JOIN item AS it ON it.id = ii.id
--     WHERE p.fullname = 'Diego Salazar' AND it.name = 'Redoblante';
--   UPDATE person AS p SET main_instrument = ii.id
--     FROM item_instrument AS ii JOIN item AS it ON it.id = ii.id
--     WHERE p.fullname = 'María José Herrera' AND it.name = 'Saxo tenor';
--   UPDATE person AS p SET main_instrument = ii.id
--     FROM item_instrument AS ii JOIN item AS it ON it.id = ii.id
--     WHERE p.fullname = 'Carlos Mendoza' AND it.name = 'Trompeta';
--   UPDATE person AS p SET main_instrument = ii.id
--     FROM item_instrument AS ii JOIN item AS it ON it.id = ii.id
--     WHERE p.fullname = 'Luis Fernando Ortega' AND it.name = 'Trombón de varas';
--   UPDATE person AS p SET jacket = iu.id
--     FROM item_uniform AS iu JOIN item AS it ON it.id = iu.id
--     WHERE p.fullname = 'Ana Sofía Ramírez' AND it.name = 'Camisa blanca' AND iu.size = 'M';
--
-- Safety: one transaction; IF EXISTS guards make re-running a no-op.
BEGIN;
SET LOCAL search_path TO public;

ALTER TABLE person DROP CONSTRAINT IF EXISTS person_main_instrument_fk;
ALTER TABLE person DROP CONSTRAINT IF EXISTS person_jacket_fk;
-- Names used before migration 008 re-pointed the foreign keys.
ALTER TABLE person DROP CONSTRAINT IF EXISTS person_instrument__fk;
ALTER TABLE person DROP CONSTRAINT IF EXISTS person_jacket__fk;

ALTER TABLE person DROP COLUMN IF EXISTS main_instrument;
ALTER TABLE person DROP COLUMN IF EXISTS jacket;

COMMIT;
