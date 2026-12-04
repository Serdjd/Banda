-- V1__baseline.sql
--
-- Baseline of the inventory database as captured from the production database's
-- schema dump (pg_dump custom format, PostgreSQL 18.7, 2026-12-01), extracted
-- with pg_restore --schema-only.
--
-- This migration is the authoritative schema from here on. It replaces the delta-only
-- files in database/migrations/ (archived under database/migrations/legacy/), which
-- never created the core tables and could not build a fresh database.
--
-- Idempotent by design. The existing database is baselined at version 0, so Flyway
-- also runs this file there, where every object already exists and every statement
-- must be a no-op. Never relax that property.
--
-- Deliberately not recreated: person_instrument_id_seq and person_uniform_id_seq, the
-- sequences of the person_instrument / person_uniform tables retired by migration 010.
-- No entity maps them, so a fresh database does not need them. Every other sequence is
-- required, item_seq included: Item.kt declares it through @SequenceGenerator and
-- Hibernate validates sequences at startup ("missing sequence [item_seq]").

-- ---------------------------------------------------------------------------
-- Session settings
--
-- Every setting here is SET LOCAL, never plain SET. Flyway runs the migration on the
-- application connection and HikariCP hands that same physical connection to the
-- application afterwards; the driver does not reset arbitrary session variables, so a
-- plain SET here would leak into the pool (a later query would run with no statement
-- timeout, for instance). SET LOCAL reverts them all at commit. This relies on the
-- migration running in a single transaction, which Flyway does for PostgreSQL and which
-- transactional DDL makes safe.
--
-- Only statement_timeout is actually needed by this hand-written baseline: the
-- constraint verification at the end of the file scans the system catalogs, and a slow
-- statement must not be cancelled halfway through a migration. Everything else in this
-- file is cheap DDL.
--
-- Dropped from the pg_dump preamble, which exists for a different job:
--   client_encoding = 'UTF8', standard_conforming_strings = on
--     pg_dump emits them so its own output is decoded the way it was written. They are
--     already the connection and server defaults here (standard_conforming_strings since
--     PostgreSQL 9.1) and this file is ASCII.
--   check_function_bodies = false
--     a dump needs it so a function body that calls something not yet created is not
--     validated at creation. The single function below refers only to NEW and OLD, so
--     there is nothing to defer.
--   client_min_messages = warning
--     it silenced a dump's NOTICE storm. It would be scoped to this transaction anyway,
--     and on a re-run the notices are the useful part of the output.
-- ---------------------------------------------------------------------------

SET LOCAL statement_timeout = 0;

-- ---------------------------------------------------------------------------
-- Enum types
-- ---------------------------------------------------------------------------

