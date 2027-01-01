# Verification report

Scope: the review and repair pass behind pull request #1 on
`SkidderiumX/OpenLiteBans-1.8.x`. Everything below is backed by a specific artefact — a test, a CI
step, or a log — and the ones that are not are listed as such rather than implied.

Build of record: `Build / Build and test` on the branch head, all steps green (run `53135588169` and
later). The local sandbox used for this work has **no JVM**, so every compile, test run and bytecode
inspection quoted here was produced by CI, not locally.

---

## A. What was broken

| # | Defect | Effect |
|---|---|---|
| A1 | `sql.options` (default `useSSL=true&serverTimezone=UTC`) was appended to every JDBC URL, including H2's | H2 read `&serverTimezone=UTC` as part of the **database path**, so a fresh, empty `litebans;useSSL=true&serverTimezone=UTC.mv.db` was created and the existing database was ignored. This is the likely cause of "my bans disappeared / empty banlist after update". |
| A2 | TLS was expressed as a MySQL-only `useSSL` string, passed to every driver | PostgreSQL, MariaDB and H2 got a property they do not define; there was no way to require or verify TLS, and the plugin only *warned* about cleartext. |
| A3 | Shipped pins could not run on Java 8: H2 1.4.197 = Java 9 class files, MariaDB Connector/J 3.1.2 = Java 11 class files | `UnsupportedClassVersionError` on a 1.8.8 server before the database connection was even attempted — with the **default** driver. |
| A4 | `Updater` (download path) used a trust-all host name verifier, no timeouts, no size cap, wrote partial files, wrote the GeoLite2 `.tar.gz` straight into the `.mmdb` file, and repaired mismatched checksums by rewriting config | Downloaded jars are loaded as code; any of these is a code-execution or a silent-corruption bug. |
| A5 | Build timestamp was a compile-time constant (and stale) | `/litebans version` and bug reports carried the wrong build time; touching the constant recompiled the world. |
| A6 | Missing GeoIP jars/database aborted setup with a stack trace; stale jars stayed in the classpath | No GeoIP, no diagnostic. |
| A7 | Vendored Apache-2.0 components with stripped headers, no `NOTICE`, no `LICENSE` | Redistribution is not permitted in this state; see section D. |

## B. What was changed

**Database (A1, A2)** — new `litebans.database.SqlConnectionUrl` builds the URL per driver:
H2/SQLite get a file URL and **no** connection properties; MySQL/MariaDB/PostgreSQL get their own URL
plus `sslMode`/`sslmode` derived from the new `sql.tls` option (`disabled` / `preferred` / `required` /
`verify_ca` / `verify_full`). `sql.options` is only appended for the chosen driver, properties that
belong to another driver are reported and dropped, and a TLS property written by hand in
`sql.options` is never overwritten. `sql.tls` missing (every existing configuration) means `preferred`,
i.e. the driver's own default — no silent change on upgrade. `DatabaseManager` warns when TLS is off
and when a connection fails in a way that suggests a TLS mismatch.

**Runtime libraries (A3)** — pins replaced with the newest releases that still load on Java 8:

| Artifact | before | after |
|---|---|---|
| `com.h2database:h2` | 1.4.197 | 1.4.200 |
| `org.mariadb.jdbc:mariadb-java-client` | 3.1.2 | 2.7.12 |
| `org.postgresql:postgresql` | 42.4.0 | 42.7.15 (CVE-2024-1597) |
| `org.xerial:sqlite-jdbc` | 3.8.11.1 | 3.46.1.3 |
| `com.maxmind.geoip2:geoip2` + `maxmind-db` | 2.1.0 / 1.0.0 | 2.17.0 / 2.1.0 |
| `jackson-databind` / `-core` / `-annotations` | 2.4.3 | 2.18.2 |
| `mysql:mysql-connector-java` | 8.0.29 | unchanged (already Java 8, no known CVE) |

Every SHA-256 was computed by CI from the artifact Maven Central served, never from memory, and every
jar was checked for its Java 8 class-file level. `config.yml` and the built-in defaults in `Config` are
byte-identical again, and CI fails if they drift.

**Downloads (A4, A6)** — `Updater` is now the only download path: HTTPS-only, 15s/30s timeouts, 64 MB
cap, unique temporary file that is always deleted, checksum verified **before** the atomic move,
existing files never replaced or deleted, `.tar.gz` entries extracted by basename (no traversal, the
archive itself is never written to the destination). A jar whose pin no longer matches is renamed to
`<name>.mismatch` and skipped instead of being deleted or silently re-downloaded. `GeoIpDownloader`
reports the exact `config.yml` line to fix, keeps existing jars, and continues without GeoIP when the
database is unavailable. `LibraryPins` warns about every pin this release replaced — including the
MariaDB 3.x driver that cannot load on Java 8 — without editing the configuration.

**Build metadata (A5)** — `BuildConstants` (version, database build number) is generated and stable;
the build timestamp is generated into `litebans-build.properties` on every build, read at **execution**
time so a reused configuration cache cannot replay a stale value, and nothing generated is committed.

## C. What was checked

* **64 tests** (was 21): JDBC URL/TLS matrix per driver (15), embedded H2 round trip through the real
  URL builder (3), download layer against a local `com.sun.net.httpserver` (12), pin warnings (7),
  build metadata (3), GeoIP file naming (3), plus the pre-existing wildcard, duration and version tests
  (21), all still passing and unmodified in behaviour.
