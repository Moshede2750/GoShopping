# Stage 05 Verification Report

Go Shopping 1.0.0 foundation, Minecraft Java 1.21.1, NeoForge 21.1.268, Java 21. The local repository contains the main binary, API Javadoc, sources, module metadata and POM under com.goshopping:goshopping-neoforge:1.0.0. This is a stage build ahead of the full gameplay release.

## Files created

- Gradle wrapper and wrapper properties, .gitattributes, .gitignore, build.gradle, settings.gradle, gradle.properties
- Common Java sources in com.goshopping — GoShopping, EconomyCommands, Admin, Rules, State, Engine, SettingsService, Periods, Items, PlayerStorage and WorldData
- Public com.goshopping.api — Economy and TransactionEvent
- Resources — META-INF/neoforge.mods.toml, pack.mcmeta, assets/goshopping/lang/en_us.json and zh_cn.json
- JUnit — Fixture, EconomyTest, ItemsTest, LocalizationTest, PeriodsTest, SettingsTest and SettlementTest
- NeoForge GameTest — ServerSmoke in the separate gameTest source set
- README.md, CHANGELOG.md, docs/ARCHITECTURE.md, ECONOMY_RULES.md, SETTINGS.md, DATA_SCHEMA.md, COMMANDS.md, API.md, SETTLEMENT_API.md, DECISIONS.md, TESTING.md and this report

Fenestra UI and the supplied prompts were left unchanged. No client, commerce, buyback, request, check-in, Admin Center, screen or custom packet implementation was added.

## Verification commands

From `F:\GPT\GoShopping` using PowerShell and the existing Gradle cache, the following completed successfully.

```powershell
.\gradlew.bat --offline dependencyInsight --dependency fenestraui --configuration compileClasspath createMinecraftArtifacts
.\gradlew.bat --offline test build
.\gradlew.bat --offline test runGameTestServer --continue
.\gradlew.bat --offline clean test build runGameTestServer --no-build-cache
.\gradlew.bat --offline test build runGameTestServer publish
```

The first wrapper attempt could not lock the shared cache inside the sandbox. Authorized cache access resolved it. Intermediate compileJava, test and runGameTestServer runs exposed import collisions, an incorrect test-run DSL call, a test-side NBT accessor, oversized UTF-8 backing buffers and repeat mock identities. The fixes were verified by the subsequent passing builds. The clean build ran the initial 30 JUnit cases. Four additional boundary tests ran in the final build.

| Suite | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| EconomyTest | 9 | 0 | 0 |
| ItemsTest | 4 | 0 | 0 |
| LocalizationTest | 1 | 0 | 0 |
| PeriodsTest | 3 | 0 | 0 |
| SettingsTest | 8 | 0 | 0 |
| SettlementTest | 9 | 0 | 0 |
| ServerSmoke | 1 | 0 | 0 |

The second server launch after the clean build restored two accounts and one retained hold, passed the test and shut down cleanly. The final log had no ERROR entries. Archive inspection confirmed expanded metadata, both languages, Fenestra UI required on both sides in [1.3.0,2.0.0), no embedded Fenestra or test classes and identical SHA-256 for each built and published jar. Main binary SHA-256 is `319A437543F4859FD524D64A6D390F33209B98C9970C4A5095353245C12CF5BB`.

## Acceptance

- Passed — local dependency resolution and common/server initialization.
- Passed — integer balances, account directory and connected playtime, atomic ledger groups, idempotency, audit, reconciliation and calendar utilities.
- Passed — scoped holds, balanced partial capture and release, batch rollback, expiry, recovery, concurrency guard, receipts and post-commit events.
- Passed — typed settings, live edits and revision-checked file import/export. Schema 2 stores settings, accounts, active and retained holds, ledger, claims, audit, supply and request receipts together. See [schema](DATA_SCHEMA.md).
- Passed — exact item components, inventory preflight, offline delivery, no partial claims, command registration, operator access and language key coverage.
- Passed — stage boundaries and required documentation. See [decisions](DECISIONS.md) for the reserve headroom, identity, settings and retention policies.
- Manual — installed-jar multiplayer and integrated play, client language rendering, third-party component compatibility and backup restoration. See [manual steps](TESTING.md). The GameTest development launcher does not exercise those environments. Separate inventory and world saves are not a single crash-atomic disk transaction.

Next is Stage 06 for gameplay backends.
