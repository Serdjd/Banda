-- V4__person_photo.sql
--
-- The member's profile photo (S9).
--
-- The column holds the *path of the file relative to the storage root*, never a public
-- URL: profiles are not public, so there is no anonymous media route to point at, and a
-- URL column would freeze the storage host into the data. `person.photo_url` being NULL is
-- the single representation of "this member has no photo" — there is no second flag.
--
-- Nothing else changes here: no extra index (the column is only ever read by primary key),
-- no NOT NULL and no default (every existing member has no photo), no constraint on the
-- path's shape (the writer is the only producer, and it generates the name).
--
-- Flyway runs this file once, inside one transaction, so the file does not need to be
-- idempotent; a second application of it would be a schema drift and should fail loudly.

ALTER TABLE public.person
    ADD COLUMN photo_url text NULL;
