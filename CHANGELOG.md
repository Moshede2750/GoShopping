# Changes

## 1.0.0 · Stage 08 release

- Persist committed request IDs across receipt eviction. Verify complete current-schema records and balanced ledger groups during recovery.
- Enforce moderation locks during withdrawal, preserve daily quotas on clock rollback and apply the text policy to common mixed-script substitutions.
- Accept complete 42-row directories. Reject trailing response bytes and malformed targets. Discard obsolete category results.
- Treat dead and removed recipients as offline when planning deliveries. Keep item quantities pending when claims are full.
- Retain fixed card actions and description slots, pinned pagination and scrolling operator rails.

- Fit check-in weeks and reward details to the content viewport. Preserve scrolling for longer rewards.
- Added bilingual categories with component icons, migration, validated mod packs and protected retirement. See [content management](docs/CONTENT_MANAGEMENT.md).
- Added [play protocol v2](docs/NETWORK.md) and gameplay table format 2. Use matching builds and back up existing worlds. Java API signatures are unchanged.

## 1.0.0 · Stage 07 storefront

- Added the optional v1 payload pair, authenticated paged queries, guarded edits, replay protection and revision invalidation.
- Added K and `/goshopping menu`, bilingual Marketplace Storefront pages and the operator Admin Center with live editors, report review, moderation and recovery.
- Preserved schema 3 and the Stage 05/06 APIs. The storefront requires Fenestra UI 1.3.1 for retained fragments and desktop controls. See [verification](docs/STAGE_07_VERIFICATION.md).

## 1.0.0 · Stage 06 server gameplay

- Added live versioned system, buyback and daily content, operator editing and validated JSON exchange.
- Added player shops, listing escrow and returns, partial trades, requests with reserved refunds, fee accounting and notifications.
- Added calendar claims, age and playtime gates, text policy, private reports, operator locks, overview and recovery commands.
- Extended SavedData to schema 3 with legacy migration. Added public read queries and post-commit gameplay events, headless tests and server checks.

## 1.0.0 · Stage 05 foundation

- Added the independent Go Shopping mod and required Fenestra UI 1.3.0 dependency.
- Added world accounts, directory and playtime, atomic payments, typed settings, operator auditing, reconciliation and period calculations.
- Added immutable addon API v1, post-commit notifications, scoped holds, partial fills, batch settlement, expiry and operator recovery.
- Added component-sensitive inventory operations and durable claims with English and Simplified Chinese command feedback.
- Added schema 2, JUnit coverage and a server GameTest. Later stages complete gameplay, network integration, UI and release QA.
