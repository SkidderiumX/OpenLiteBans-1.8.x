# Changelog

## Unreleased

### Security
- Removed `TrustAllHostnameVerifier`. TLS hostname verification was disabled for every runtime
  download (JDBC drivers, SnakeYAML, GeoIP jars), and those jars are loaded as code, so an active
  network attacker could get code execution when a checksum was not configured.
- Downloads are now HTTPS-only with connect/read timeouts, a 64 MB size cap, and are written to a
  temporary file before being moved into place.
- `sql.options` now defaults to `useSSL=true`, and the code default matches it.
- Discord webhook URLs are redacted in debug output (they are bearer credentials).

### Fixed
- The GeoIP database download wrote the raw `.tar.gz` into the `.mmdb` destination instead of
  extracting the entry, so automatic GeoIP setup produced an unusable database.
- Wildcard IP bans are matched with SQL `LIKE` semantics: `%` and `_` behave as in the database, IP
  dots are literal, and the matched value is never interpreted as a pattern.
- Cross-server broadcasts passed the wildcard pattern and the candidate address in the wrong order,
  so punishments with a wildcard IP were never announced across servers.
- A malformed or partially specified `sql.drivers` entry no longer crashes startup with an
  `ArrayIndexOutOfBoundsException`; it logs the expected format and is skipped. Missing URLs and
  checksums are reported explicitly.
- `GeoIpDownloader` warns about an outdated configured checksum instead of silently replacing it.
- `BukkitSender#dispatchCommand` and command execution from async database callbacks are handed back
  to the primary thread (matching `kick()`).
- Fractional durations (`1.5d`, `0.5h`) silently became *permanent* punishments: the relocated
  Kotlin runtime's `toDoubleOrNull` rejects numbers with a decimal point, so the parse fell through
  to the caller's default. Durations are now parsed with `Double.parseDouble`.
- `/checkwarn` and `/warnlist` required permissions that `plugin.yml` never declared, so staff could
  not run them with a permission plugin.
- `/warnlist` printed the wrong usage, and `/warnings` listed two real commands as its own aliases.
- `sql.pool.max_connections` below 3 (which silently disables alt lookups and queued history writes)
  and `min_connections > max_connections` are now warned about at startup.
- `sql.pool.max_lifetime`'s code default (15 minutes) disagreed with the documented value
  (30 minutes).

### Changed
- `plugin.yml` declares `softdepend` for Vault, ProtocolLib, LuckPerms, AuthMe and ServerListPlus, so
  those hooks resolve deterministically.
- New `fail_closed_login` option (default `false`, unchanged behaviour) to reject logins that arrive
  before the plugin finished enabling.
- `version` in `plugin.yml` is expanded from `gradle.properties`, and `BuildConstants` is generated
  by Gradle instead of being hand-maintained (its build timestamp was stale).
- Removed the dead update checker (it could never run), `UpdateUrl`, `JarTimestamp`, `JarTimeHelper`
  and the `/dev/null`-based cleanup task. `update_check` is documented as a no-op in this port.

### Changed (database connection)
- `sql.tls` chooses transport security per driver and is translated into the property the driver
  actually understands: MySQL/MariaDB `sslMode`, PostgreSQL `sslmode`. A TLS property written by hand
  in `sql.options` is never overwritten, and a configuration without `sql.tls` behaves as before.
- The JDBC URL is now built per driver (`SqlConnectionUrl`). `sql.options` is only appended to the URL
  of the chosen driver: the old default `useSSL=true&serverTimezone=UTC` was passed to H2 as part of
  the *database path*, which created a fresh, empty database on every start (`litebans;useSSL=true...`).
  MySQL-only properties are reported and dropped for H2/SQLite instead of silently changing the path.

### Fixed (runtime libraries)
- The shipped pins could not be loaded by a Java 8 server: H2 1.4.197 contains Java 9 class files and
  MariaDB Connector/J 3.1.2 contains Java 11 class files, so both failed with
  `UnsupportedClassVersionError`. H2 is now 1.4.200 (same file format) and MariaDB Connector/J 2.7.12
  (the last line that runs on Java 8). PostgreSQL JDBC moves to 42.7.15 (CVE-2024-1597), sqlite-jdbc
  to 3.46.1.3, and the GeoIP stack from geoip2 2.1.0/jackson 2.4.3 to geoip2 2.17.0 with Jackson
  2.18.2. Every new checksum was taken from the artifact CI downloaded from Maven Central.
  `SECURITY.md` records the review, what was and was not verified, and the bump procedure.
