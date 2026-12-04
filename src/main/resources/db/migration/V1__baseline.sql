-- V1__baseline.sql
--
-- Baseline of the inventory database as captured from the production dump
-- (/Users/sergiodobladomunoz/Downloads/db.dump, PostgreSQL 18.7, 2026-12-01).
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

SET statement_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SET check_function_bodies = false;
SET client_min_messages = warning;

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
