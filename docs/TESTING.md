# Verification

Run from the project root with Java 21. On Windows substitute `.\gradlew.bat` for `./gradlew`. Use `--offline` with a provisioned cache.

```sh
./gradlew dependencyInsight --dependency fenestraui --configuration compileClasspath
./gradlew clean test build runGameTestServer --no-build-cache
./gradlew test build runGameTestServer
```

The first command must select com.fenestra:fenestraui-neoforge:1.3.1 from the workspace Maven repository in `../maven-repo`. Build creates the main jar, sources and API Javadoc. Publish updates the local Maven repository. Check `build/reports/tests/test/index.html`, `build/test-results/test` and `build/server-test/logs/latest.log`.

## Storefront interaction checks

Publish Fenestra UI 1.3.1 to the workspace first. Run `./gradlew --offline -I qa/client.gradle runClient --no-configuration-cache` for English and add `-Pzh` for Simplified Chinese. Build the release in a separate invocation without the init script. Each opt-in run creates a separate integrated test world. The script seeds a shop with real inventory and orders, activates keyboard controls, checks the shell throughout requests and overlays, and saves native framebuffer captures and results.txt under build/stage07-LOCALE/review. Require the final COMPLETE marker. The alignment subdirectory contains first and last pages, the nine currency settings, a scrolled catalog, and a description tooltip. The test client keeps its in-game active flag set during checks so a background run still advances Fenestra fade and help timers. The fixture includes 14 system offers with varied descriptions, limits and prices. The harness compares the exact pager rectangles across pages and the bottom action offsets across cards. The matrix visits Auto and every integer through the client maximum or 5, whichever is greater. Extra scales use Window.setGuiScale in the test process after resizing the framebuffer. The 1600 × 967 scale 1 case overrides the material mode to OFF. The remaining matrix uses AUTO. Market logs include the active effect settings and capture state. No game options outside these disposable test directories are changed.

For the Stage 07 workspace audit, run `./qa/verify-stage07.ps1` in PowerShell after both locale runs, the class-logged server check, a normal build and local publication. The script compares the API to the Stage 06 source archive in `../Verification/07/pre-stage07-maven`. See the [Stage 07 report](STAGE_07_VERIFICATION.md) for the exact order.

## Automated coverage

- ProtocolTest covers malformed payloads, permissions, replay, rate limits, stale results, projection privacy, escrow, preview parity, revisions, inventory selectors, catalog ordering, settings and paging. Use `-I qa/server.gradle runGameTestServer --no-configuration-cache` to log class loading under `build/server-test` and check that no storefront classes load on the physical server.
- EconomyTest checks opening, identity, bounds, arithmetic, transfers, admin deltas, paging, audit, cache conflicts and retention, concurrency and listener failure isolation.
- SettlementTest covers partial releases and capture, repeated keys, batch abort, burn accounting, headroom, limits, ownership, expiry, recovery, reload, replay and deterministic randomized conservation.
- ItemsTest checks exact components and quantities, full/partial/offline storage, invalid stacks, simulation, stale slot images, atomic claims and durable leftovers.
- SettingsTest checks values, permissions, revision collisions, zone linkage, reload, import/export, bad input, storage migration and quarantine. PeriodsTest covers DST, leap day, offsets and year transitions. LocalizationTest checks key coverage and placeholder counts.
- ServerSmoke uses NeoForge's physical SERVER GameTest launcher, a vanilla air template and the 1.21.1 test helper's embedded ServerPlayer. It verifies the common entry point, command tree, permission gate, login, operator give, offline payment, hold recovery, component codec, offline delivery, full inventory, claim and real removal. The same fixture checks component-bearing registry categories and filtered market and request projections, including redstone dust versus redstone block. Cleanup temporarily increases the test world's write budget for eight escrow returns and restores the previous value in a finally block. Test classes use a separate source set excluded from the release jar. The test directory under build is disposable. Running twice without clean exercises reloading world data.

Some JUnit cases deliberately trigger logged exceptions for corrupt saves, export collisions and throwing observers. Inspect the XML test results for the assertions.

## Manual QA with installed release jars

