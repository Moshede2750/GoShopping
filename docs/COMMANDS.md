# Commands

The only root is `/goshopping`. Calling it without arguments displays usage. Each invocation creates a new request UUID. Repeating a payment command makes another payment. Check your balance before retrying.

| Player command | Behavior |
| --- | --- |
| `/goshopping menu` | Open the non-pausing storefront for this player. Same entry as the rebindable K key. The server checks permission level 2 for each Admin Center operation. |
| `/goshopping balance` | Display spendable funds |
| `/goshopping balance <player>` | Inspect a known account with vanilla permission level 2 |
| `/goshopping pay <player> <amount>` | Pay another known account within current transfer limits |
| `/goshopping claim` | Collect all complete stacks that fit and report counts claimed and remaining |

Names match the directory case-insensitively, including offline players. Duplicate names fail safely. Use unsigned decimal whole amounts up to Long.MAX_VALUE. Zero is valid only for set. Only player sources can use self balance, pay and claim.

## Operators

All rows below follow `/goshopping admin` and require vanilla permission level 2 or higher. Console is supported. Angle brackets denote required arguments and square brackets optional ones.

| Subcommand | Behavior |
| --- | --- |
| `give <player> <amount>` | Mint and show the new balance |
| `take <player> <amount>` | Burn available funds |
| `set <player> <amount>` | Set available funds by posting the difference |
| `reconcile` | Inspect available, held, minted, burned and discrepancy totals without corrections |
| `ledger <player> [before]` | Show ten newest matching groups, or older than an exclusive sequence |
| `audit [before]` | Show ten privileged records using the same cursor rule |
| `holds list [offset]` | Show ten active reservations in expiry order, offset 0–16384 |
| `holds show <namespace:uuid>` | Inspect a retained hold and its breakdown |
| `holds release <namespace:uuid>` | Return the full remaining reserve to its original owner |
| `settings get <key>` | Inspect a value and revision |
| `settings set <key> <value>` | Validate, commit and display old and new values |
| `settings export` | Create a new world-local settings snapshot |
| `settings import` | Apply a complete edited snapshot if its revision matches |

Values containing spaces use the remainder of the command as plain text. See [settings](SETTINGS.md). Record times are UTC epoch milliseconds. Copy a complete hold ID from list into show and confirm the owner before release. Notify the owning addon operator so any external order can be reconciled.

## Stage 06 operator reference

Prefix each example below with `/goshopping admin `. All require vanilla permission level 2. Inputs are space separated, with final notes, searches and JSON consuming the remaining text. Use the numeric revision displayed by the relevant list or get. Refresh after a conflict. Rows are paged ten at a time with zero-based offsets. For large JSON use the console or exchange files. Catalog output is machine-readable. Large stack arrays may be omitted from command output, with the full data available via export.

```text
overview
reserves [offset]
configure <settingsRevision> <key> <value>
trusted list
trusted add <settingsRevision> <uuid>
trusted remove <settingsRevision> <uuid>
spec
catalog list [all|system|buyback|reward [offset [search]]]
catalog categories [offset]
catalog pack <namespace> <catalogRevision> confirm
catalog get <id>
catalog create <catalogRevision> <id> <entryJson>
catalog update <catalogRevision> <id> <entryJson>
catalog duplicate <catalogRevision> <sourceId> <newId>
catalog enable|disable <catalogRevision> <id>
catalog reorder <catalogRevision> <id> <order>
catalog delete <catalogRevision> <id> confirm
catalog set|add|remove <catalogRevision> <id> <units> <note>
catalog unlimited <catalogRevision> <id> confirm <note>
catalog reset <catalogRevision> <id> confirm <note>
catalog export
catalog import|reload merge|replace <catalogRevision> confirm
```

Choose one alternative at each vertical bar. For example, `catalog set 0 goshopping:bread 100 opening` establishes finite stock on the first revision. Stock notes and counter reset notes are mandatory, at most 64 units. Set to zero to exhaust. Unlimited restores unbounded stock. Reset clears all counters for the ID. Spec reads the operator's main hand without consuming it. See [content schema](CONTENT_MANAGEMENT.md). Use settings get for text and eligibility keys, then for example `configure 0 antiAlt true`. The original settings set command still applies the current revision at execution.

```text
shops|listings|requests [offset [search]]
reports [offset [all|open|dismissed|resolved|action_taken [search]]]
review resolved|dismissed|action_taken <reportUuid> <revision> <reason>
moderate hide|clear <listingUuid> <revision> <reason>
moderate remove <listingUuid> <revision> confirm <reason>
moderate close|reopen|unlock <shopUuid> <revision> <reason>
pending [offset]
retry <listingUuid> <revision> <note>
expire listing|request <uuid> <revision> confirm <note>
sweep
purge <worldSequence> confirm
```

Inspect the target first using offset 0 followed by a UUID. Listing and shop queries also accept their report UUID. Check the current quantity, lock and owner before changing state. See [moderation](MODERATION.md). Retry and forced expiry notes allow up to 80 characters. Sweep processes a bounded batch of due entries. Purge uses the sequence shown by overview and removes at most sweepSize already closed listings then closed requests. No pending or active escrow can be purged. Operator mutations and sensitive inspections are audited. Overview and reconciliation are read-only. No command opens a UI.
