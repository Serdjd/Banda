-- V8__drop_legacy_attendance_default.sql
--
-- `attendance_legacy` must not describe rows that never had a legacy value (S9 follow-up).
--
-- V7 renamed `person_ensayo.attendance` to `attendance_legacy` and dropped its NOT NULL, so
-- that a row written after the split stores no legacy value at all. The column's DEFAULT
-- survived the rename, so a new row was still stamped `'INVITED'` — a value that claims the old
-- schema said something about a row it never saw. The column's only purpose is to preserve what
-- the rows used to say, and a fabricated value defeats it.
--
-- The default is dropped; the existing values are untouched. Nothing reads this column, so no
-- application behaviour depends on either decision — this is about not lying in the data.
--
-- Written as its own file and not as an edit of V7 because V7 is already applied everywhere:
-- Flyway validates checksums, and editing an applied migration stops the application from
-- starting. `DROP DEFAULT` is idempotent by nature, so no guard is needed.

ALTER TABLE public.person_ensayo ALTER COLUMN attendance_legacy DROP DEFAULT;