* **CI** (`./gradlew clean build`): wrapper validation, build-cache/Gradle-checksum enforcement, jar
  inspection (version expanded, no proxy/Fabric/mixin/test classes, generated constants present, no
  bundled runtime artefact), build-timestamp regeneration across two builds with configuration-cache
  reuse, clean-checkout check, and the pin verification against Maven Central (checksum + Java 8
  bytecode) for all 11 pinned jars including the hardcoded SnakeYAML pin.
* **Decompiler ratchet** unchanged: no new `$VF`/`cast-fix` markers.

## D. What is *not* established (read this before deploying)

1. **No live server and no live database were used.** No Spigot/Paper 1.8.8 instance was started, no
   MySQL/MariaDB/PostgreSQL server was contacted, no GeoLite2 lookup was executed. The H2 path is
   covered by an embedded H2 test; the network drivers are covered at the URL/property level only.
2. **H2 1.4.197 → 1.4.200** is a patch release with an unchanged database format; existing databases
   should open unchanged, but that was not verified against a real 1.4.197 database file.
3. **H2 2.x is deliberately not adopted**: it rewrites the database file on first open and cannot read
   a 1.4.x database without an export/import. That is a migration, not a pin bump.
4. **MariaDB Connector/J 2.7.12** is a step *down* in major version. It is the last line compiled for
   Java 8, which is the runtime this plugin targets; the alternative was a driver that cannot load at
   all. If the project ever requires Java 11 servers, this decision should be revisited together with
   the target platform.
5. **geoip2 2.17.0** is still driven reflectively (`DatabaseReader$Builder`, `country`, `getCountry`,
   `getName`); those members exist in 2.17.0 and the loader keeps a fallback path, but a real
   `GeoLite2-Country.mmdb` lookup was not run.
6. **Java 8 bytecode** is proven for the pinned jars and for the plugin's own classes, not for the
   runtime behaviour under a 1.8.8 server. Bukkit API compatibility is "compiles against 1.8.8-R0.1
   and links only to it" plus the existing reflection-based hooks; that is not the same as a live run.
7. **A real Bukkit server is required** for anything that touches scheduling, commands, permissions or
   the pre-login path. The main-thread fixes in this branch were reasoned from the code and are not
   covered by an integration test.

## E. Licensing

The maintainer selected the **GNU Affero General Public License v3.0**; `LICENSE` contains the verbatim
FSF text (34,020 bytes, SHA-256 `d8a6cc31abc16b6748c7a21f21611f5a1ec33f67d22ca23d7da1c19b95496bee`),
and the "how to apply" notice is in `README.md` ("Provenance and licensing"). This decision was made by
the maintainer, not inferred here — the earlier revision of this report recorded that no license existed
because none can be established from the sources alone.

Adding a license file settles what this project *claims*; three things it cannot settle, all of which
still need a human decision:

1. **Upstream rights.** Most of this tree is derived from the commercial LiteBans 2.19.0. The AGPL grants
   only the rights the licensor holds, so publishing builds under it assumes the maintainer is entitled
   to license this adaptation. That is a legal question, not a code question.
2. **The json.org clause.** `src/main/java/litebans/lib/json/**` is licensed MIT-style *plus* "The
   Software shall be used for Good, not Evil". The FSF treats that as a non-free use restriction, which
   makes it incompatible with the AGPL; the vendored parser has to be replaced (or the clause clarified
   by its author) before AGPL-licensed distribution is clean.
3. **Attribution.** `NOTICE` remains the working checklist: every vendored component with its upstream
   URL and license, and every copyright line marked "to be restored from upstream" rather than guessed.
   Apache-2.0's notice requirement is met by shipping those notices, not by the license change.

The Apache-2.0 components (HikariCP, Commons Compress, Kotlin runtime) combine with the AGPL without
difficulty. The runtime-downloaded dependencies (MySQL connector GPL-2.0-with-FOSS-exception, MariaDB
LGPL-2.1, H2 MPL/EPL, PostgreSQL BSD, SQLite/Jackson/MaxMind Apache-2.0, SnakeYAML Apache-2.0) are not
distributed with this repository, so they do not constrain its license.

Secondary blockers/decisions:

* **Server-side TLS**: `sql.tls` defaults to `required` for fresh installations and behaves as
  `preferred` for existing ones. If the maintainer prefers cleartext-by-default compatibility over
  encryption-by-default, that is a one-line default change plus a docs edit.
* **MariaDB 2.7.x vs 3.x**: keeping the Java 8 target keeps 2.7.x; dropping Java 8 unlocks 3.x.
* **`com.mysql:mysql-connector-j`**: the coordinate rename is not adopted (8.0.29 is Java 8 and has no
  known CVE), and would need the same pin procedure.

## F. How to verify this yourself

```bash
./gradlew clean build          # 64 tests, Java 8 bytecode, plugin jar in build/libs
unzip -p build/libs/litebans-*.jar litebans-build.properties   # today's build timestamp
python3 .github/scripts/verify_libraries.py                    # every pin vs Maven Central
python3 .github/scripts/verify_libraries.py --urls <jar-url>   # SHA-256 + Java level of a candidate
```

Then, on a **copy** of a production setup: start a 1.8.8 server against your database, confirm
`/litebans`, `/banlist`, one alt lookup and a restart, and check the console for the pin warnings this
release emits for replaced entries. Report anything that differs from this document; that is the gap
between "verified by CI" and "verified on your server".
