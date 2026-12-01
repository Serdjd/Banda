# Legacy migrations (archived)

These eleven files were applied to the database by hand, through a JDBC runner, before
Flyway was introduced. Their whole effect is already present in the live database and is
now reproduced by `src/main/resources/db/migration/V1__baseline.sql`.

**Do not run them again, and do not add new files here.**

New schema changes go in `src/main/resources/db/migration/` as `V<n>__<description>.sql`,
in sequence, and are applied by Flyway on start-up. An applied migration is never edited:
if something is wrong, add a new one that corrects it.