1. Back up a test world. Start a licensed dedicated server normally with both main jars. Join from two clients, then repeat in an integrated world. Verify unrelated worlds have separate balances. Stop cleanly and reopen the original.
2. Switch one client between en_us and zh_cn. Check singular, plural, symbol, grouping, error messages and command suggestions. Verify level 0 cannot inspect another player or run operator commands.
3. Give Alex 500, pay Steve 75, log Steve out, pay 25 more, then verify 400 and 100, assuming zero starting funds. Inspect ledger and audit and confirm discrepancy zero. Retry with self, unknown, negative, fractional and excessive payments.
4. Change the starting amount, transfer limits and timezone. Verify existing balances remain. Export, edit offline, restart, import and check the revision. Attempt a second stale import. Confirm persistence with another restart.
5. From a trusted API consumer reserve funds, capture part, reboot before expiry and query the same key. Verify time-based release, operator recovery of a second hold, event breakdown and reconciliation. Repeat with modded component-bearing stacks in a test harness. Check full inventory claims and a reconnect.
6. On a separate backup copy, try an unsupported schema. Expect an error log and disabled economy commands with the original file retained. Restore the backup before continuing.

GameTest has no interactive clients and uses a development launcher. Human QA covers real client rendering, separate installed jars, third-party registry behavior and operational backup recovery.

## Stage 06 verification

The same Gradle commands run the additional gameplay suites.

- CatalogTest covers all three kinds, permissions, stale revisions, invalid content, component data, all-or-nothing exchange, quota/stock preservation, live prices and DST.
- The opt-in integrated client captures real framebuffer images under `build/stage07-zh_cn/review/categories`. Run `gradlew -I qa/client.gradle runClient -Pzh --no-configuration-cache`, then repeat with `-Preopen` to reopen that exact QA world and verify the renamed category, icon and assignment. The English matrix omits both properties. Client checks assert aligned daily columns at each scale. The Chinese run uses real editor and ItemPicker events to test duplicate and in-use errors.
- CategoriesTest covers bilingual collisions, order, references, migration, packs, icon persistence, deletion, revisions and exchange. ProtocolTest checks permission, inventory binding and public projections. ServerSmoke round-trips a named item icon through the real registry codec.
- MarketTest covers exact fees, closed and paused shops, owner controls, sales and notices, offline sellers, expiry, full claims, stale second inventory, refund headroom and 400 deterministic mixed steps with repeated reloads and independent item and money checks.
- SafetyTest covers normalization, private reports, review, locks, pending moderation removal, playtime and age thresholds, trusted accounts, streaks, calendar, reward edits, rollback, delivery rejection, migration and quarantine.
- GameplayIntegrationTest exercises policy exchange, visibility, receipts, inventory failures, reentry, permissions, retention, multi-stack delivery and caps.
- ServerSmoke additionally executes operator overview, catalog and moderation commands, real component buyback, system purchase, daily reward, shop and listing creation, public visibility and forced return on NeoForge SERVER.

For installed-jar QA, back up a Stage 05 world. Open it with both jars, compare ledger, claims, settings, holds and balances, run overview and reconcile, save and restart. Verify the same totals. In a separate test world exercise catalog export, a reviewed merge, a stale revision and a replacement with an empty cycle. Check bilingual responses, trusted list changes and permission denials. When using a two-player server harness, fill storage and inbox, pause and expire a lot, free space and verify one return after reconnect. Partially fulfill a request while the buyer is offline and confirm the exact refund. Confirm a report is invisible to the seller and a moderation lock survives reconnect. Recheck these flows from both clients through the Stage 07 storefront.

## Release checks

ReleaseTest drives the public consumer, damaged rows, a three-block request index, history and receipt eviction, full 42-row directories and quota rollback. The synthetic benchmark reloads 2048 listings, 2048 requests, 2048 notices and 904 definitions. It prints measured query and sweep distributions to the JUnit XML. Timing has no fixed pass threshold.

The release harness cycles 29 routes per scale over 11 sizes. It sends composition and cancellation events before committing a search. It seeds synthetic bulk records on the server in a disposable world for the last four sizes. The normal interaction sequence uses real inventory and server services first. The selector for online transfers excludes synthetic offline accounts. A list of 60 blocked terms exercises a full page. Use `-Pzh -Preopen` after the Chinese run to verify the same saved world. The capture script requires Java 21 and the configured Minecraft runtime. The [manual checklist](QA_CHECKLIST.md) covers device and multiplayer tests.
