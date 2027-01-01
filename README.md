<p align="center">
  <img src="assets/ss.png" alt="Skid Solutions Banner" width="350" />
  <br>
  <font size="6"><b>OpenLiteBans</b></font>
  <br>
  <font size="3">by Skid Solutions | port to 1.8.x by SkidderiumX</font>
</p>

---

<p align="center">
  <a href="https://discord.gg/AEwatvnvSf">https://discord.gg/AEwatvnvSf</a>
</p>

---

## What this is

A banning/muting/warning plugin for **Spigot 1.8.9**, built from the deobfuscated LiteBans 2.19.0
bytecode. Punishments live in a shared database, so several servers can enforce the same
bans, and history/alt detection works across all of them.

| | |
|---|---|
| **Server** | Spigot 1.8.9 (Bukkit API 1.8.8-R0.1) |
| **Runtime** | Java 8 |
| **Build** | JDK 17 (emits Java 8 bytecode) |
| **Databases** | H2 (bundled default) · MySQL · MariaDB · PostgreSQL |
| **Output** | `build/libs/litebans-<version>.jar` |

Only the Bukkit/Spigot platform is built. `BungeePlugin`, `VelocityPlugin`, `FabricPlugin`,
`litebans/mixin/**` and `litebans/platform/{bungee,velocity,fabric}/**` are present in the tree but
**excluded from the build** (see `build.gradle.kts`); they target newer Java/Minecraft APIs and are
not compiled, tested or supported here. Do not assume they work.

Reading order for new contributors: `CONTRIBUTING.md` (build, tests, conventions) →
`SECURITY.md` (what is downloaded at runtime and why) → `THIRD-PARTY.md` (vendored code) →
`docs/decompiler-artifacts.md` (which files are still decompiler output).

---

## How to build

### Prerequisites
- **JDK 17+** — the build targets Java 8 bytecode so the jar runs on 1.8.9's JVM.

### Linux / macOS
```bash
./gradlew clean build
```

### Windows
```powershell
.\gradlew.bat clean build
```

Output: `build/libs/litebans-<version>.jar`. Copy it into your server's `plugins/` folder and start
the server.

Common build problems:

* **`Unsupported class file major version`** — you are building with a JDK older than 17. Set
  `JAVA_HOME` or use the Gradle toolchain.
* **Dependency resolution fails** — the build uses the Spigot snapshot repository
  (`hub.spigotmc.org`); a proxy or firewall that blocks it will break the build.
* **`SLF4J` / `NoClassDefFoundError` from an editor** — `libs/ServerListPlus-3.5.0-Universal.jar`
  is a vendored binary dependency. It is committed, but do not rename or move it.

Run the tests with `./gradlew test` (see `CONTRIBUTING.md` for what is covered).

Every push and pull request is built and tested by GitHub Actions
(`.github/workflows/build.yml`): it validates the Gradle wrapper, enforces the pinned Gradle
distribution checksum, runs the tests, checks that no new decompiler artifacts were introduced,
verifies the contents of the produced jar, verifies every pinned runtime library against Maven
Central (checksum + Java 8 bytecode level) and attaches the jar to the run as `litebans-jar`.

---

## First start: things that reach the internet

The plugin does not bundle its database drivers or its GeoIP stack. On first start it downloads
them into `plugins/LiteBans/lib/` and verifies each download against the SHA-256 checksum configured
in `config.yml`:

| Download | Configured in | Verified |
|---|---|---|
| JDBC driver jar | `sql.drivers` | yes, if a checksum is present |
| SnakeYAML jar | hard-coded in `LiteBansCore#loadLibraries` | yes |
| GeoIP API jars + GeoLite2 database | `geoip.download.api`, `geoip.download.db` | yes, if a checksum is present |

Consequences you should know about:

* **Air-gapped or firewalled servers fail to start** unless the jars are placed in
  `plugins/LiteBans/lib/` beforehand. Only HTTPS downloads are permitted.
* Keep the checksums in `sql.drivers` / `geoip.download.api`. Removing one disables verification
  for that jar and the plugin logs a warning.
* The pins that ship in `config.yml` are current and are the newest releases of each library that
  still run on Java 8 (see `SECURITY.md` for the review behind each one and the bump procedure).
  An existing installation keeps its own `config.yml`; the plugin then logs a warning for every entry
  this release replaced instead of editing the file. Delete the old jar from `plugins/LiteBans/lib/`
  after updating an entry — a stored jar is never overwritten.
