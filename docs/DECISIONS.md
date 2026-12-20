# Stage 05 decisions

1. **Independent artifacts.** Reuse the workspace wrapper, Java 21 and ModDevGradle 2.0.149 with NeoForge 21.1.268 and the requested official Mojang names. Resolve the Fenestra group exclusively from the sibling Maven repository. Require the library on both distributions. All production classes are common/server safe.
2. **One world authority.** Use one overworld SavedData for balances, directory, runtime settings, receipts, holds, claims and audit. Keep exported JSON as an explicit revision-checked exchange file. A stale export cannot replace newer settings. No configuration watcher or second writable settings database is needed.
3. **Identity.** First login opens a UUID account exactly once. The directory indexes case-folded last-known names including offline accounts. Refuse ambiguous targets. Count online server ticks and retain fractional seconds as ticks for future eligibility rules.
4. **Atomic accounting.** Stage postings and hold changes in a private overlay. Trim whole transactions only. Reserve headroom for every hold so release remains possible even after intervening deposits or cap edits. Count destroyed fees as burn. Credit retained fees to an explicit known account. Check independent lifetime counters against exact balance and escrow sums.
5. **Retries and observability.** Use one bounded world cache with request UUIDs and canonical parameter digests. Only cache successes. Retain immutable post-commit snapshots. Refuse event reentry and isolate failing listeners. Rate-limit actor channels. Separate commands are separate requests.
6. **Settlement ownership.** Scope by declared namespace within a trusted server process. Use random stable hold IDs and absolute expiry. Sweep in bounded earliest-expiry order. Operator recovery can only return funds to their owner. Closed reservations have a separate retention bound.
7. **Item safety.** Include only the main inventory and hotbar. Require exact Data Component round trips. Preflight all inventory and inbox changes and check the original image immediately before slot replacement. Never split an individual claim on collection, discard missing-registry claims or auto-expire an inbox.
8. **Persistence safety.** Use versioned Codec tables with exact-sized UTF-8 byte arrays and retain unknown top-level sections. Quarantine an unsafe world economy to preserve the original for recovery. Whole-world backups cover the separate player and world save files.
9. **Calendar and presentation.** Resolve periods in the configured server zone with Monday week boundaries. Use server-supplied singular, plural, Chinese label and symbol with grouped integer formatting. Keep commands bilingual.
10. **Remaining 1.0.0 scope.** Later gameplay must reuse these settings, player age and playtime, transaction, item and escrow paths. Keep eligibility checks, content rules and reports, operator moderation, economy overview and fully live administration in the later-stage plan. Use the public settlement API for independent currency integrations.

## Stage 06

1. Keep the Stage 05 core and schema readers. Bind schema 3 when gameplay has registry access. Keep all runtime authority in one world record with explicit revision-matched exchange files.
2. Use exact-component trading and the existing main storage boundary. Keep deposits in listing counts and reserve buy-request refund headroom alongside settlement holds. Block self trades. Refuse shop deletion while any item remains.
3. Calculate basis points independently per fill, round down and burn all charges. Requests charge the seller only. Keep sale history and notifications bounded independently of financial and item obligations.
4. Keep order, name and price administration separate from stock and counters. Use a shared catalog revision, distinct per-target revisions and independent period buckets. Duplicates start disabled. A reward cycle consists of the enabled ordered entries.
5. Preserve owner flags during listing moderation. Shop closure locks the shop until an operator intervenes. Closed and paused lots continue aging. Failed withdrawals retain escrow, with automatic retry and operator recovery.
6. Use bounded literal filtering, private case data, redacted report signals and explicit review transitions. Trust server first-seen and online ticks for optional eligibility. Preserve the original calendar day on zone changes.
7. Stage 06 exposes server services and public read snapshots. Stage 07 owns network and UI decisions. No new drawing, screen, client entry point or payload was introduced.

## Stage 07

1. Use the selected Marketplace Storefront B composition for every player and operator view. Default to Light and retain the four palettes for the client session. Keep labelled tabs, a grouped operator rail and bottom pagination.
2. Consume Fenestra UI 1.3.1 through workspace Maven. Keep fragment lifetime, motion, focus, materials and item rendering generic in the UI library. Keep commerce rules and routes in Go Shopping. Never package Fenestra classes with the mod.
3. Keep the application window mounted across reads and writes. Replace content in place. Ignore superseded replies and preserve a bounded return path. Use one pending write, a rotating login ticket and service replay checks.
4. Use optional play channels v1, server-thread authorization and per-page data projections. Keep schema 3 and the existing extension APIs. Use authenticated identity and never accept serialized client stacks as inventory.
5. Share checked integer quotes and round each charge down per fill. Fence settings, catalog and target changes and use the server receipt for final amounts. Display directory names, localized categories and nonzero balance postings.
6. Generate catalog identifiers and ordering on the server. Preserve order across edits and provide explicit audited moves. Use the settings service for both previews and writes. Resolve trusted names against the server directory.
7. Keep the game capture harness opt-in. Exercise actual client scaling through at least 5 even on small framebuffers with a lower vanilla cap. Keep release jars free of the harness and dedicated GameTest classes.

## Stage 08

- Separate retained receipts from durable request identity. Use an exact bounded set to avoid probabilistic rejection of legitimate payments. Fail closed at capacity. Internal account creation and scheduled expirations generate their own identifiers.
- Reject incomplete current-schema records before accepting a world. Preserve the original for recovery. Keep earlier explicit migration paths.
- Enforce the same operation-specific row capacity in both directions. Return empty results for obsolete category filters so the shell can reset them.
- Apply accent and lookalike matching only to blocked text. Category identities and display names retain their existing comparison rules.
- Keep Fenestra 1.3.1 because the rebuilt binaries are identical. Archive earlier 1.0.0 development artifacts separately and require matching v2 clients.
