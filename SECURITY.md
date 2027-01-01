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
* Downloads use a 15s connect timeout, a 30s read timeout and a 64 MB size cap, and are written to a
  temporary file that is moved into place only after it completes, so an interrupted download can
  never leave a truncated file behind.
* The TLS **hostname verifier is the JVM default**. An earlier version of this code installed a
  `TrustAllHostnameVerifier` on the connection, which made the TLS handshake useless against an
  active attacker; do not reintroduce it.
* The driver, SnakeYAML and GeoIP jars are then loaded with a `URLClassLoader`, so a downloaded jar
  is **executed**. Integrity therefore depends entirely on the SHA-256 checksum in `config.yml`.
  Keeping those checksums non-empty is a hard security requirement, not a nicety.

## Dependency pins shipped in `config.yml`

These versions come from upstream LiteBans 2.19.0 and are old:

| Artifact | Pinned version | Note |
|---|---|---|
| `com.h2database:h2` | 1.4.197 | in the affected range for the JNDI/`INIT` remote-code-execution class of bugs (CVE-2021-42392 / CVE-2022-23221); this is the **default** driver |
| `org.xerial:sqlite-jdbc` | 3.8.11.1 | 2015; only used for importing from SQLite |
| `mysql:mysql-connector-java` | 8.0.29 | consider `com.mysql:mysql-connector-j` |
| `org.postgresql:postgresql` | 42.4.0 | below the 42.7.x SQL-injection fix (CVE-2024-1597) |
| `com.fasterxml.jackson.core:jackson-databind` | 2.4.3 | pulled in by geoip2 2.1.0; that is a long-CVE line |
| `com.maxmind.db:maxmind-db` | 1.0.0 | pulled in by geoip2 2.1.0 |

They were **not** bumped in this pass because the pins only matter together with their checksums,
and a wrong checksum breaks startup for every server that uses the driver. Bumping a pin requires:

1. Pick the target version and download the jar from a trusted mirror on a machine you trust.
2. `sha256sum <jar>` and compare it with the value published by the upstream project's release
   metadata (Maven Central publishes `.sha256` files next to each artifact).
3. Update `sql.drivers` / `geoip.download.api` in `config.yml` with `version` and `checksum`.
4. Start a server against a **copy** of a real database (the H2 2.x upgrade is not a drop-in
   replacement; it rewrites the database file) and verify `/litebans`, `/banlist` and a restart.
5. Add a line to `CHANGELOG.md` describing the bump.

The vendored GeoIP stack (`geoip2` 2.1.0 + `maxmind-db` 1.0.0 + jackson 2.4.3) can only be moved
forward as a set, because `GeoIp` resolves the reader reflectively
(`DatabaseReader$Builder`, `country`, `getCountry`, `getName`).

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
