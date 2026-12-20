# Go Shopping play protocol v2

The optional NeoForge registrar version is `2`. The mod bus registers `goshopping:request_v2` to the server and `goshopping:response_v2` to the client. Both use explicit StreamCodecs. Channel availability is checked before opening. The envelope also carries version 2. A missing channel or incompatible version closes or disables storefront access with a translated message. Commands use their existing server paths. Keep enum ordinals stable within v2. Introduce a new channel pair for a breaking change. These are private game protocols. Addons should use [Economy and events](API.md) and [holds](SETTLEMENT_API.md).

## Wire contract

The request has UUID, integer version, operation enum, login ticket UUID, settings and catalog revisions, Query and Intent in order. Query contains a signed page index, sort index 0–2, search (128 UTF-16 units) and filter (48). Intent contains target (96), entity revision, quantity, integral amount, flag, action or item reference (160), short text (512) and value (8192). Prices are proposals only on authoring operations. A buyer cannot set the charged price. The authenticated server connection supplies the caller. Unknown enum indices, invalid lengths and trailing bytes decode as MALFORMED and cannot enter a write. Outer Minecraft frame limits still apply.

Responses echo UUID and operation, and carry version, Economy.Code and a UTF-8 JSON Page capped at 950000 bytes. OPEN, INVALIDATE and REVOKED are bodyless server signals. The error body is empty. A successful page carries ServerEconomyInfo, optional typed detail, rows, a more flag, exact filtered page count, a page-scoped name map and category suggestions. ServerEconomyInfo supplies configured currency, clock, zone, flags, permission gate, settings and catalog revisions, sequence, ticket, caller balance, unread count, rates, trade, shop, request, expiry and text limits and report categories. The daily view supplies next reset and remaining eligibility. Responses never contain a complete State. The authenticated server selects a fixed capacity per operation, counts all filtered matches and retains only the requested slice. Clients send a page index from 0 through 100000. The same capacity drives offsets, row limits, total pages and the more flag. Filtering and search run before slicing. Settings sort by group and key. Clients cannot override the capacity. The calendar instead uses a month offset from −24 to +1, up to 31 days. Inventory is limited to 36 slots. Protocol v2 adds an ordered registry of category definitions and replaces public catalog suggestions with category IDs. Only assigned categories for enabled offers in that shop are sent on public shop pages. Disabled categories appear only on their existing cards. The registry holds up to 1030 categories and uses less than 640000 UTF-8 bytes. Both endpoints need v2. Player Market and Buy Requests keep separate item type filters.

| Capacity | Paged queries |
| ---: | --- |
| 42 | PLAYERS, TRUSTED, BLOCKED |
| 20 | REPORTS |
| 18 | SETTINGS, HISTORY, NOTICES, AUDIT |
| 12 | SYSTEM, BUYBACK, MARKET, SHOPS, SHOP, MINE, MANAGE, REQUESTS, OWN, INBOX, SALES, STORES, LOTS, HOLDS |
| 8 | OFFERS, RECYCLING, CATEGORIES |
| 6 | REWARDS with up to sixteen component stacks per entry. Capacity drops to two above 100000 registry bytes. |

| Queries | Projection or action |
| --- | --- |
| HOME, SYSTEM, BUYBACK | Daily summary, featured public shop with up to three previews, inbox count and five newest public lots, or current enabled offers with unit size, stock, ownership and quota |
| MARKET, SHOPS, SHOP | Public lots, public stores and one open shop with its visible lots |
| MINE, MANAGE, SALES | Caller shops with counts, caller lots including unlisted escrow, seller sales |
| REQUESTS, OWN, INVENTORY | Public or caller requests, matching counts, server inventory references |
| DAILY, INBOX, HISTORY, NOTICES, PLAYERS | Calendar, caller claims, nonzero caller postings, scoped notifications, online payment targets |
| OVERVIEW, HOLDS, AUDIT | Reconciliation, reserves and operator history |
| CATEGORIES | Bilingual names, icon specification, state, order and reference count |
| OFFERS, RECYCLING, REWARDS | Definitions including disabled rows, current stock and reward cycle length |
| REPORTS, STORES, LOTS | Private review queue and searchable moderation snapshots |
| SETTINGS, TRUSTED, BLOCKED, VALIDATE | Grouped live settings and defaults, lists and side-effect-free settings candidate validation |

