# Admin Center

Open K or `/goshopping menu` with vanilla permission level 2. The desktop sidebar groups operations, catalog, moderation, settings and audit. The rail has its own vertical viewport and reveals the focused entry. Search, paging, keyboard controls and sheet confirmations use the same Fenestra components as player pages. Settings are ordered by group and name, with up to 18 settings per page. Each filtered group fits on one page, including all nine currency settings. The server authorizes each operation. Losing permission closes privileged views.

## Operations

Overview shows issued, burned and circulating amounts, balances, request escrow, public holds, pending funds, fees and taxes, accounts, market activity, moderation, claims and pending returns. The discrepancy is balances plus active holds plus request funds minus net issue. Investigate a nonzero result with `/goshopping admin reconcile` and audit. The dashboard performs no repair. Open a settlement hold to inspect namespace, owner, metadata, balances and expiry. Release returns the whole remaining reserve to the original owner. A concurrent settlement invalidates the release.

## Categories

Open Content → Categories or use the shortcut beside any category menu. Create a bilingual label pair and choose a registry or inventory icon. Inventory icons preserve components without consuming items. Both names must be unique across all categories. The server assigns the ID and order. Search either language, edit both labels or the icon together, or clear search to move up and down. A commit refreshes affected cards and filters. Open drafts retain the conflict guard.

Disable a category to remove it from filters and new assignments. Existing offers stay available under All and retain the category, as do reward days. To delete a category, first reassign every entry, including disabled definitions. A migrated custom category has a name tag icon until an operator changes it. For mod-provided categories see [exchange and packs](CONTENT_MANAGEMENT.md).

## Content

Search System offers, Buyback offers or Check-in rewards. Use Create or Edit. Pick contents, set an optional name and description, choose an icon and name from the category menu for any of the three kinds and set the enabled state. The server assigns a unique identifier and the next order within that kind. Move up and Move down change relative order in one audited transaction. Newly created and duplicated entries start disabled unless explicitly enabled on creation. An existing ID and kind stay fixed.

- For sales or buyback, choose one stack, quantity per unit, price, per-player limit (zero means unlimited) and day, week or month. The read-only registry picker supplies plain items. The inventory picker preserves Data Components. Use [catalog exchange](CONTENT_MANAGEMENT.md) for other canonical specifications.
- System stock has explicit set, add, reduce and unlimited actions. Stock and usage counters live separately from definitions. Ordinary edits preserve them. Reset counters requires confirmation and a reason and clears all periods for that ID. Deletion removes the definition. Reusing an ID can reconnect its old stock and counters.
- A reward day grants currency and/or up to 16 stacks. Remove or add stacks, edit counts and reorder days. Cycle length equals the enabled entry count (maximum 366). Empty schedules disable claims. Changes apply to future claims. Stamps and streak history remain intact.
- Use the audit view to search by actor, action or target. Edits carry the shared catalog revision. A conflict requires reloading the authoritative page. Changing tracked stock can also advance that revision.

## Safety and moderation

Reports can be filtered by status and searched by case, target, owner, reporter, name, category or snapshot. Inspect the target even when a listing is hidden. Dismiss, resolve or record action taken with a reason. Reviewing a case and changing the target are independent audited decisions. Force-hide locks a lot until cleared. Closing a shop locks it. Unlocking it leaves its open state unchanged. Reopening clears the lock. Forced removal uses normal returns and leaves a pending return when necessary. Owners get notices without reporter identity.

## Economy settings

All fields from [the settings service](SETTINGS.md) are paged by currency, trading, eligibility, safety and storage. Each editor shows the key, default and bounds. Enter a whole number, toggle or text as appropriate. Validate and save use the same candidate checks, including existing obligations. The revision must match at commit. New-account funds affect only later joins. Listing and request lifetimes apply when posted. Rates apply to subsequent fills. Lower retention limits can trim history. Review these changes before confirming.

The trusted list accepts canonical UUIDs. The blocked list accepts bounded literal terms. Both have searchable add/remove pages and whole-list CSV fields. Bulk trusted-list edits accept unambiguous known names, UUID input and numbered placeholders for unknown names. NFKC normalization is fixed by Stage 06. Filtering is switchable. Account age and playtime thresholds are in seconds. [Moderation](MODERATION.md) describes the exact matching and bypass rules.

Overview offers explicit JSON export, settings reload, catalog merge and catalog replacement. Export refuses to overwrite a file. Import validates the file revision and complete candidate before changing SavedData. Replacement omits missing definitions. Offline changes do nothing until imported. Back up the world and player data together before a bulk edit. Existing [commands](COMMANDS.md) remain available.
