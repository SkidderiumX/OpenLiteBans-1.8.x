# Contributing

## Before you start

Read `README.md` (what is built and what is not) and `SECURITY.md` (the download/integrity model).
The source is deobfuscated bytecode: expect `varN` locals, overloads with numeric suffixes and
decompiler markers. That is the state of the tree, not a style you should copy.

## Build and test

```bash
./gradlew build      # compiles, runs tests, produces build/libs/litebans-<version>.jar
./gradlew test       # tests only
./gradlew clean      # remove build/
```

Requirements: JDK 17 (the build emits Java 8 bytecode). `gradle.properties` holds `version` and
`databaseBuild`; `plugin.yml` and the generated `BuildConstants` take their version from there, so
**do not hard-code the version anywhere**.

`BuildConstants` is generated into `build/generated/sources/buildConstants` by the
`generateBuildConstants` task and is intentionally not committed. IDEs must run the Gradle build (or
that task) before they will resolve `litebans.update.BuildConstants`.

## Tests

Yes, please. The pure logic is where a silent regression bans the wrong player, and it is cheap to
test because it has no Bukkit dependencies:

* `litebans.punishment.WildcardPattern` — SQL LIKE semantics for wildcard IP bans
* `litebans.punishment.DurationParser` / `DurationUnit` — `/ban 7d`, `1.5h`, `permanent`
* `litebans.update.VersionParser` / `Version` — server version gating
* `litebans.punishment.ServerScopeParser` — server scopes (`global`, `local`, `server:<name>`)
* `litebans.database.SqlString` / `SqlWhereBuilder` — SQL building and parameter binding
* `litebans.database.migration.*` — schema migrations (needs an H2 fixture)
* `litebans.database.SqlConnectionUrl` — the JDBC URL and TLS property of each driver; the regression
  here is a MySQL-only property being appended to an H2 path and silently creating a new database
* `litebans.database.H2DatabaseTest` — an embedded H2 round trip through the real URL builder
* `litebans.update.Updater` — the download layer, driven by a local `com.sun.net.httpserver`: HTTPS-only
  policy, timeouts, size cap, checksum before publish, tar entry extraction, traversal safety and
  "never overwrite an existing file"
* `litebans.update.LibraryPins` / `BuildInfo` / `GeoIpDownloader` — which pins are reported as
  outdated, the shape of the build metadata, and the name a downloaded jar is stored under

Tests live in `src/test/java` and run on the JUnit 5 platform. If a change touches persistence, add
an integration test against H2 rather than relying on a manual run against a production database.

## License of contributions

This project is licensed under the GNU Affero General Public License v3.0 (`LICENSE`). By opening a
pull request you agree that your contribution is licensed under the same terms (inbound = outbound);
there is no separate CLA. Do not paste code from a project whose license you cannot comply with — in
particular, nothing that is GPL-incompatible (see the note about `litebans/lib/json` in
`THIRD-PARTY.md`).

## Conventions

* Target **Java 8** language level (`options.release = 8`). No `var`, records, `List.of`, text blocks
  or Java 9+ APIs in `src/main/java`.
* Do not bump a runtime library pin without running
  `python3 .github/scripts/verify_libraries.py --urls <url>`: CI rejects a pinned jar whose classes are
  newer than Java 8 (multi-release `META-INF/versions/**` and `module-info.class` are ignored, because
  a Java 8 JVM never reads them). See `SECURITY.md` for the full procedure.
* Keep the public API (`litebans.api.*`) source- and behaviour-compatible: other plugins compile
  against it.
* **Do not add decompiler artifacts.** CI counts `$VF` and `cast-fix` markers and fails if either
  number grows (`.github/decompiler-baseline.txt`). When you clean some up, lower the baseline in the
  same commit. `docs/decompiler-artifacts.md` lists every file that still has markers, so that is the
  place to start a cleanup.
* Prefer fixing the pattern over copying it: new code should use plain `try/finally`, typed casts and
  real exceptions rather than `Unreachable.rethrow(...)` wrappers.
* Never touch the database from the server thread; use `platform.runAsync`/`Queue` and hand results
  back with `platform.runSync`.
* Anything that runs a command, sends a message or kicks a player must be on the primary thread
  (`BukkitSender` shows the pattern).

## Landmines in this tree

A few things look like ordinary Java but are not. They have cost real debugging time:

* **The relocated Kotlin runtime cannot parse decimals.** `litebans.lib.kotlin` is a copy of the
  Kotlin stdlib under `litebans.lib`, and its `String.toDoubleOrNull()` (`StringsKt.getDouble`)
  rejects any number containing a decimal point: `"1.5"` is reported as not-a-number. Use
  `DurationParser.parseDoubleOrNull` (which uses `Double.parseDouble`) for anything that can be
  fractional, and note that `"1.5d"` used to silently become a *permanent* punishment because of
  this.
* **`java` is shadowed in `build.gradle.kts`.** `java.time.Instant` resolves `java` to the `java { }`
  extension, not the JDK package (the build script fails to compile with "Unresolved reference
  'time'"). Import JDK classes at the top of the script instead.
* **`litebans.util.Unused1` is not unused.** It is the lookup class for the `reset(AtomicLong)`
  method handle in `ResetCounterFunction`, so deleting it breaks that class.
* **`litebans.util.Unreachable`** exists to satisfy javac where the decompiled flow analysis proves a
  branch cannot be reached. Prefer restructuring the method to adding call sites.
* **`PlatformDetector.isFlag2/3/4`** are capability probes, not feature flags: chat components
  available, Folia detected (no primary thread), `AsyncPlayerPreLoginEvent#kickMessage` available.
  Several scheduling paths depend on them.
* **Modules are discovered by reflecting over the plugin jar** (`ClassLoadDiagnostics`), so a new
  class in a module package can be instantiated or ignored depending on its supertype. Check how
  `LiteBansLifecycle` builds its module list before adding one.

## Commit messages

Explain *why*, not just what. If a change is behaviour-visible (a default, a permission node, a
message), say so and mention the migration for existing installations. Keep unrelated refactors out of
functional fixes so that a reviewer can see the behaviour change.

## Do not

* Do not add `TrustAllHostnameVerifier`-style TLS bypasses, or download anything over plain HTTP.
* Do not add runtime downloads without a pinned SHA-256 checksum.
* Do not commit new binaries (jars, images) unless there is no alternative; if there is, document the
  provenance in `THIRD-PARTY.md`.
* Do not commit a `config.yml`/`messages.yml` that has been generated from a production server.