DO $$ BEGIN
    CREATE TYPE public.attendance AS ENUM ('INVITED', 'CONFIRMED', 'ATTENDED', 'MISSES', 'DENIED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
    CREATE TYPE public.item_category_type AS ENUM ('INSTRUMENT', 'UNIFORM');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
    CREATE TYPE public.role AS ENUM ('ADMIN', 'GROUP_LEADER', 'MUSICIAN');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$ BEGIN
    CREATE TYPE public.state AS ENUM ('SCHEDULED', 'IN_PROGRESS', 'FINALIZED', 'CANCELLED');
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

-- ---------------------------------------------------------------------------
-- Sequences referenced by column defaults (created before the tables that use them)
-- ---------------------------------------------------------------------------

CREATE SEQUENCE IF NOT EXISTS public.category_id_seq
    AS integer START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.ensayo_id_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.group_id_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

-- Required by Item.kt (@SequenceGenerator sequenceName = "item_seq", allocationSize = 1).
-- The column item.id has no default; Hibernate draws from this sequence itself.
CREATE SEQUENCE IF NOT EXISTS public.item_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.person_id_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.refresh_token_id_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.serial_code_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.token_id_seq
    START WITH 1 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

CREATE SEQUENCE IF NOT EXISTS public.user_id_seq
    START WITH 3 INCREMENT BY 1 NO MINVALUE NO MAXVALUE CACHE 1;

-- ---------------------------------------------------------------------------
-- Tables
--
-- Primary keys, unique constraints, check constraints, defaults and identity
-- columns are declared inline: CREATE TABLE IF NOT EXISTS makes the whole block
-- a no-op on an existing database, which is what keeps V1 re-runnable. Foreign
-- keys are added afterwards because "person" -> "group" -> "user" -> "person"
-- is circular.
--
-- That no-op is also a trap: on a database that already holds one of these tables but
-- is missing one of those constraints, this block skips the table and Flyway reports
-- success, leaving a silent gap that ddl-auto: validate does not close either. The
-- verification step at the end of the file exists for exactly that case.
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS public.category (
    id bigint NOT NULL DEFAULT nextval('public.category_id_seq'::regclass),
    code text NOT NULL,
    name text NOT NULL,
    type public.item_category_type NOT NULL,
    active boolean NOT NULL DEFAULT true,
    -- Legacy name: the live database calls this primary key "category_id".
    CONSTRAINT category_id PRIMARY KEY (id),
    CONSTRAINT category_code_unique UNIQUE (code),
    CONSTRAINT category_name_unique UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.ensayo (
    id bigint NOT NULL DEFAULT nextval('public.ensayo_id_seq'::regclass),
    title text NOT NULL,
    comment text NOT NULL,
    date timestamp with time zone NOT NULL,
    location point NOT NULL,
    created_by bigint NOT NULL,
    state public.state NOT NULL DEFAULT 'SCHEDULED'::public.state,
    initial_duration time without time zone NOT NULL DEFAULT '01:00:00'::time without time zone,
    final_duration time without time zone,
    CONSTRAINT ensayo_pkey PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS public."group" (
    id bigint NOT NULL DEFAULT nextval('public.group_id_seq'::regclass),
    name character varying(30) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    leader_user_id bigint,
    CONSTRAINT group_pk PRIMARY KEY (id),
    CONSTRAINT group_unique_name UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.item (
    id bigint NOT NULL,
    name character varying(255) NOT NULL,
    serial_code bigint NOT NULL DEFAULT nextval('public.serial_code_seq'::regclass),
    category_id bigint NOT NULL,
    status_id bigint NOT NULL,
    location_id bigint,
    CONSTRAINT item_pk PRIMARY KEY (id),
    CONSTRAINT item_unique_code UNIQUE (category_id, serial_code)
);

CREATE TABLE IF NOT EXISTS public.item_assignment (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    item_id bigint NOT NULL,
    person_id bigint NOT NULL,
    assigned_at timestamp with time zone NOT NULL DEFAULT now(),
    returned_at timestamp with time zone,
    assigned_by_user_id bigint,
    CONSTRAINT item_assignment_pk PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS public.item_history (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    action character varying(32) NOT NULL,
    changed_at timestamp with time zone NOT NULL DEFAULT now(),
    member_id bigint,
    member_name character varying(255),
    location_id bigint,
    status_id bigint,
    note text,
    item_id bigint NOT NULL,
    CONSTRAINT item_history_pkey PRIMARY KEY (id),
    CONSTRAINT item_history_action_check CHECK (
        (action)::text = ANY (
            (ARRAY[
                'ASSIGNED'::character varying,
                'UNASSIGNED'::character varying,
                'LOCATION_CHANGED'::character varying,
                'STATUS_CHANGED'::character varying
            ])::text[]
        )
    )
);

CREATE TABLE IF NOT EXISTS public.item_instrument (
    id bigint NOT NULL,
    brand character varying(255) NOT NULL,
    CONSTRAINT item_instrument_pk PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS public.item_status (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    name character varying(100) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    is_protected boolean NOT NULL DEFAULT false,
    CONSTRAINT item_status_pkey PRIMARY KEY (id),
    CONSTRAINT item_status_name_key UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.item_tag (
    item_id bigint NOT NULL,
    tag_id bigint NOT NULL,
    CONSTRAINT item_tag_pk PRIMARY KEY (item_id, tag_id)
);

CREATE TABLE IF NOT EXISTS public.item_uniform (
    id bigint NOT NULL,
    size character varying(16) NOT NULL,
    CONSTRAINT item_uniform_pk PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS public.location (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    name character varying(255) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    CONSTRAINT location_pkey PRIMARY KEY (id),
    CONSTRAINT location_name_key UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.person (
    id bigint NOT NULL DEFAULT nextval('public.person_id_seq'::regclass),
    fullname text NOT NULL,
    phone character varying(12) NOT NULL,
    federated boolean NOT NULL DEFAULT false,
    group_id bigint NOT NULL,
    CONSTRAINT person_pk PRIMARY KEY (id),
    CONSTRAINT person_phone_not_blank CHECK ((btrim((phone)::text) <> ''::text))
);

CREATE TABLE IF NOT EXISTS public.played_instrument_type (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    name character varying(100) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    CONSTRAINT played_instrument_type_pkey PRIMARY KEY (id),
    CONSTRAINT played_instrument_type_name_key UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.person_played_instrument_type (
    person_id bigint NOT NULL,
    played_instrument_type_id bigint NOT NULL,
    CONSTRAINT person_played_instrument_type_pkey PRIMARY KEY (person_id, played_instrument_type_id)
);

CREATE TABLE IF NOT EXISTS public.person_tag (
    person_id bigint NOT NULL,
    tag_id bigint NOT NULL,
    CONSTRAINT person_tag_pkey PRIMARY KEY (person_id, tag_id)
);

CREATE TABLE IF NOT EXISTS public.refresh_token (
    id bigint NOT NULL DEFAULT nextval('public.refresh_token_id_seq'::regclass),
    user_id bigint NOT NULL,
    token character varying(255) NOT NULL,
    user_agent text NOT NULL,
    ip_address character varying(45) NOT NULL,
    expired_at timestamp with time zone NOT NULL DEFAULT (now() + '30 days'::interval),
    CONSTRAINT refresh_token_pk PRIMARY KEY (id),
    CONSTRAINT refresh_token_token UNIQUE (token)
);

CREATE TABLE IF NOT EXISTS public.tag (
    id bigint NOT NULL GENERATED BY DEFAULT AS IDENTITY,
    name character varying(100) NOT NULL,
    active boolean NOT NULL DEFAULT true,
    CONSTRAINT tag_pkey PRIMARY KEY (id),
    CONSTRAINT tag_name_key UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS public.token (
    id bigint NOT NULL DEFAULT nextval('public.token_id_seq'::regclass),
    token uuid NOT NULL,
    id_user bigint,
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    expired_at timestamp with time zone NOT NULL DEFAULT (now() + '1 day'::interval),
    created_by bigint NOT NULL,
    used_at timestamp with time zone,
    group_id bigint,
    invitee_email text,
    CONSTRAINT token_pkey PRIMARY KEY (id),
    CONSTRAINT uuid UNIQUE (token)
);

-- "update_at" is the real column name (single d). The entity maps it as is; do not
-- "fix" the spelling without a coordinated migration.
CREATE TABLE IF NOT EXISTS public."user" (
    id bigint NOT NULL DEFAULT nextval('public.user_id_seq'::regclass),
    email text NOT NULL,
    password text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    update_at timestamp with time zone NOT NULL,
    role public.role NOT NULL DEFAULT 'MUSICIAN'::public.role,
    active boolean NOT NULL DEFAULT true,
    person_id bigint,
    CONSTRAINT users_pkey PRIMARY KEY (id),
    CONSTRAINT users_email UNIQUE (email),
    CONSTRAINT person_unique UNIQUE (person_id)
);

CREATE TABLE IF NOT EXISTS public.user_ensayo (
    id_user bigint NOT NULL,
    id_ensayo bigint NOT NULL,
    attendance public.attendance NOT NULL DEFAULT 'INVITED'::public.attendance,
    register_at timestamp with time zone,
    CONSTRAINT user_ensayo_pkey PRIMARY KEY (id_user, id_ensayo)
);

-- ---------------------------------------------------------------------------
-- Sequence ownership
-- ---------------------------------------------------------------------------

ALTER SEQUENCE public.category_id_seq OWNED BY public.category.id;
ALTER SEQUENCE public.ensayo_id_seq OWNED BY public.ensayo.id;
ALTER SEQUENCE public.group_id_seq OWNED BY public."group".id;
ALTER SEQUENCE public.person_id_seq OWNED BY public.person.id;
ALTER SEQUENCE public.refresh_token_id_seq OWNED BY public.refresh_token.id;
ALTER SEQUENCE public.token_id_seq OWNED BY public.token.id;
ALTER SEQUENCE public.user_id_seq OWNED BY public."user".id;

-- ---------------------------------------------------------------------------
-- Partial unique indexes
-- ---------------------------------------------------------------------------

CREATE UNIQUE INDEX IF NOT EXISTS group_leader_user_uq
    ON public."group" USING btree (leader_user_id)
    WHERE (leader_user_id IS NOT NULL);

CREATE UNIQUE INDEX IF NOT EXISTS item_assignment_one_active_item_uq
    ON public.item_assignment USING btree (item_id)
    WHERE (returned_at IS NULL);

-- ---------------------------------------------------------------------------
-- Immutability of category.type
-- ---------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.prevent_category_type_change() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.type IS DISTINCT FROM OLD.type THEN
        RAISE EXCEPTION 'Category type is immutable';
    END IF;
    RETURN NEW;
END;
$$;

DO $$ BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_trigger
        WHERE tgname = 'category_type_immutable_trg'
          AND tgrelid = 'public.category'::regclass
    ) THEN
        CREATE TRIGGER category_type_immutable_trg
            BEFORE UPDATE OF type ON public.category
            FOR EACH ROW EXECUTE FUNCTION public.prevent_category_type_change();
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- Foreign keys
--
-- Added after all tables exist: person -> "group" -> "user" -> person is circular.
-- Each is guarded by conname + conrelid because "created_by" is reused by ensayo
-- and token, and because the whole file must stay re-runnable.
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT * FROM (VALUES
            ('public.person',                            'person_group__fk',                                             'FOREIGN KEY (group_id) REFERENCES public."group"(id)'),
            ('public."group"',                           'group_leader_user_fk',                                         'FOREIGN KEY (leader_user_id) REFERENCES public."user"(id)'),
            ('public."user"',                            'person_id___fk',                                               'FOREIGN KEY (person_id) REFERENCES public.person(id)'),
            ('public.ensayo',                            'created_by',                                                   'FOREIGN KEY (created_by) REFERENCES public."user"(id)'),
            ('public.user_ensayo',                       'id_ensayo',                                                    'FOREIGN KEY (id_ensayo) REFERENCES public.ensayo(id)'),
            ('public.user_ensayo',                       'id_user',                                                      'FOREIGN KEY (id_user) REFERENCES public."user"(id)'),
            ('public.token',                             'created_by',                                                   'FOREIGN KEY (created_by) REFERENCES public."user"(id)'),
            ('public.token',                             'id_user',                                                      'FOREIGN KEY (id_user) REFERENCES public."user"(id)'),
            ('public.token',                             'token_group_id_fk',                                            'FOREIGN KEY (group_id) REFERENCES public."group"(id)'),
            ('public.refresh_token',                     'refresh_token_user_fk',                                        'FOREIGN KEY (user_id) REFERENCES public."user"(id)'),
            ('public.item',                              'item_category_fk',                                             'FOREIGN KEY (category_id) REFERENCES public.category(id)'),
            ('public.item',                              'item_status_fk',                                               'FOREIGN KEY (status_id) REFERENCES public.item_status(id)'),
            ('public.item',                              'item_location_fk',                                             'FOREIGN KEY (location_id) REFERENCES public.location(id)'),
            ('public.item_assignment',                   'item_assignment_item_fk',                                      'FOREIGN KEY (item_id) REFERENCES public.item(id)'),
            ('public.item_assignment',                   'item_assignment_person_fk',                                    'FOREIGN KEY (person_id) REFERENCES public.person(id)'),
            ('public.item_assignment',                   'item_assignment_actor_fk',                                     'FOREIGN KEY (assigned_by_user_id) REFERENCES public."user"(id)'),
            ('public.item_history',                      'item_history_item_fk',                                         'FOREIGN KEY (item_id) REFERENCES public.item(id)'),
            ('public.item_history',                      'item_history_member_id_fkey',                                  'FOREIGN KEY (member_id) REFERENCES public.person(id)'),
            ('public.item_history',                      'item_history_location_id_fkey',                                'FOREIGN KEY (location_id) REFERENCES public.location(id)'),
            ('public.item_history',                      'item_history_status_id_fkey',                                  'FOREIGN KEY (status_id) REFERENCES public.item_status(id)'),
            ('public.item_instrument',                   'item_instrument_item_fk',                                      'FOREIGN KEY (id) REFERENCES public.item(id)'),
            ('public.item_uniform',                      'item_uniform_item_fk',                                         'FOREIGN KEY (id) REFERENCES public.item(id)'),
            ('public.item_tag',                          'item_tag_item_fk',                                             'FOREIGN KEY (item_id) REFERENCES public.item(id)'),
            ('public.item_tag',                          'item_tag_tag_fk',                                              'FOREIGN KEY (tag_id) REFERENCES public.tag(id)'),
            ('public.person_played_instrument_type',     'person_played_instrument_type_person_id_fkey',                 'FOREIGN KEY (person_id) REFERENCES public.person(id)'),
            ('public.person_played_instrument_type',     'person_played_instrument_type_played_instrument_type_id_fkey', 'FOREIGN KEY (played_instrument_type_id) REFERENCES public.played_instrument_type(id)'),
            ('public.person_tag',                        'person_tag_person_id_fkey',                                    'FOREIGN KEY (person_id) REFERENCES public.person(id)'),
            ('public.person_tag',                        'person_tag_tag_id_fkey',                                       'FOREIGN KEY (tag_id) REFERENCES public.tag(id)')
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
-- Verification of keys, unique constraints, check constraints and defaults
--
-- Everything verified here is declared inline above, inside CREATE TABLE IF NOT
-- EXISTS. On a database that already holds the table, that CREATE is a no-op, so a
-- table missing one of these objects keeps it missing while Flyway records V1 as
-- applied and ddl-auto: validate starts the application anyway. The gap is silent
-- until something violates an invariant nobody is enforcing.
--
-- This step verifies; it does not repair. Adding a constraint to a table that may
-- already hold rows violating it would either fail halfway or quietly bless the wrong
-- shape, so it fails loudly and leaves the decision to a human. It raises SQLSTATE
-- BNDA4 (continuing the V2/V5 guard series) and names every missing object in one run,
-- so a single trip to the operator is enough.
--
-- Column defaults are verified as present, not compared by text: pg_get_expr renders a
-- default in a form that depends on search_path and server version, so comparing it
-- would fail on an equivalent schema. Identity columns are checked through
-- pg_attribute.attidentity because they carry no pg_attrdef entry.
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    expected record;
    missing text[] := ARRAY[]::text[];
BEGIN
    FOR expected IN
        SELECT * FROM (VALUES
            ('public.category',                        'category_id',                        'p', 'id'),
            ('public.category',                        'category_code_unique',               'u', 'code'),
            ('public.category',                        'category_name_unique',               'u', 'name'),
            ('public.ensayo',                          'ensayo_pkey',                        'p', 'id'),
            ('public."group"',                         'group_pk',                           'p', 'id'),
            ('public."group"',                         'group_unique_name',                  'u', 'name'),
            ('public.item',                            'item_pk',                            'p', 'id'),
            ('public.item',                            'item_unique_code',                   'u', 'category_id,serial_code'),
            ('public.item_assignment',                 'item_assignment_pk',                 'p', 'id'),
            ('public.item_history',                    'item_history_pkey',                  'p', 'id'),
            ('public.item_history',                    'item_history_action_check',          'c', NULL),
            ('public.item_instrument',                 'item_instrument_pk',                 'p', 'id'),
            ('public.item_status',                     'item_status_pkey',                   'p', 'id'),
            ('public.item_status',                     'item_status_name_key',               'u', 'name'),
            ('public.item_tag',                        'item_tag_pk',                        'p', 'item_id,tag_id'),
            ('public.item_uniform',                    'item_uniform_pk',                    'p', 'id'),
            ('public.location',                        'location_pkey',                      'p', 'id'),
            ('public.location',                        'location_name_key',                  'u', 'name'),
            ('public.person',                          'person_pk',                          'p', 'id'),
            ('public.person',                          'person_phone_not_blank',             'c', NULL),
            ('public.played_instrument_type',          'played_instrument_type_pkey',        'p', 'id'),
            ('public.played_instrument_type',          'played_instrument_type_name_key',    'u', 'name'),
            ('public.person_played_instrument_type',   'person_played_instrument_type_pkey', 'p', 'person_id,played_instrument_type_id'),
            ('public.person_tag',                      'person_tag_pkey',                    'p', 'person_id,tag_id'),
            ('public.refresh_token',                   'refresh_token_pk',                   'p', 'id'),
            ('public.refresh_token',                   'refresh_token_token',                'u', 'token'),
            ('public.tag',                             'tag_pkey',                           'p', 'id'),
            ('public.tag',                             'tag_name_key',                       'u', 'name'),
            ('public.token',                           'token_pkey',                         'p', 'id'),
            ('public.token',                           'uuid',                               'u', 'token'),
            ('public."user"',                          'users_pkey',                         'p', 'id'),
            ('public."user"',                          'users_email',                        'u', 'email'),
            ('public."user"',                          'person_unique',                      'u', 'person_id'),
            ('public.user_ensayo',                     'user_ensayo_pkey',                   'p', 'id_user,id_ensayo')
        ) AS t(tbl, name, kind, cols)
    LOOP
        IF NOT EXISTS (
            SELECT 1
            FROM pg_constraint con
            WHERE con.conname = expected.name
              AND con.conrelid = expected.tbl::regclass
              AND con.contype::text = expected.kind
              -- Column sets are compared unordered: declaration order is not semantics.
              AND (
                    expected.cols IS NULL
                    OR (SELECT array_agg(attname::text ORDER BY attname::text)
                        FROM pg_attribute
                        WHERE attrelid = con.conrelid
                          AND attnum = ANY (con.conkey))
                       IS NOT DISTINCT FROM
                       (SELECT array_agg(col ORDER BY col)
                        FROM unnest(string_to_array(expected.cols, ',')) AS col)
                  )
        ) THEN
            missing := missing || format('%s constraint %I on %s', expected.kind, expected.name, expected.tbl);
        END IF;
    END LOOP;

    FOR expected IN
        SELECT * FROM (VALUES
            ('public.category',                        'id',                 'default'),
            ('public.category',                        'active',             'default'),
            ('public.ensayo',                          'id',                 'default'),
            ('public.ensayo',                          'state',              'default'),
            ('public.ensayo',                          'initial_duration',   'default'),
            ('public."group"',                         'id',                 'default'),
            ('public."group"',                         'active',             'default'),
            ('public.item',                            'serial_code',        'default'),
            ('public.item_assignment',                  'id',                'identity'),
            ('public.item_assignment',                  'assigned_at',       'default'),
            ('public.item_history',                     'id',                'identity'),
            ('public.item_history',                     'changed_at',        'default'),
            ('public.item_status',                      'id',                'identity'),
            ('public.item_status',                      'active',            'default'),
            ('public.item_status',                      'is_protected',      'default'),
            ('public.location',                         'id',                'identity'),
            ('public.location',                         'active',            'default'),
            ('public.person',                           'id',                'default'),
            ('public.person',                           'federated',         'default'),
            ('public.played_instrument_type',           'id',                'identity'),
            ('public.played_instrument_type',           'active',            'default'),
            ('public.refresh_token',                    'id',                'default'),
            ('public.refresh_token',                    'expired_at',        'default'),
            ('public.tag',                              'id',                'identity'),
            ('public.tag',                              'active',            'default'),
            ('public.token',                            'id',                'default'),
            ('public.token',                            'created_at',        'default'),
            ('public.token',                            'expired_at',        'default'),
            ('public."user"',                           'id',                'default'),
            ('public."user"',                           'role',              'default'),
            ('public."user"',                           'active',            'default'),
            ('public.user_ensayo',                      'attendance',        'default')
        ) AS t(tbl, col, kind)
    LOOP
        IF NOT EXISTS (
            SELECT 1
            FROM pg_attribute a
            LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            WHERE a.attrelid = expected.tbl::regclass
              AND a.attname = expected.col
              AND a.attnum > 0
              AND CASE expected.kind
                      WHEN 'default'  THEN d.oid IS NOT NULL
                      WHEN 'identity' THEN a.attidentity::text <> ''
                  END
        ) THEN
            missing := missing || format('%s on %s.%I', expected.kind, expected.tbl, expected.col);
        END IF;
    END LOOP;

    IF cardinality(missing) > 0 THEN
        RAISE EXCEPTION
            'V1_baseline_schema_gap: % expected object(s) are missing from a schema this baseline reports as applied: %',
            cardinality(missing), array_to_string(missing, '; ')
            USING ERRCODE = 'BNDA4',
                HINT = 'CREATE TABLE IF NOT EXISTS skipped these tables because they already existed. Add the missing objects by hand once you have checked the data they apply to, then re-run: this migration verifies, it does not repair.';
    END IF;
END $$;
