# Decompiler artifacts (cleanup roadmap)

The source is decompiled bytecode. Two markers survive in it:

* `/* $VF */` — a recovered variable frame; the surrounding code usually cannot be represented in
  plain Java (overlapping local variable scopes, `goto`-style flow), so methods carrying them are the
  hardest to read and the most likely to hide a bug.
* `/* cast-fix */` — the decompiler inserted a cast to satisfy its own type inference. Some of these are
  redundant, some are load-bearing; each one needs a look before it is removed.

CI (`.github/workflows/build.yml`) fails if either count grows, using the baseline in
`.github/decompiler-baseline.txt`. Lower the baseline in the same commit that removes markers.

Current totals: **37** `$VF` markers and **43** `cast-fix` markers in 53 files.

| $VF | cast-fix | lines | file |
| ---: | ---: | ---: | --- |
| 0 | 11 | 1350 | `litebans/config/Config.java` |
| 6 | 3 | 1620 | `litebans/sync/SyncManager.java` |
| 0 | 5 | 148 | `litebans/command/CommandPermissionMapper.java` |
| 0 | 2 | 192 | `litebans/webhook/WebhookEmbedBuilder.java` |
| 0 | 2 | 438 | `litebans/punishment/DupeIpLookup.java` |
| 0 | 2 | 217 | `litebans/platform/bukkit/BukkitCommandRegistry.java` |
| 0 | 2 | 336 | `litebans/lib/compress/archivers/zip/ZipArchiveEntry.java` |
| 0 | 2 | 354 | `litebans/command/CommandAliases.java` |
| 1 | 0 | 25 | `litebans/webhook/WebhookManagerWhenMappings.java` |
| 1 | 0 | 231 | `litebans/webhook/DiscordWebhookSender.java` |
| 1 | 0 | 57 | `litebans/util/SoftLazy.java` |
| 1 | 0 | 125 | `litebans/sync/SyncManagerWhenMappings.java` |
| 1 | 0 | 27 | `litebans/punishment/ResetCounterFunction.java` |
| 1 | 0 | 28 | `litebans/punishment/PunishmentRequestWhenMappings2.java` |
| 1 | 0 | 48 | `litebans/punishment/PunishmentRequestWhenMappings.java` |
| 1 | 0 | 33 | `litebans/punishment/PunishmentNotifierWhenMappings.java` |
| 1 | 0 | 33 | `litebans/punishment/PunishmentLimitsWhenMappings.java` |
| 1 | 0 | 38 | `litebans/punishment/PunishmentEntryWhenMappings.java` |
| 1 | 0 | 28 | `litebans/punishment/HistoryPaginatorWhenMappings.java` |
| 1 | 0 | 73 | `litebans/punishment/FlagWhenMappings.java` |
| 1 | 0 | 48 | `litebans/punishment/FlagCompanionWhenMappings.java` |
| 1 | 0 | 33 | `litebans/punishment/EntryPlaceholdersWhenMappings.java` |
| 1 | 0 | 48 | `litebans/punishment/DurationUnitWhenMappings.java` |
| 1 | 0 | 23 | `litebans/punishment/BanMuteLimitsWhenMappings.java` |
| 1 | 0 | 67 | `litebans/lib/kotlin/SynchronizedLazyImpl.java` |
| 1 | 0 | 28 | `litebans/lib/kotlin/LazyKtWhenMappings.java` |
| 1 | 0 | 6 | `litebans/lib/hikari/PoolBaseHelper.java` |
| 1 | 0 | 6 | `litebans/lib/hikari/HikariPoolHelper.java` |
| 1 | 0 | 6 | `litebans/lib/compress/archivers/zip/ExtraFieldParsingModeHelper.java` |
| 1 | 0 | 24 | `litebans/lib/compress/archivers/dump/TapeInputStreamWhenMappings.java` |
| 1 | 0 | 33 | `litebans/database/TableWhenMappings.java` |
| 1 | 0 | 30 | `litebans/database/SelectQueryWhenMappings.java` |
| 1 | 0 | 2320 | `litebans/database/DatabaseManager.java` |
| 1 | 0 | 25 | `litebans/core/NotificationManagerWhenMappings.java` |
| 1 | 0 | 20 | `litebans/core/CoreWhenMappings.java` |
| 1 | 0 | 31 | `litebans/config/MessageWhenMappings.java` |
| 1 | 0 | 35 | `litebans/command/BanCommandWhenMappings.java` |
| 1 | 0 | 19 | `litebans/chat/VersionedComponentSerializerWhenMappings.java` |
| 1 | 0 | 42 | `litebans/chat/JsonComponentWhenMappings.java` |
| 0 | 1 | 31 | `litebans/util/ChunkSplitter.java` |
| 0 | 1 | 1351 | `litebans/punishment/PunishmentRequest.java` |
| 0 | 1 | 302 | `litebans/platform/velocity/VelocityCommandRegistry.java` |
| 0 | 1 | 360 | `litebans/platform/bungee/BungeeCommandRegistry.java` |
| 0 | 1 | 44 | `litebans/platform/bukkit/BukkitOnlinePlayers.java` |
| 0 | 1 | 17 | `litebans/platform/PlatformDefaults.java` |
| 0 | 1 | 336 | `litebans/platform/ClassLoadDiagnostics.java` |
| 0 | 1 | 178 | `litebans/lib/compress/archivers/zip/ExtraFieldUtils.java` |
| 0 | 1 | 131 | `litebans/lib/compress/archivers/ArchiveStreamFactory.java` |
| 0 | 1 | 211 | `litebans/geoip/GeoIp.java` |
| 0 | 1 | 1636 | `litebans/core/LiteBansCore.java` |
| 0 | 1 | 1874 | `litebans/command/BanCommand.java` |
| 0 | 1 | 214 | `litebans/chat/TextComponent.java` |
| 0 | 1 | 564 | `litebans/chat/JsonMessageParser.java` |

Suggested order: the files whose markers sit in *punishment application* and *sync* code first
(`SyncManager`, `PunishmentRequest`, `BanCommand`, `SqlStorage`), because a misread condition there
bans the wrong player. Cosmetic markers in rendering/formatting code can wait.

`litebans.util.Unused1` looks like dead code but is load-bearing: `ResetCounterFunction` passes it as
the lookup class for a `reset(AtomicLong)` method handle, so it must not be deleted.

`litebans.util.Unreachable` exists to satisfy javac where the decompiled flow analysis proves a
`return` is unreachable; it wraps the exception in an `AssertionError`. Prefer restructuring the
method over adding new call sites.