* `sql.tls` replaces the MySQL-only `useSSL` option. `required` (the shipped default) encrypts without
  validating the certificate, `verify_ca`/`verify_full` validate it, and `preferred` keeps whatever the
  driver does by default. A configuration without `sql.tls` is treated as `preferred`, so upgrading
  never changes the connection mode by itself.

---

## Configuration

| File | Purpose |
|---|---|
| `config.yml` | Everything operational: database, pool, durations, warnings, GeoIP, security |
| `messages.yml` | All user-facing text and the `$placeholders` documented at the top of the file |
| `templates.yml` | Punishment templates (ladders, reason presets) |
| `webhooks.yml` | Discord webhook per punishment type; webhook URLs are credentials |

Notable options to review after installing:

* `sql.tls` — transport security, translated into the property each driver understands (`sslMode`
  for MySQL/MariaDB, `sslmode` for PostgreSQL; H2 and SQLite are local files and are not affected).
  The connection carries credentials, IPs and the full punishment history, so do not set it to
  `disabled` unless the database is on loopback. A TLS property written by hand in `sql.options` is
  never overwritten.
* `sql.pool.max_connections` — keep it at 3 or more. Background work (alt lookups, queued history
  writes) is skipped while the pool is exhausted, and the plugin warns at startup if the pool is too
  small.
* `security.*` — restricts IP addresses to console for `/dupeip`, `/iphistory`, `/ipban` output.
* `fail_closed_login` — reject logins that arrive before the plugin finished enabling (default:
  allow them and log a warning).
* `update_check` — reserved; this port contacts no update server.
* `debug_level` — 1 and 2 write a lot to the console. Debug output never contains webhook tokens,
  but it does contain punishment details.

`/litebans reload` re-reads the configuration, messages and templates. A failed reload leaves the
old configuration active and logs why.

### Permissions and integrations

`plugin.yml` declares `softdepend: [Vault, ProtocolLib, LuckPerms, AuthMe, ServerListPlus]` so those
plugins load first; the Vault permission bridge and the ProtocolLib packet listeners are resolved at
enable time. Without Vault, permission checks fall back to Bukkit's own permissions.

A full permission list is documented inside `plugin.yml` (51 nodes). If you run a permission plugin,
grant the `litebans.*` nodes explicitly — the default `op` values only protect vanilla servers.

---

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| "Ignored AsyncPlayerPreLoginEvent; plugin is not enabled yet!" | The database is slow and a player joined during startup; set `late-bind: true` in `spigot.yml` (or `fail_closed_login: true`). |
| "Database SSL connection support is disabled" | `sql.options` contains `useSSL=false`; MySQL 8 refuses the handshake without TLS. |
| "Access denied for user" | The database, user or grants are wrong; the plugin prints the exact database name it tried. |
| `UnsupportedClassVersionError` mentioning `h2`, `mariadb` or `jackson` | `plugins/LiteBans/lib/` holds a jar from an older pin that a Java 8 server cannot load. Update the entry in `config.yml` to the one shipped in this version and delete the old jar. |
| GeoIP says `geoip.unavailable` | The MaxMind database was not downloaded — check `geoip.download.db` (it needs a license key) and the console for a checksum error. |
| Punishments apply but history/alts do not update | `sql.pool.max_connections` is below 3, or the pool is exhausted. |
| A changed message does not show up | Run `/litebans reload`; if `messages.yml` is invalid the plugin keeps the old file and logs the parse error. |

---

## Provenance and licensing

This repository contains deobfuscated bytecode of LiteBans 2.19.0 (a commercial plugin), adapted for
Spigot 1.8.9. Artifacts of that origin are visible throughout: decompiler markers (`$VF`, `cast-fix`),
numeric method suffixes (`getString2`, `handleString3`) and `varN` identifiers.

**There is no LICENSE file in this repository yet.** Before redistributing or accepting outside
contributions, the maintainer needs to state the terms under which this code may be used, and how it
relates to upstream LiteBans. `THIRD-PARTY.md` lists the Apache-2.0 components that are vendored with
their file headers stripped, and `NOTICE` is the per-component attribution checklist: it names each
upstream project and license and marks every copyright line that still has to be copied from the
upstream release. Nothing in this tree asserts a license it cannot support, and builds should not be
treated as redistributable until that decision is made.
