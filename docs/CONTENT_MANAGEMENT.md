# Offers and daily rewards

The overworld SavedData is authoritative. During first gameplay initialization, [goshopping-defaults.json](../src/main/resources/goshopping-defaults.json) supplies bread, wheat and a two-day reward cycle. The live definitions then belong to that world. An empty catalog remains empty across restarts. Neither startup nor vanilla reload reads operator exchange files.

## Exchange procedure

1. Back up the world. Run `/goshopping admin catalog list` and `/goshopping admin catalog export`. The latter creates UTF-8 `<world>/goshopping-content.json` and refuses an existing file. Archive previous exports first.
2. Edit the file. Its top-level fields are integer version 2, live revision, categories and entries arrays. Here is one complete example for revision zero.

```json
{
  "version": 2,
  "revision": 0,
  "categories": [
    {"id":"pack:bakery","en":"Bakery","zh":"烘焙","icon":{"encoded":"minecraft:bread","max":64},"order":7,"enabled":true}
  ],
  "entries": [
    {
      "id": "pack:bread", "kind": "SYSTEM", "name": "", "description": "",
      "category": "pack:bakery", "order": 1, "enabled": true,
      "price": 6, "limit": 8, "period": "WEEK",
      "stacks": [{"spec":{"encoded":"minecraft:bread","max":64},"count":2}]
    }
  ]
}
```

3. With the world running, use `/goshopping admin catalog import merge 0 confirm` for this revision. Merge upserts by ID. Version 2 replace drops omitted categories and definitions across **all three kinds**, including rewards. Use `import replace <revision> confirm` only after reviewing that complete list. Reload is an alias for the explicit import. Both the command and file revisions must match live data. A finite stock purchase also changes the catalog revision. A conflict requires a fresh export and merging changes.
4. The server parses the entire file, checks types, bounds, duplicate fields and IDs, validates each stack against current registries and stages one swap. Failure leaves live data untouched. Inspect the new revision and audit, archive the exchange file and save normally. Restore a prior definition set by reviewing a backup and explicitly importing it against the current revision. Exchange files cannot restore balances or escrow.

## Entry fields

All example fields are required. Use whole JSON numbers and booleans. Unknown fields, nulls and lossy conversions fail. Files are bounded at 8 MiB, definitions at 1024 total including up to 366 rewards. The combined serialized category and definition arrays must fit below 8,388,480 bytes.

| Field | Meaning |
| --- | --- |
| id | Stable lowercase namespace up to 32 characters, colon, nonempty path. Use letters, digits, underscore, dot and hyphen. Slash is allowed in paths. Total at most 80 characters. IDs are unique across kinds. |
| kind | SYSTEM, BUYBACK or REWARD. Active IDs cannot change kind. Duplicate creates a disabled definition under a new ID. |
| name, description | Normalized plain text up to 96 and 512 UTF-16 units. Plain admin text skips the player term filter. |
| category | Required reference to an existing namespaced category ID, up to 48 units. |
| enabled, order | Boolean and nonnegative int. Sort by order then ID. Reward cycle length equals the number of enabled reward entries. |
| price | Positive long per trading unit, or nonnegative coins for a reward, bounded by maxBalance when edited. |
| limit, period | Nonnegative int units per player. Zero is unlimited and required on rewards. Period is DAY, WEEK or MONTH. |
| stacks | Exactly one stack per trade unit. Rewards allow zero through sixteen stacks and must grant items or positive coins. Each count must fit the item maximum. |

Use an item registry ID for an unmodified stack with its actual maximum. For Data Components use the complete stack JSON from `/goshopping admin spec` while holding the desired item, or copy an exported stack. The encoded value is Base64 of the strict single-item registry-aware NBT codec, bounded at 6144 binary bytes. Count is separate. Unknown registrations, malformed patches, non-round-tripping components and incorrect maxima are rejected. Matching uses exact Data Components throughout. No wildcard buyback.

## Category registry and mod packs

The server seeds [six categories](../src/main/resources/goshopping-categories.json) once. A category has a stable namespaced ID up to 48 units, nonempty English and Simplified Chinese names up to 48 units each, an item Spec, a nonnegative order and an enabled flag. A registry item ID resolves to a default stack. Use the exact exported Spec or the spec portion of an inventory stack for component icons. Both names share a collision check across both languages, including disabled groups. It folds case, Unicode compatibility forms and spacing. Results sort by order then ID. The registry accepts up to 1030 categories under 640000 serialized UTF-8 bytes.

A mod or data pack can provide a version 1 category pack at `data/orchard/goshopping/categories.json`. Substitute the mod's own namespace for `orchard` in both path and IDs. The following is a complete pack.

```json
{
  "version": 1,
  "categories": [
    {"id":"orchard:harvest","en":"Harvest","zh":"丰收","icon":{"encoded":"minecraft:apple","max":64},"order":8,"enabled":true}
  ]
}
```

After the pack is loaded, an operator runs `/goshopping admin catalog list` for the revision and `/goshopping admin catalog pack orchard <revision> confirm`. Only the active resource from that namespace is read. The server checks the revision, namespace, IDs, icons, names and limits. Installation is atomic, additive and audited. Existing IDs cause rejection. Later resource reloads leave operator edits untouched. To update existing definitions, use the editor or the version 2 merge file. This extension requires no Java linkage or SavedData access.

The server still accepts version 1 exchange files with entries only. It matches legacy short keys and localized names to existing IDs and assigns stable IDs and a visible name tag icon to unmatched names. Existing registry rows survive a version 1 replace. Use the exported IDs for further edits. Player Market, Buy Requests and moderation reasons retain their own filters.

## Runtime data and revisions

Catalog.edit accepts a typed action, expected catalog revision, target ID and bounded argument. Create and update take the full entry JSON. Catalog.get, admin, current and browse expose authoritative snapshots. Sort by order, price or name with ID fallback. Receipts retain applied price, units, stock or owned count, remaining quota and resulting revision. Query current again for current availability after other commits. See [commands](COMMANDS.md).

System stock starts unlimited. Set a finite nonnegative long, add, remove or explicitly restore unlimited with a note. Buyback has no global quota. Counters are per ID, player and period type, including trades made with limit zero. The current local period key selects usage lazily. A different key starts at zero on next use. Changing period selects a separate bucket and returning within its window resumes usage. Changing timezone changes future key computation. Deletion, recreation, disabled entries, edits and imports preserve finite stock and all counters by ID. Duplicating to a fresh ID starts without stock or counters. Use an explicit noted reset to clear all player buckets of one ID. Reserve new IDs for unrelated offers. Technical limits are 4096 finite stock records and 100000 usage buckets. At capacity, restore unlimited or reset retired buckets deliberately before new allocations.

A reward edit affects subsequent claims. Removing all enabled rewards returns SCHEDULE until the operator enables a valid entry. Prior stamps and paid rewards remain intact.
