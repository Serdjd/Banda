-- Sample data for local/dev testing of the inventory API.
-- Idempotent: safe to re-run. Rows are matched by natural keys and left untouched when present.
-- Apply with: java -cp <postgres-jdbc.jar> database/seeds/run/SeedRunner.java (see database/seeds/README.md)

BEGIN;
SET LOCAL search_path TO public;

-- ---------------------------------------------------------------- sections
INSERT INTO "group" (name)
SELECT v.name
FROM (VALUES
  ('Maderas'), ('Metales'), ('Percusión'), ('Color Guard')
) AS v(name)
WHERE NOT EXISTS (SELECT 1 FROM "group" g WHERE g.name = v.name);

-- -------------------------------------------------------------- categories
INSERT INTO category (code, name, type)
SELECT v.code, v.name, v.type::item_category_type
FROM (VALUES
  ('MAD',     'Maderas',   'INSTRUMENT'),
  ('MET',     'Metales',   'INSTRUMENT'),
  ('PER',     'Percusión', 'INSTRUMENT'),
  ('UNI-CAM', 'Camisa',    'UNIFORM'),
  ('UNI-PAN', 'Pantalón',  'UNIFORM'),
  ('UNI-CHA', 'Chaqueta',  'UNIFORM'),
  ('UNI-ZAP', 'Zapatos',   'UNIFORM')
) AS v(code, name, type)
WHERE NOT EXISTS (SELECT 1 FROM category c WHERE c.code = v.code);

-- --------------------------------------------------------------- locations
INSERT INTO location (id, name)
SELECT nextval('location_id_seq'), v.name
FROM (VALUES
  ('Bodega principal'), ('Bodega secundaria'), ('Armario maderas'),
  ('Armario metales'), ('Bodega uniformes')
) AS v(name)
WHERE NOT EXISTS (SELECT 1 FROM location l WHERE l.name = v.name);

-- -------------------------------------------------------------------- tags
INSERT INTO tag (id, name)
SELECT nextval('tag_id_seq'), v.name
FROM (VALUES
  ('Nuevo'), ('En reparación'), ('Donado'), ('Préstamo'), ('Frágil'), ('Federado')
) AS v(name)
WHERE NOT EXISTS (SELECT 1 FROM tag t WHERE t.name = v.name);

-- ------------------------------------------------- played instrument types
INSERT INTO played_instrument_type (id, name)
SELECT nextval('played_instrument_type_id_seq'), v.name
FROM (VALUES
  ('requinto'), ('clarinete'), ('flauta'), ('saxo alto'), ('saxo tenor'),
  ('saxofón barítono'), ('trompeta'), ('trombón de varas'), ('tuba'), ('percusión')
) AS v(name)
WHERE NOT EXISTS (SELECT 1 FROM played_instrument_type p WHERE p.name = v.name);

-- ------------------------------------------------------------- instruments
-- Base rows and subtype rows share an id. Brand is part of the natural key,
-- which keeps the two Clarinete items distinct; serial_code uses its default.
DO $$
DECLARE
  v RECORD;
  new_item_id BIGINT;
BEGIN
  FOR v IN
    SELECT x.name, x.brand, c.id AS category_id, s.id AS status_id, l.id AS location_id
    FROM (VALUES
      ('Clarinete',           'MAD', 'Buffet Crampon E11',  'Armario maderas'),
      ('Clarinete',           'MAD', 'Selmer Prologue',     'Armario maderas'),
      ('Saxo alto',           'MAD', 'Yamaha YAS-280',      'Armario maderas'),
      ('Saxo tenor',          'MAD', 'Yamaha YTS-280',      'Armario maderas'),
      ('Requinto',            'MAD', 'Buffet Crampon',      'Armario maderas'),
      ('Trompeta',            'MET', 'Bach TR300H2',        'Armario metales'),
      ('Trombón de varas',    'MET', 'Yamaha YSL-354',      'Armario metales'),
      ('Tuba',                'MET', 'Miraphone 186',       'Armario metales'),
      ('Bombardino',          'MET', 'Yamaha YEP-321',      'Armario metales'),
      ('Redoblante',          'PER', 'Pearl Championship',  'Bodega principal'),
      ('Bombo',               'PER', 'Ludwig',              'Bodega principal'),
      ('Lira',                'PER', 'Yamaha YGL-411',      'Bodega principal')
    ) AS x(name, cat_code, brand, loc_name)
    JOIN category c ON c.code = x.cat_code
    JOIN item_status s ON s.name = 'AVAILABLE'
    LEFT JOIN location l ON l.name = x.loc_name
  LOOP
    IF EXISTS (
      SELECT 1
      FROM item i
      JOIN item_instrument ii ON ii.id = i.id
      WHERE i.name = v.name AND ii.brand = v.brand AND i.category_id = v.category_id
    ) THEN
      CONTINUE;
    END IF;

    INSERT INTO item (id, name, category_id, status_id, location_id)
    VALUES (nextval('item_seq'), v.name, v.category_id, v.status_id, v.location_id)
    RETURNING id INTO new_item_id;

    INSERT INTO item_instrument (id, brand)
    VALUES (new_item_id, v.brand);
  END LOOP;
