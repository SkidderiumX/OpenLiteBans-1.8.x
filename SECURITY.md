# Security notes

This plugin runs with the full privileges of the Minecraft server process, holds player IP
addresses and moderation history, and downloads code at runtime. The following is what you need to
know when deploying or auditing it.

## Reporting a problem

Open a private security advisory on the repository (or contact the maintainer listed in `README.md`)
rather than a public issue. Please include the plugin version (`/litebans version`), the database
type, and whether the affected code path is reachable from an unprivileged player.

## Runtime downloads

`Updater` fetches the JDBC driver, SnakeYAML, the GeoIP API jars and the GeoLite2 database on first
start.

* Only **HTTPS** URLs are accepted; anything else is refused with an explicit error.
* Downloads use a 15s connect timeout, a 30s read timeout and a 64 MB size cap. Every transfer is
  written to a unique temporary file that is always deleted afterwards, and the file is only moved
  into place after the SHA-256 pin matched, so an interrupted or tampered download can never become
  the jar the plugin loads.
* An existing file is never replaced or deleted. A jar that no longer matches its pin is renamed to
  `<name>.mismatch` and skipped, because the pin may be wrong and the jar may be the working one.
* `.tar.gz` downloads (the GeoLite2 database) have a single named entry extracted; entry names are
  never used as paths, so an archive cannot write outside the plugin's library folder.
* The TLS **hostname verifier is the JVM default**. An earlier version of this code installed a
  `TrustAllHostnameVerifier` on the connection, which made the TLS handshake useless against an
  active attacker; do not reintroduce it.
* The driver, SnakeYAML and GeoIP jars are then loaded with a `URLClassLoader`, so a downloaded jar
  is **executed**. Integrity therefore depends entirely on the SHA-256 checksum in `config.yml`.
  Keeping those checksums non-empty is a hard security requirement, not a nicety.

## Dependency pins shipped in `config.yml`

These jars are downloaded and then **executed** inside the server process, so each entry is both a
version and an integrity pin. This release replaces the set that upstream 2.19.0 shipped. Two of the
old entries could not be loaded at all by the JVM this plugin targets, and the rest were chosen for
known vulnerabilities:

| Artifact | 2.19.0 | this release | why |
|---|---|---|---|
| `com.h2database:h2` | 1.4.197 | **1.4.200** | 1.4.197 ships Java 9 class files, so the **default** database driver failed with `UnsupportedClassVersionError` on a Java 8 server. 1.4.200 is the newest 1.4.x patch release and keeps the same database format. |
| `org.mariadb.jdbc:mariadb-java-client` | 3.1.2 | **2.7.12** | 3.x is compiled for Java 11 and cannot be loaded by a Java 8 server. 2.7.x is the last line that runs on Java 8, so this is a deliberate step *down* in major version to keep the driver usable. |
| `org.postgresql:postgresql` | 42.4.0 | **42.7.15** | CVE-2024-1597 (SQL injection through `PreferQueryMode=SIMPLE`) is fixed in 42.7.2; 42.7.x is the Java 8 line. |
| `org.xerial:sqlite-jdbc` | 3.8.11.1 | **3.46.1.3** | 3.8.11.1 bundles a 2015 SQLite build; this driver is only used to import from SQLite. |
| `mysql:mysql-connector-java` | 8.0.29 | 8.0.29 (unchanged) | Already Java 8 bytecode and not affected by the CVEs above. The coordinate was renamed to `com.mysql:mysql-connector-j` in 8.0.31; adopting it is a separate, testable change (procedure below). |
| `com.maxmind.geoip2:geoip2` | 2.1.0 | **2.17.0** | 3.0.0+ requires Java 11; 2.17.0 is the newest release that runs on Java 8. |
| `com.maxmind.db:maxmind-db` | 1.0.0 | **2.1.0** | The reader version required by geoip2 2.17.0. |
| `jackson-databind` / `-core` / `-annotations` | 2.4.3 | **2.18.2** | 2.4.3 sits inside the polymorphic-deserialization CVE line that geoip2 2.1.0 dragged in; 2.18.x is the newest line that still supports Java 8. |
| `org.yaml:snakeyaml` | 2.4 (hardcoded) | 2.4 (unchanged) | Java 8 compatible and current. |