The last five rows require permission level 2. Every write returns fresh info plus a Receipt containing caller balance delta, service count and transaction details when available. The client reloads the affected page. Writes are grouped below.

- BUY, SELL use definition ID, units and catalog revision. PURCHASE, FULFILL and CANCEL use entity ID and revision. Purchases and fills carry quantity. REQUEST proposes a spec reference, count and price.
- SAVE_SHOP, VISIBILITY and DELETE_SHOP use owner-checked targets. LIST requires a current shop revision and inventory reference. EDIT selects PRICE, QUANTITY (new total), UNLIST, RELIST or REMOVE with a listing revision.
- PAY uses a recipient UUID and amount. CHECK_IN binds server day and catalog revision. CLAIM and READ take one ID or an empty target for all. REPORT identifies shop or lot, category and bounded comment.
- Privileged CATEGORY uses the catalog revision, target ID, operation, enabled flag, JSON pair of English and Chinese labels and one registry or inventory reference. The marker `#` retains the previous icon on edit. Server-side checks cover authorization, stale inventory, name collisions, order boundaries and in-use deletion. Create assigns a server ID. Category changes use the same invalidation and replay paths as offers.
- Privileged CATALOG accepts the Stage 06 edit enum. Create/update use a strictly parsed Draft with at most 16 item selections. On create the UI sends an empty ID. The server prefixes the request UUID with `goshopping:` and assigns the next order for that kind. Updates retain the stored order. `up` and `down` move within a kind. Duplicates receive a new ID and start disabled. Stock actions and counter resets require reasons. SET and TRUST use settings revision. The `players` action for trusted CSV resolves unique account names, UUIDs or indexed references to existing members. `member` changes one blocked literal. MODERATE and REVIEW bind target and revision plus reason. RELEASE checks namespace, hold ID and last request token. EXCHANGE selects settings export/import or catalog export/import with a replace flag.

## Validation, replay and lifecycle

Both handlers enqueue work to their game threads. The gateway checks account and live player state, permission level 2 for every privileged intent, signed ranges, per-player read/write budgets and revision fences. RATE represents too many requests. Each budget uses requestsPerSecond. Service throttles and report limits also apply. A login session stores the last successful intent and receipt. A successful mutation rotates the random ticket. Exact retransmission of the last UUID returns its receipt. Other old tickets conflict, including after logout. The service receives the original request UUID and retains its own canonical replay checks. A new login cannot use a previous ticket. A fresh ticket cannot resurrect a committed UUID. The persisted [request index](DATA_SCHEMA.md) is independent of receipt retention. Both endpoints enforce the operation's row limit, including 42 for players, trusted accounts and blocked terms. Invalidated shop categories produce no rows and fresh choices so the client can clear its filter. A malformed response envelope or trailing bytes trigger the localized incompatibility path.

No client component blob enters item creation. Registry names resolve on the server. An @ reference combines slot index and SHA-256 of the canonical component spec. The server checks it against a fresh inventory image. A # reference preserves an existing stack in the same revision-checked definition. Outbound stacks use Stage 06 strict single-item codec round trips, at most 6144 binary bytes or 8192 Base64 characters, stack max 99. Final inventory availability and ownership are checked by services. Invalid or missing client registry data degrades to an unavailable item.

Settings edits invalidate the settings revision. Catalog edits and finite stock changes advance the catalog revision. The server emits invalidation on the next tick. Permission changes are also checked each second. Confirmation uses the [shared checked quote](UI.md) and current server services. Settings revision mismatch, stale target, hold, quote or definition returns CONFLICT. Review the reloaded snapshot before retrying. FORBIDDEN ends privileged access. FUNDS, CAP, FULL, STOCK, QUOTA, MISSING_ITEMS, ITEM, HIDDEN, EXPIRED, LOCKED, SELF, CLAIMED and INELIGIBLE describe actionable failures. The two language files map every service code.

The client tracks one foreground request and a 12-second UI timeout. New navigation supersedes reads. UUID and operation must match. Pending writes block repeat activation. A screen never infers a commit from a timeout. Removal clears pending work. The physical client receiver only consults the currently mounted screen. World changes close it.
