-- V9__token_revocation.sql
--
-- Undoing a sent invitation (S2).
--
-- `token` records what the invitation was issued for (`invitee_email`, `group_id`) and what
-- happened to it (`used_at` when the account was created, `expired_at` when it stops working).
-- Nothing recorded that an administrator withdrew it, so a mistaken invitation could neither be
-- told apart from a pending one nor stopped from being used. `revoked_at` is that fact: NULL means
-- it was not withdrawn, and an instant means it was.
--
-- The column is nullable on purpose: every existing invitation carries no revocation, and a fresh
-- one has none. There is no default either — a value would claim an invitation was withdrawn when
-- it was only stored. The timestamp type matches `used_at` and `expired_at`.
--
-- Flyway runs this file once, inside one transaction. `ADD COLUMN IF NOT EXISTS` keeps a
-- development re-run from failing on the first statement, the same shape the other additive
-- migrations use.

ALTER TABLE public.token
    ADD COLUMN IF NOT EXISTS revoked_at timestamp with time zone;
