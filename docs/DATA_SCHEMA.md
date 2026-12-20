# World format and recovery

The overworld stores `<world>/data/goshopping.dat` using NeoForge SavedData. Minecraft wraps the payload in its standard data compound. The mod uses RecordCodecBuilder and NbtOps. Schema 2 tables are bounded lists of byte-array rows containing UTF-8 JSON records. Each row is at most 128 KiB on decode. This avoids the NBT string length limit and retains exact long values. UUIDs are strings. All wall-clock values are UTC epoch milliseconds.

| Field | Contents |
| --- | --- |
| schema, sequence, revision | Format 2, last committed sequence and settings revision |
| minted, burned | Lifetime supply counters independent of retention |
| settings | One validated server settings record |
| players | Up to 100000 UUID and account pairs with balance, created, name, firstSeen, lastSeen, playtimeSeconds and extraTicks 0–19 |
| holds | Up to 16384 active plus 4096 closed. Namespace and UUID key, owner, purpose, metadata, original amount, captured, released, status, creation, expiry, first and latest requests |
| ledger | Up to 20000 oldest-to-newest transaction groups, each with a sequence, unique ID, request, type, metadata, timestamp, signed entries, legs and supply changes |
| audit | Up to 10000 ordered actor, time, action, target, sequence and before/after records |
| claims | Up to 16384 stable UUID, owner, timestamp, source, description and stack records, in per-player insertion order |
| committed, committedCount | Exact set of accepted caller UUIDs in long-array blocks of up to 4096 pairs and a checked count. The maximum is 4,194,304 entries (64 MiB of raw UUID data plus runtime overhead). |
| cache | Up to 4096 insertion-ordered UUID, parameter signature, timestamp and complete successful result records |

Claims contain the verified maximum stack size, count and Base64 of the strict single-item registry codec in binary NBT. The binary specimen is capped at 6144 bytes and decoded with a 256 KiB NBT accounting budget. An unavailable component or changed item maximum blocks that claim until restored. Raw component data is never modified by the mod.

## Compatibility

Schema 1 is a migration input for pre-hold snapshots of this format. It may lack the holds list and first-seen/playtime metadata. Migration inserts an empty hold list where absent, derives missing firstSeen from creation, keeps lastSeen at least that late and starts missing playtime at zero. The next save writes schema 2. There was no earlier public Go Shopping release. Transaction types are open strings. Additional top-level sections survive re-encoding. Future incompatible formats must increment schema and add an explicit migration.

## Recovery

A missing file starts a new economy. Existing unreadable files never trigger initialization of an empty replacement. Critical malformed rows, unknown schema versions, duplicate monetary keys, invalid counters or inconsistent supply disable the economy session and log the problem. The server can continue. The loader retains an unreadable input unchanged. An invalid but decodable settings record logs a diagnostic and uses defaults only if the data fits. Inventory claims with missing registrations are retained and skipped during claim-all.

Stop the server and preserve the entire world, including playerdata and logs, before recovery. Check the exact mod and registry versions. For a newer schema, restore its matching mod version. Otherwise restore a consistent world backup, restart and run `/goshopping admin reconcile` and `/goshopping admin audit`. Do not remove a damaged economy file to force initialization. Reconcile never changes funds.

## Stage 06 upgrade

The Stage 05 writer emits schema 2. Its migration path from 1 and every table above remain available. A foundation-only round trip still writes 2 until registry-backed gameplay initializes. First server startup with Stage 06 seeds missing gameplay once, marks the world dirty and writes schema 3 at save. The old settings record gains a nested policy using the defaults in [settings](SETTINGS.md). The operator exchange remains flat. Existing playtime, firstSeen, balance, ledger, claim, hold and receipt records stay in place. Schema 3 requires the gameplay section and complete policy. An unreadable schema 3 economy is quarantined with its original data retained.

The gameplay field is a Codec list of at most 500000 UTF-8 byte arrays. Each row is bounded at 256 KiB. Its version-2 header holds the catalog revision, lifetime fee and tax counters and ordered table lengths. Tables follow in this order.

| Table | Key and value |
| --- | --- |
| definitions | Namespaced ID to definition, including reward stacks, at most 1024 |
| stock | ID to finite nonnegative long, at most 4096 |
| counters | ID, UUID and period separated by vertical bars to local window key and usage, at most 100000 |
| shops | UUID to owner, normalized fields, icon, open flag, independent lock, timestamps and revision, at most 4096 |
| listings | UUID to shop, seller, exact item, label, price, remaining count, timestamps, lifecycle, listed flag, lock and revision, at most 16384 |
| orders | UUID to requester, exact item, label, price, initial and remaining counts, exact escrow, status, dates and revision, at most 16384 |
| daily | Player UUID to last day, consecutive count and up to 730 stamps |
| notices | Player UUID to up to 256 typed notices |
| lastReport | Player UUID to last submission time |
| reports | Report UUID to private case including resolution and revision, at most 16384 |
| categories | Namespaced ID to English and Chinese names, item Spec, order and enabled flag. Present from gameplay format 2. |
| sales | Up to 8192 retained sale records with parties, IDs, item, amount, unit price, gross, debit, net, charges and time |

The outer world schema remains 3. When loading gameplay format 1, the server seeds the default categories, folds legacy aliases such as `food` and `食物` into a single reference and converts other names to stable legacy IDs with a name tag icon. It marks the upgraded world dirty. The next save writes gameplay format 2. Readers reject dangling references and duplicate labels in format 2. Back up the world before upgrading. Older gameplay readers cannot open the new table layout.

Keyed rows contain key and value. Sales are direct rows. Player tables reference known accounts. Header version, lengths, duplicate keys, references, statuses, quantities, escrow products, fees and conservation are checked on load. Closed lots and requests can be evicted at their table cap. Active and pending items remain in listing quantity, with no redundant inventory copy. Due queues and hold/request refund headroom are rebuilt at startup. Never downgrade a live schema 3 file. Restore a complete pre-upgrade backup to roll back.

## Request identity and recovery

Both index fields are absent on earlier worlds. Upgrade seeds them from current receipt IDs, transaction requests and each retained hold's first and latest requests. Previously discarded IDs cannot be reconstructed. Reconcile outstanding pre-upgrade operations before resuming clients and addons. A count mismatch, partial index, duplicate ID, incomplete schema 3 row or unbalanced ledger group disables the economy and retains the source. Extra top-level sections survive.

The full index grows by 16 raw bytes per successful caller request, even for audited inspections. Heap use exceeds the encoded size and saving walks the set. Monitor committedCount in an offline backup. At 4,194,304 entries new caller operations return LIMIT while internally scheduled refunds still run. Plan a supported capacity upgrade before reaching this ceiling. Never delete or trim the index. A backup restore also rolls back duplicate protection to that snapshot. Restore matching player, world and addon data together.
