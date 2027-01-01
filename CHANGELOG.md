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

### Added
- JUnit 5 test suite (wildcard matching, duration parsing including fractions, version parsing) and a
  GitHub Actions workflow that builds, tests, validates the Gradle wrapper, publishes the plugin jar
  and rejects new decompiler artifacts.
- The Gradle distribution is pinned with `distributionSha256Sum`, and CI verifies the produced jar
  (expanded plugin version, no proxy/Fabric sources, generated build constants present).
- `gradlew` is now executable in the repository (it was committed as mode 100644, so `./gradlew`
  failed with "Permission denied" on every fresh Linux/macOS clone).
- `SECURITY.md` (download/integrity model, dependency pins and bump procedure, trust boundaries),
  `THIRD-PARTY.md` (vendored components and required attribution), `CONTRIBUTING.md`, and a README
  that documents the build, the runtime downloads, configuration and troubleshooting.

### Known issues (not addressed here)
- The pinned runtime dependencies are old (H2 1.4.197, sqlite-jdbc 3.8.11.1, pgjdbc 42.4.0,
  jackson-databind 2.4.3). See `SECURITY.md` for why bumping them needs checksum verification and a
  database migration.
- No `LICENSE` file yet; see `README.md` (Provenance and licensing) and `THIRD-PARTY.md`.
- Large parts of `BanCommand`, `SqlStorage` and `SyncManager` remain decompiler output with
  `$VF`/`cast-fix` markers and 10+ levels of nesting; CI only prevents that from getting worse.
- Module discovery still scans the plugin jar and instantiates modules reflectively
  (`ClassLoadDiagnostics`), which is fragile but needs a dedicated change.