- `config.yml` and the built-in defaults in `Config` had drifted apart; CI now fails when the same URL
  is pinned twice with different checksums.
- `LibraryPins` warns about every `sql.drivers` / `geoip.download.api` entry this release replaced,
  including the MariaDB 3.x driver that cannot load on Java 8, without rewriting the configuration.

### Added
- JUnit 5 test suite, 64 tests: wildcard matching, duration parsing (including fractions), version
  parsing, JDBC URL/TLS construction per driver, an embedded H2 database round trip, the download
  layer (HTTPS-only policy, timeouts, size cap, checksum verification, tar entry extraction, traversal
  safety, no overwrite), build metadata, GeoIP file naming and library-pin warnings.
- A GitHub Actions workflow that builds, tests, validates the Gradle wrapper, publishes the plugin jar
  and rejects new decompiler artifacts. It also proves the build timestamp is regenerated by a second
  build while the configuration cache is reused, that the build leaves the checkout untouched, and
  that every pinned runtime library still matches its checksum and is Java 8 bytecode.
- The Gradle distribution is pinned with `distributionSha256Sum`, and CI verifies the produced jar
  (expanded plugin version, no proxy/Fabric sources, generated build constants present).
- `gradlew` is now executable in the repository (it was committed as mode 100644, so `./gradlew`
  failed with "Permission denied" on every fresh Linux/macOS clone).
- `docs/verification-report.md`: the defects behind this release, what was changed, what was checked,
  and an explicit list of what was *not* verified (no live server, no live database, no GeoIP lookup).
- `NOTICE`: per-component attribution checklist for the vendored libraries.
- `SECURITY.md` (download/integrity model, dependency pins and bump procedure, trust boundaries),
  `THIRD-PARTY.md` (vendored components and required attribution), `CONTRIBUTING.md`, and a README
  that documents the build, the runtime downloads, configuration and troubleshooting.

### License
- Added `LICENSE`: the project is now under the **GNU Affero General Public License v3.0** (verbatim FSF
  text, version 3.0 only). The notice to carry on copies is in `README.md` ("Provenance and licensing"),
  `NOTICE` reflects the decision, and `CONTRIBUTING.md` states that contributions come in under the same
  terms.
- The jar ships the terms with itself: `LICENSE` and `NOTICE` are packaged as `META-INF/LICENSE` and
  `META-INF/NOTICE`, and CI fails if either is missing or if the license is not the AGPL text.
- Two problems the license does not solve are recorded next to it rather than left implicit: the
  upstream rights for a port of a commercial product, and the GPL-incompatible "Good, not Evil" clause
  in the vendored json.org parser (`litebans/lib/json/**`), which must be replaced before AGPL
  distribution is clean.

### Known issues (not addressed here)
- H2 is still on the 1.4.x line: H2 2.x rewrites the database file on first open and cannot read a
  1.4.x database without an export/import step, so moving to it is a migration project.
- `mysql:mysql-connector-java` stays at 8.0.29 (Java 8 bytecode, no known CVE in that version). The
  coordinate was renamed to `com.mysql:mysql-connector-j`; adopting it is a separate change.
- No live Spigot server, database or GeoIP lookup was exercised while preparing this release; the
  claims are backed by unit tests, CI checks on the real jars, and reading the upstream sources.
- The AGPL-3.0 license in `LICENSE` cannot fix upstream rights, and the vendored json.org parser is not
  AGPL-compatible; see `docs/verification-report.md` section E.
- Large parts of `BanCommand`, `SqlStorage` and `SyncManager` remain decompiler output with
  `$VF`/`cast-fix` markers and 10+ levels of nesting; CI only prevents that from getting worse.
- Module discovery still scans the plugin jar and instantiates modules reflectively
  (`ClassLoadDiagnostics`), which is fragile but needs a dedicated change.