END
$$;

-- ---------------------------------------------------------------- uniforms
-- Size is part of the uniform natural key and lives only in item_uniform.
DO $$
DECLARE
  v RECORD;
  new_item_id BIGINT;
BEGIN
  FOR v IN
    SELECT x.name, x.size, c.id AS category_id, s.id AS status_id, l.id AS location_id
    FROM (VALUES
      ('Camisa blanca',   'M',  'UNI-CAM', 'Bodega uniformes'),
      ('Camisa blanca',   'L',  'UNI-CAM', 'Bodega uniformes'),
      ('Camisa blanca',   'XL', 'UNI-CAM', 'Bodega uniformes'),
      ('Pantalón negro',  'M',  'UNI-PAN', 'Bodega uniformes'),
      ('Chaqueta azul',   'L',  'UNI-CHA', 'Bodega uniformes'),
      ('Chaqueta azul',   'XL', 'UNI-CHA', 'Bodega uniformes')
    ) AS x(name, size, cat_code, loc_name)
    JOIN category c ON c.code = x.cat_code
    JOIN item_status s ON s.name = 'AVAILABLE'
    LEFT JOIN location l ON l.name = x.loc_name
  LOOP
    IF EXISTS (
      SELECT 1
      FROM item i
      JOIN item_uniform iu ON iu.id = i.id
      WHERE i.name = v.name AND iu.size = v.size AND i.category_id = v.category_id
    ) THEN
      CONTINUE;
    END IF;

    INSERT INTO item (id, name, category_id, status_id, location_id)
    VALUES (nextval('item_seq'), v.name, v.category_id, v.status_id, v.location_id)
    RETURNING id INTO new_item_id;

    INSERT INTO item_uniform (id, size)
    VALUES (new_item_id, v.size);
  END LOOP;
END
$$;

-- ----------------------------------------------------------------- persons
INSERT INTO person (fullname, phone, federated, group_id)
SELECT v.fullname, v.phone, v.federated, g.id
FROM (VALUES
  ('Ana Sofía Ramírez',  '5512345678', false, 'Maderas'),
  ('María José Herrera', '5512345679', true,  'Maderas'),
  ('Luis Fernando Ortega','5512345680', false, 'Metales'),
  ('Carlos Mendoza',     '5512345681', false, 'Metales'),
  ('Jorge Iván Peña',    '5512345682', true,  'Metales'),
  ('Diego Salazar',      '5512345683', false, 'Percusión'),
  ('Valeria Núñez',      '5512345684', false, 'Color Guard'),
  ('Camila Restrepo',    '5512345685', false, 'Color Guard')
) AS v(fullname, phone, federated, grp)
JOIN "group" g ON g.name = v.grp
WHERE NOT EXISTS (SELECT 1 FROM person p WHERE p.fullname = v.fullname);

