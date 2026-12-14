# Database seeds

Sample data for local/dev work. These files are **not** migrations: they are idempotent
data loads you may re-run at any time.

## 001_inventory_sample_data.sql

Inventory and people sample data used to exercise the inventory API:

| Table | Rows |
| --- | ---: |
| `group` (sections) | 4 |
| `category` | 7 (3 instrument + 4 uniform) |
| `location` | 5 |
| `tag` | 6 |
| `played_instrument_type` | 10 |
| `item` | 18 (12 instruments + 6 uniforms) |
| `item_instrument` | 12 |
| `item_uniform` | 6 (sizes within the app regex) |
| `person` | 8 |
| `person_played_instrument_type` | 12 |
| `item_tag` | 5 (3 instrument + 2 uniform) |
| `person_tag` | 3 |
| `item_assignment` | 6 (3 active instrument, 1 returned instrument, 2 active uniform) |
| `item_history` | 9 (6 assigned, 1 unassigned, 1 status change, 1 location change) |

Every insert is guarded by a natural-key `NOT EXISTS` check or an `EXISTS`/`CONTINUE`
guard, so re-running it inserts nothing new, never duplicates rows, and does not consume
sequence values for existing rows. Base items and their subtype rows share the same id;
serial codes are generated only for newly inserted items. The seed runs in a single
transaction.

### Applying it

There is no `psql` client in this environment. Use the project's PostgreSQL JDBC driver
(resolved by Gradle) with the single-file Java launcher:

```bash
CP=$(find ~/.gradle/caches -name 'postgresql-42.7.10.jar' | head -1)

cat > /tmp/Seed.java <<'JAVA'
import java.nio.file.*; import java.sql.*;
public class Seed {
  public static void main(String[] a) throws Exception {
    // Connection details come from the environment: export DB_URL, DB_USER and DB_PASSWORD
    // (the same values the application reads through SPRING_DATASOURCE_*).
    String url = System.getenv("DB_URL");
    var props = new java.util.Properties();
    props.setProperty("user", System.getenv("DB_USER"));
    props.setProperty("password", System.getenv("DB_PASSWORD"));
    props.setProperty("connectTimeout", "8");
    try (Connection c = DriverManager.getConnection(url, props); Statement s = c.createStatement()) {
      s.execute(Files.readString(Path.of(a[0])));
      System.out.println("SEED_APPLIED");
    }
  }
}
JAVA

java -cp "$CP" /tmp/Seed.java database/seeds/001_inventory_sample_data.sql
```

Keep connection details in sync with `src/main/resources/application.yml`, which reads them
from the environment. No credential is written in this document.
