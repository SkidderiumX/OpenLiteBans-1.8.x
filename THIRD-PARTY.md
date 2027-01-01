# Third-party code and assets

This repository is built from deobfuscated LiteBans 2.19.0 bytecode. Several third-party libraries
are **vendored as source** under `src/main/java/litebans/lib/` so that they can be relocated into the
`litebans.lib` package and shipped inside the plugin jar. Their original file headers were removed by
the deobfuscation/relocation step, which means the attribution required by their licenses is
currently missing from the tree.

| Location | Component | Upstream license |
|---|---|---|
| `src/main/java/litebans/lib/hikari/**` | HikariCP connection pool | Apache-2.0 |
| `src/main/java/litebans/lib/compress/**` | Apache Commons Compress (tar/zip/arj/…) | Apache-2.0 |
| `src/main/java/litebans/lib/json/**` | JSON parser/objects (json.org style) | MIT-style |
| `src/main/java/litebans/lib/kotlin/**` | Kotlin standard library subset | Apache-2.0 |

**Action required:** restore the per-file headers (or ship the upstream `LICENSE`/`NOTICE` texts)
with the upstream copyright lines. Apache-2.0 in particular requires that recipients are given a copy
of the license and that notices are preserved.

The project itself is now licensed under the **GNU Affero General Public License v3.0** (`LICENSE`).
That does not solve the attribution gap above, and it raises one specific problem: the json.org
implementation in `litebans/lib/json/**` carries the extra clause "The Software shall be used for
Good, not Evil", which the FSF considers non-free and which is therefore **not AGPL-compatible**.
Replacing it with a permissively licensed JSON parser (or obtaining the author's clarification) is a
prerequisite for distributing this project under the AGPL. The Apache-2.0 components are compatible
with GPLv3-family licenses.

`NOTICE` in the repository root is the working checklist: it lists every component, its upstream URL
and license, and marks each copyright line as "to be restored from upstream". The lines were **not**
reconstructed from memory — a guessed copyright holder is not attribution. Filling them in from the
upstream releases, and deciding the license of this port, are maintainer decisions that block
redistribution; nothing in this tree pretends otherwise.

## Binary and non-code assets

| Path | What | Notes |
|---|---|---|
| `libs/ServerListPlus-3.5.0-Universal.jar` | Compile-only dependency used by `litebans.hook.ServerListPlusBanProvider` | Not published to a public Maven repository, hence vendored. Provenance and license must be documented before redistribution. |
| `assets/*.jpg`, `assets/*.png` | README decoration (~1.6 MB) | Includes decompilation screenshots; keep out of the jar. |

## Runtime downloads (not vendored)

The plugin downloads JDBC drivers, SnakeYAML, the MaxMind GeoIP2 libraries and the GeoLite2 Country
database at first start, with checksums pinned in `config.yml`. Those artifacts are not distributed
with this repository; `SECURITY.md` documents the current pins (and why each one was chosen),
`NOTICE` lists their licenses and the GeoLite2 attribution requirement, and `.github/scripts/verify_libraries.py`
re-checks every pin against Maven Central on every build. The GeoLite2
database is subject to MaxMind's own license (including its attribution requirements).