-- ------------------------------------- played instrument types per person
INSERT INTO person_played_instrument_type (person_id, played_instrument_type_id)
SELECT p.id, t.id
FROM (VALUES
  ('Ana Sofía Ramírez',   'requinto'),
  ('Ana Sofía Ramírez',   'clarinete'),
  ('María José Herrera',  'saxo tenor'),
  ('María José Herrera',  'flauta'),
  ('Luis Fernando Ortega','trombón de varas'),
  ('Luis Fernando Ortega','tuba'),
  ('Carlos Mendoza',      'trompeta'),
  ('Carlos Mendoza',      'saxo alto'),
  ('Jorge Iván Peña',     'tuba'),
  ('Diego Salazar',       'percusión'),
  ('Valeria Núñez',       'flauta'),
  ('Camila Restrepo',     'clarinete')
) AS v(fullname, type_name)
JOIN person p ON p.fullname = v.fullname
JOIN played_instrument_type t ON t.name = v.type_name
WHERE NOT EXISTS (
  SELECT 1 FROM person_played_instrument_type x
  WHERE x.person_id = p.id AND x.played_instrument_type_id = t.id
);

-- --------------------------------------------------- shared tag assignments
INSERT INTO item_tag (item_id, tag_id)
SELECT i.id, t.id
FROM (VALUES
  ('Clarinete', 'Buffet Crampon E11', 'Nuevo'),
  ('Bombo',     'Ludwig',             'En reparación'),
  ('Tuba',      'Miraphone 186',      'Donado')
) AS v(iname, brand, tag_name)
JOIN item_instrument ii ON ii.brand = v.brand
JOIN item i ON i.id = ii.id AND i.name = v.iname
JOIN tag t ON t.name = v.tag_name
WHERE NOT EXISTS (SELECT 1 FROM item_tag x WHERE x.item_id = i.id AND x.tag_id = t.id);

INSERT INTO item_tag (item_id, tag_id)
SELECT i.id, t.id
FROM (VALUES
  ('Chaqueta azul', 'L',  'Donado'),
  ('Camisa blanca', 'XL', 'Nuevo')
) AS v(uname, size, tag_name)
JOIN item_uniform iu ON iu.size = v.size
JOIN item i ON i.id = iu.id AND i.name = v.uname
JOIN tag t ON t.name = v.tag_name
WHERE NOT EXISTS (SELECT 1 FROM item_tag x WHERE x.item_id = i.id AND x.tag_id = t.id);

INSERT INTO person_tag (person_id, tag_id)
SELECT p.id, t.id
FROM (VALUES
  ('Valeria Núñez', 'Nuevo'),
  ('Diego Salazar', 'Préstamo'),
  ('Jorge Iván Peña', 'Federado')
) AS v(fullname, tag_name)
JOIN person p ON p.fullname = v.fullname
JOIN tag t ON t.name = v.tag_name
WHERE NOT EXISTS (SELECT 1 FROM person_tag x WHERE x.person_id = p.id AND x.tag_id = t.id);

-- ------------------------------------------------ active instrument loans
INSERT INTO item_assignment (item_id, person_id, assigned_at, assigned_by_user_id)
SELECT i.id, p.id, now() - make_interval(days => v.days_ago),
       (SELECT id FROM "user" WHERE role = 'ADMIN' ORDER BY id LIMIT 1)
FROM (VALUES
  ('Ana Sofía Ramírez',   'Clarinete',        'Buffet Crampon E11', 21),
  ('Luis Fernando Ortega','Trombón de varas', 'Yamaha YSL-354',     35),
  ('Diego Salazar',       'Redoblante',       'Pearl Championship', 14)
) AS v(fullname, iname, brand, days_ago)
JOIN person p ON p.fullname = v.fullname
JOIN item_instrument ii ON ii.brand = v.brand
JOIN item i ON i.id = ii.id AND i.name = v.iname
WHERE NOT EXISTS (
  SELECT 1 FROM item_assignment ia WHERE ia.item_id = i.id AND ia.returned_at IS NULL
);

-- closed loan cycle (returned), to exercise repeatable assignment cycles
INSERT INTO item_assignment (item_id, person_id, assigned_at, returned_at, assigned_by_user_id)
SELECT i.id, p.id, now() - interval '60 days', now() - interval '5 days',
       (SELECT id FROM "user" WHERE role = 'ADMIN' ORDER BY id LIMIT 1)
FROM person p
JOIN item_instrument ii ON ii.brand = 'Yamaha YTS-280'
JOIN item i ON i.id = ii.id AND i.name = 'Saxo tenor'
WHERE p.fullname = 'María José Herrera'
  AND NOT EXISTS (
    SELECT 1 FROM item_assignment ia WHERE ia.item_id = i.id AND ia.person_id = p.id
  );

