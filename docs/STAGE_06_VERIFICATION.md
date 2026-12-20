# Stage 06 Verification Report

Go Shopping (去购物) 1.0.0 · Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21 · Fenestra UI (窗格 UI) 1.3.0

The server gameplay build was published to the workspace Maven repository at `com.goshopping:goshopping-neoforge:1.0.0`. This updates the Stage 05 publication at the same coordinates. No external release was made.

## Files

Relative to `F:\GPT\GoShopping`, Java names below refer to the com.goshopping package.

- Added main classes Catalog, CheckIn, ContentFile, Fees, GameCodec, GameData, Gameplay, Market, Operations, OperatorCommands, Policy, api.GameplayEvent and api.MarketView.
- Extended EconomyCommands, Engine, GoShopping, Items, PlayerStorage, SettingsService, State, WorldData and api.Economy. The Stage 05 public methods, settlement API, transaction event, existing commands and JUnit tests remain available.
- Added src/main/resources/goshopping-defaults.json. Updated assets/goshopping/lang/en_us.json and zh_cn.json.
- Added CatalogTest, GameFixture, GameplayIntegrationTest, MarketTest and SafetyTest. Extended the separate ServerSmoke GameTest.
- Updated README.md, CHANGELOG.md and docs/API.md, ARCHITECTURE.md, COMMANDS.md, DATA_SCHEMA.md, DECISIONS.md, ECONOMY_RULES.md, SETTINGS.md and TESTING.md. Added docs/CONTENT_MANAGEMENT.md, MODERATION.md and this report.

Fenestra UI, the UI decision, prompts and Gradle project setup were unchanged. No client entry point, menu, payload or screen was added.

## Commands and results

Run in PowerShell from the Go Shopping project directory. The wrapper needed access to the shared Gradle cache in C:\gh. The initial sandboxed version check could not open the lock. The authorized retry succeeded with Gradle 9.9.2 and Java 21.0.12.

```powershell
.\gradlew.bat --offline --version
.\gradlew.bat --offline compileJava
.\gradlew.bat --offline test build runGameTestServer --continue
.\gradlew.bat --offline test
.\gradlew.bat --offline runGameTestServer
.\gradlew.bat --offline test runGameTestServer --continue
.\gradlew.bat --offline clean test build runGameTestServer --no-build-cache
.\gradlew.bat --offline test build runGameTestServer publish
```

All listed commands passed on their final runs. Intermediate test runs identified an ambiguous DUPLICATE enum import in CatalogTest and seven failures from settings validation moving fields before audit access. Qualified enum references and validation on a copy fixed those failures. The clean run executed 15 tasks. The publication run reused the up-to-date JUnit results and ran the physical SERVER GameTest again. The second launch loaded two accounts and one retained hold. Final in-test reconciliation reported 270 available, 280 minted, 10 burned, zero remaining reserves and zero discrepancy. The final server log had no ERROR entries.

| Suite | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| EconomyTest | 9 | 0 | 0 |
| ItemsTest | 4 | 0 | 0 |
| LocalizationTest | 1 | 0 | 0 |
| PeriodsTest | 3 | 0 | 0 |
| SettingsTest | 8 | 0 | 0 |
| SettlementTest | 9 | 0 | 0 |
| CatalogTest | 6 | 0 | 0 |
| GameplayIntegrationTest | 7 | 0 | 0 |
| MarketTest | 8 | 0 | 0 |
| SafetyTest | 7 | 0 | 0 |
| **JUnit total** | **62** | **0** | **0** |
| ServerSmoke per launch | 1 | 0 | 0 |

PowerShell XML inspection confirmed suite counts and zero errors. ZIP inspection checked expanded metadata, required dependency range [1.3.0,2.0.0), defaults, API classes and both languages. The main jar had no embedded Fenestra or test classes and no references in its class files to Minecraft or NeoForge client packages or Fenestra internals. Get-FileHash SHA256 comparisons matched all three build/libs jars to the copies in the sibling maven-repo.

| Jar | SHA-256 |
| --- | --- |
| Main | `90C9EA07B35F1FD90147E19FF99929C6524DE1F6A7ECD5286E537DA8A7107C43` |
| Sources | `7B31B475F0A795D1588B7E00CB812618265BE4FE51CB125A86109CD26668AA9D` |
| Javadoc | `C1885C6BCA2A31B423A4CD4BF1ACA167DD9D74B824CEDC16D46E8B30B970F665` |

## Acceptance and decisions

| Area | Result |
| --- | --- |
| Existing foundation and server separation | Passed regression, dedicated server startup, save and reload |
| System shop, buyback and versioned daily definitions | Passed CRUD, permissions, revision, import, component, quota, stock and live edit checks |
| Player shops and market | Passed ownership, pause/resume, edit, sale, expiry, return and deletion checks |
| Requests and reserves | Passed partial and full fulfillment, cancel, expiry, ownership, offline delivery, stale inventory and headroom checks |
| Money and items | Passed rounding and overflow tests plus a deterministic 400-step conservation test with holds, mixed trades and reloads |
| Calendar, rewards and anti-alt | Passed DST, streak, rollback, eligibility, allowlist, failed delivery and persistence checks |
| Policy, reports and moderation | Passed normalization, private submission, deduplication, rate, review, lock, return, authorization and audit checks |
| Operations and integrations | Passed overview, reserve groups, cache invalidation through commits, notification retention, event isolation, localized key and operator smoke checks |
| Scope | Server services and administrative commands only. Stage 07 owns player networking and screens |

[Decisions](DECISIONS.md) cover the preserved storage boundary, independent moderation locks, literal term matching, request refund headroom, separate runtime stock and counters, bounded retention and eligibility. [Content management](CONTENT_MANAGEMENT.md) documents seed and exchange semantics.

Gross is price × quantity. Independently floor each gross × basis points / 10000. Debit gross plus buyer fee and credit gross minus seller tax. Burn both charges. Requests reserve gross and have no buyer surcharge. Defaults are zero listing fee, zero buyer fee and 250 basis points seller tax for either trade. System purchases burn gross. Buyback and monetary rewards mint. Supply equals balances + active holds + request reserves. Pending money is zero because refund headroom is protected. Quantities held for return stay in listing escrow.

Defaults include seven-day listings and requests, UTC, three shops, 64 seller lots, 32 lots per shop, 16 open requests and 1024 items subject to stack limits. Anti-alt checks default off with age and play thresholds of 86400 and 3600 seconds. See [settings](SETTINGS.md) for all bounds. The [schema](DATA_SCHEMA.md) reader accepts Stage 05 schema 2 and its legacy schema 1. First gameplay initialization adds the versioned gameplay section and writes schema 3 on save. Back up before upgrading.

## Remaining manual checks

GameTest uses a development server and embedded player. Installed-jar dedicated and integrated multiplayer, third-party component compatibility, production backup restoration and interactive bilingual display remain manual. Follow the [QA steps](TESTING.md) on a copy of the world. Inventory and world data save separately, so an abrupt crash between those writes requires consistent backup recovery. The age and playtime policy is a deterrent and cannot establish account linkage.

Next is Stage 07, the network protocol and complete player and Admin Center UI on Fenestra UI, using the recorded Marketplace Storefront direction with Light as default.
