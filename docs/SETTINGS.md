# Server settings

The overworld SavedData is authoritative. The typed SettingsService owns the complete current settings and a nonnegative revision. A fresh world uses the following defaults. Every successful edit validates the entire candidate, increments the revision, records the operator and marks world data dirty. Normal world saves persist it. Clients never choose these rules.

| Key | Default | Allowed values and effect |
| --- | --- | --- |
| singular | Coin | 1–32 characters for one unit |
| plural | Coins | 1–32 characters for all other amounts |
| chinese | 金币 | 1–32 characters for either count in zh_cn |
| symbol | ¤ | 1–8 characters before grouped amounts |
| startingBalance | 0 | 0–maxBalance on first login only |
| maxBalance | 1000000000000 | 1–9223372036854775807 including holds |
| minTransfer | 1 | 1–maxTransfer inclusive |
| maxTransfer | 1000000 | minTransfer–maxBalance inclusive |
| ledgerSize | 4096 | 1–20000 complete transactions |
| auditSize | 1024 | 1–10000 audit rows |
| inboxSize | 64 | 1–256 stacks per account |
| cacheSize | 1024 | 1–4096 successful receipts across the world |
| cacheSeconds | 600 | 1–86400 seconds of replay protection subject to eviction |
| timezone | UTC | Valid Java ZoneId up to 64 characters, including IANA names and fixed offsets |
| holdSeconds | 86400 | 1–31536000 seconds maximum for new reservations |
| namespaceHolds | 1024 | 1–8192 active holds for each namespace |
| playerHolds | 32 | 1–1024 active holds per owner across namespaces |
| closedHolds | 512 | 1–4096 most recently closed reservations |
| sweepSize | 32 | 1–256 expiry releases per 20 server ticks |
| requestsPerSecond | 20 | 1–1000 per actor and operation channel per UTC second |

Use decimal integers and plain strings. String limits use UTF-16 units. Blank values, control characters, invalid Unicode and section-sign formatting are rejected. Amounts never use fractions. For example, reduce maxTransfer before reducing maxBalance below it. Reductions conflicting with current balances including reserves, active hold counts or stored claims fail. Smaller retention limits prune oldest records immediately. Lowering holdSeconds leaves existing expiry dates intact. The command budget is separate from mutation budgets for transfers by sender, settlement by namespace, items by owner and administration by actor. Replayed service requests do not spend the mutation budget. The rate map resets each second and permits 16384 distinct channels.

## Live updates and offline editing

1. Use `/goshopping admin settings get timezone` to see the revision. For one change, use `/goshopping admin settings set timezone Asia/Shanghai`. The command uses the current server revision at execution. A later interactive editor must pass its original revision.
2. For bulk changes use `/goshopping admin settings export`. This creates `<world>/goshopping-settings.json`. It fails if the file exists. Archive any previous export before creating a new one.
3. Edit the exported UTF-8 JSON online or with the server stopped. Keep the top-level integer `revision` and the complete flat `settings` object. Preserve types. Extra, duplicate, absent, invalid or out-of-range fields and files larger than 16384 bytes are rejected.
4. After startup use `/goshopping admin settings import`. The service checks permission, exact revision and compatibility with current state before applying all changes together. A stale file fails with CONFLICT. Export again and merge your changes into the new copy. Archive the imported file. Neither restart nor vanilla reload imports it automatically.
5. Use `/save-all flush` for a save checkpoint or stop cleanly. Check the new revision and the audit command. A malformed import keeps the previous values. See [data recovery](DATA_SCHEMA.md) for damaged world files.

## Gameplay keys

The same flat exchange file and revision cover these additional keys. Preserve JSON booleans as true or false. Lists are comma-separated strings without padding. An empty string clears blocked or trusted through import. Settings updates must still fit the 16384-byte exchange envelope. Old world settings gain these defaults. Export again after upgrading before importing.

| Keys | Defaults | Range and effect |
| --- | --- | --- |
| buyerBps, marketBps, requestBps | 0, 250, 250 | 0–10000 each. Buyer surcharge, market seller tax, request seller tax on the next fill |
| listingFee | 0 | 0–Long.MAX_VALUE, flat burn for new lots |
| minPrice, maxPrice | 1, 1000000000 | Positive ordered longs for individual player trades |
| shops, listings, perShop, requests | 3, 64, 32, 16 | Shops per owner 1–64. Other counts 1–1024 for seller lots, lots per shop and open requests per owner |
| maxQuantity, tradeUnits | 1024, 64 | 1–6336. Player lot or request quantity and catalog trade units, subject to stack and delivery bounds |
| listingSeconds, requestSeconds | 604800 each | 0–315360000, zero disables expiry for new records |
| sweepTicks | 200 | 1–72000 ticks between gameplay sweeps. Shared sweepSize limits work per run and pending retries on login |
| salesHistory, notifications | 512, 64 | 1–8192 most recent sales worldwide and 1–256 notices per recipient. Applied at next append |
| checkIn, claimHistory | true, 120 | Enable claims, keep 62–730 most recent stamps per account |
| antiAlt, ageSeconds, playSeconds | false, 86400, 3600 | Enable both minimums. Each 0–315360000 seconds, zero satisfies that test |
| trusted | empty | Up to 128 distinct canonical lowercase UUIDs exempt from both minimums |
| filter, blocked | true, empty | Enable literal matching. At most 64 distinct terms of 1–48 units |
| nameLength, descriptionLength, commentLength | 48, 256, 256 | 1–96 for shop name, 1–512 for description and report comment |
| categories | spam,abuse,other | 1–16 distinct lowercase tokens of 1–24 letters, digits, underscores or hyphens |
| reportSeconds | 60 | 0–315360000 seconds between accepted reports per reporter |
| reporterLimit, targetLimit | 16, 128 | 1–1024 open reports per reporter and per target |
| reports | 4096 | 1–16384 retained reports. Cannot shrink below unresolved count. Trim closed records at next submission |

Edits take effect on subsequent validations. Lower creation caps never evict escrow. Price and quantity restrictions apply to new player orders, purchases, fills and listing edits. An out-of-range record can be withdrawn or cancelled. Existing deadlines stay fixed. Zone changes affect subsequent day and quota calculations. Access the current settings revision with settings get, use configure for conditional updates and trusted for individual allowlist operations. See [economy rules](ECONOMY_RULES.md) and [moderation](MODERATION.md).