**How these values were established.** CI (`.github/scripts/verify_libraries.py`) downloads every
pinned URL from Maven Central on every build, compares its SHA-256 with the pin, and inspects the
class file level of every entry a Java 8 JVM would load. `META-INF/versions/**` and
`module-info.class` are ignored: all of these jars are multi-release, and a Java 8 runtime never
reads those entries. The checksums in `config.yml` are the hashes of exactly those artifacts; no
value was copied from memory or guessed.

**What is *not* established.** No live server or database was used to validate this release: the H2,
MariaDB, MySQL and PostgreSQL code paths, the GeoIP lookup and the Bukkit integration are covered by
unit tests and CI only. Specifically:

* H2 1.4.197 → 1.4.200 is a patch release with an unchanged file format, so existing databases open
  as before; this is an argument from the H2 release notes, not something that was tested here.
* H2 **2.x is not adopted**: it rewrites the database file on first open and cannot read a 1.4.x
  database without an export/import step. That is a migration project, not a pin bump.
* geoip2 2.17.0 is still driven reflectively (`DatabaseReader$Builder`, `country`, `getCountry`,
  `getName`). Those members exist in 2.17.0 (checked against the tag), and the plugin keeps a
  fallback path, but a lookup against a real `GeoLite2-Country.mmdb` was not executed here.
* MariaDB Connector/J 2.7.12 speaks the same protocol and accepts the same `sslMode` values
  (`disable`, `trust`, `verify-ca`, `verify-full`) as the 3.x line, but no MariaDB server was tested.

### Existing installations

`config.yml` is never rewritten on upgrade, so an existing server keeps the old pins and keeps
downloading the old jars. `LibraryPins` logs a warning for every such entry that names the
replacement and tells you to delete the old jar from `plugins/LiteBans/lib/` after updating the line —
the plugin deliberately does not edit your configuration. Two of the old entries cannot load on Java
8, so servers that never update their `config.yml` will keep failing to start under MariaDB or H2.

### Bumping a pin

1. Get the artifact URL (Maven Central: `https://repo1.maven.org/maven2/<group path>/<artifact>/<version>/<artifact>-<version>.jar`).
2. Compute the pin and the bytecode level from the artifact itself:
   ```bash
   python3 .github/scripts/verify_libraries.py --urls <url>
   # -> java=52 sha256=...
   ```
   `java=52` means Java 8. Anything above 52 is rejected by a Java 8 server even when the jar
   loads fine on your development machine.
3. Replace the whole `sql.drivers` / `geoip.download.api` entry, keeping the `version` and checksum
   together. A version without a checksum silently disables verification.
4. Delete the previously downloaded jar from `plugins/LiteBans/lib/` — it is never overwritten.
5. Start a server against a **copy** of a real database and verify `/litebans`, `/banlist`, an
   alt lookup and a restart.
6. Add a line to `CHANGELOG.md`.

## Authentication and data at rest

* **Database TLS** is on by default (`sql.options` → `useSSL=true`). If you disable it, the database
  password, every player IP and the full history travel in cleartext; the plugin logs a warning when
  it detects `useSSL=false`.
* Database credentials live in `config.yml` in plain text, like every Bukkit plugin. Protect the
  file with filesystem permissions and do not commit it.
* Discord webhook URLs in `webhooks.yml` are bearer credentials: anyone holding one can post to your
  channel. They are redacted in debug output, but they are stored in plain text in the file.
* The `idRandom`/`/litebans reveal` IDs are obfuscated, not encrypted: anyone with the database and
  the `security.obscure_seed` value from `config.yml` can reverse them. Treat them as unguessable
  identifiers, not as a security boundary.

## Known trust boundaries

* Anything that can write to the `litebans_sync` table (i.e. anything with database access) can
  inject cross-server sync messages, including kick commands. Restrict database access accordingly.
* The public API (`litebans.api.Database#prepareStatement`) hands out a raw `PreparedStatement` to
  other plugins, so any plugin on the server can run arbitrary SQL against the shared database.
* Configuration and message templates are treated as trusted input: templates can execute commands
  (`{run: ...}`) as the player who clicks them.