-- --------------------------------------------------- active uniform loans
INSERT INTO item_assignment (item_id, person_id, assigned_at, assigned_by_user_id)
SELECT i.id, p.id, now() - make_interval(days => v.days_ago),
       (SELECT id FROM "user" WHERE role = 'ADMIN' ORDER BY id LIMIT 1)
FROM (VALUES
  ('Ana Sofía Ramírez',   'Camisa blanca', 'M', 21),
  ('Camila Restrepo',     'Chaqueta azul', 'XL', 9)
) AS v(fullname, uname, size, days_ago)
JOIN person p ON p.fullname = v.fullname
JOIN item_uniform iu ON iu.size = v.size
JOIN item i ON i.id = iu.id AND i.name = v.uname
WHERE NOT EXISTS (
  SELECT 1 FROM item_assignment ia WHERE ia.item_id = i.id AND ia.returned_at IS NULL
);

-- ------------------------------------------------------ derived item status
UPDATE item i
SET status_id = (SELECT id FROM item_status WHERE name = 'ASSIGNED')
WHERE EXISTS (SELECT 1 FROM item_assignment ia WHERE ia.item_id = i.id AND ia.returned_at IS NULL)
  AND i.status_id <> (SELECT id FROM item_status WHERE name = 'ASSIGNED');

-- one instrument under maintenance, moved to the secondary storage room
UPDATE item i
SET status_id = (SELECT id FROM item_status WHERE name = 'MAINTENANCE'),
    location_id = (SELECT id FROM location WHERE name = 'Bodega secundaria')
FROM item_instrument ii
WHERE i.id = ii.id AND i.name = 'Bombo' AND ii.brand = 'Ludwig'
  AND i.status_id <> (SELECT id FROM item_status WHERE name = 'MAINTENANCE');

-- ------------------------------------------------------------- item history
INSERT INTO item_history (item_id, action, changed_at, member_id, member_name, status_id)
SELECT ia.item_id, 'ASSIGNED', ia.assigned_at,
       ia.person_id, p.fullname, (SELECT id FROM item_status WHERE name = 'ASSIGNED')
FROM item_assignment ia
JOIN person p ON p.id = ia.person_id
WHERE NOT EXISTS (
  SELECT 1 FROM item_history h
  WHERE h.item_id = ia.item_id AND h.action = 'ASSIGNED' AND h.changed_at = ia.assigned_at
);

INSERT INTO item_history (item_id, action, changed_at, member_id, member_name, status_id)
SELECT ia.item_id, 'UNASSIGNED', ia.returned_at,
       ia.person_id, p.fullname, (SELECT id FROM item_status WHERE name = 'AVAILABLE')
FROM item_assignment ia
JOIN person p ON p.id = ia.person_id
WHERE ia.returned_at IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM item_history h
    WHERE h.item_id = ia.item_id AND h.action = 'UNASSIGNED' AND h.changed_at = ia.returned_at
  );

INSERT INTO item_history (item_id, action, changed_at, status_id, note)
SELECT i.id, 'STATUS_CHANGED', now() - interval '3 days',
       (SELECT id FROM item_status WHERE name = 'MAINTENANCE'), 'Revisión de parches'
FROM item_instrument ii
JOIN item i ON i.id = ii.id
WHERE i.name = 'Bombo' AND ii.brand = 'Ludwig'
  AND NOT EXISTS (
    SELECT 1 FROM item_history h WHERE h.item_id = i.id AND h.action = 'STATUS_CHANGED'
  );

INSERT INTO item_history (item_id, action, changed_at, location_id, note)
SELECT i.id, 'LOCATION_CHANGED', now() - interval '3 days',
       i.location_id, 'Traslado a bodega secundaria'
FROM item_instrument ii
JOIN item i ON i.id = ii.id
WHERE i.name = 'Bombo' AND ii.brand = 'Ludwig'
  AND NOT EXISTS (
    SELECT 1 FROM item_history h WHERE h.item_id = i.id AND h.action = 'LOCATION_CHANGED'
  );

COMMIT;
