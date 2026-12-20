# Economy rules

## Accounts and supply

The server creates accounts by UUID on first login, even at a zero starting balance. A later login updates the name and lastSeen. A renamed player's old name stops resolving. Multiple current directory matches, including offline records, produce AMBIGUOUS. Unknown UUIDs or names fail with NOT_FOUND. Account creation is internal. A pure transfer and an addon lookup never create accounts.

The only spendable amount is the nonnegative account balance in whole long units. Available plus reserved may never exceed maxBalance. Funds moved into a hold create room only as they are captured. This protects every release, including expiry. Configured transfer bounds cover ordinary payments. Holds use positive amounts subject to available balance, lifetime and active counts. Operator give and take mint or burn a positive amount. Set posts a signed difference and can target zero.

Reconciliation sums balances and remaining reserves with exact BigInteger diagnostics. Discrepancy equals available + addon holds + buy-request escrow + pending funds − minted + burned. It must be zero. Mint and burn counters are checked nonnegative long totals since inception. An overflow rejects the operation even if a later offset would fit. Operator reconciliation is read-only. Preserve a backup and investigate ledger and audit history if a discrepancy appears.

## Records and limits

Each committed operation advances a world sequence. Money operations append one immutable ledger group with all signed entries, references, final posting balances, transaction and request IDs, metadata, timestamp and any settlement legs. Sequences can have gaps in either history. Trim oldest complete groups and oldest audit rows after commit to their configured counts. A small retention setting can permanently shorten history, including on live updates. Closed hold retention never evicts active funds. Pagination uses an exclusive sequence cursor.

Vanilla permission level 2 gates other balances and all admin commands. Privileged balance edits, settings changes, import/export and hold inspection/recovery record actor UUID or source name, action, target, time and bounded summaries. Import records revisions. Reading balances, settings, history, audit and reconciliation has no side effects. Successful requests share one bounded cache, trimmed oldest first. Replays keep original receipts, including old hold snapshots. See [API](API.md).

## Item storage

Storage is the 36 main inventory slots including the hotbar. Armor, offhand, ender chest, carried cursor and open container slots are excluded. A Spec is the registry-aware STRICT_SINGLE_ITEM_CODEC representation of an item and Data Component patch, plus its verified stack limit. The encoded NBT is an opaque codec transport. Identity uses Minecraft's isSameItemSameComponents. Quantity is separate and ranges from 1 through the current stack maximum (at most 99). Reject invalid, oversized or lossy codec round trips.

Items.count and canRemove read actual storage. Remove stages exact matches across slots. Items.simulate runs the delivery planner without installation. Deliver merges like stacks then uses empty slots, placing each leftover stack in a new claim. Offline delivery puts all stacks in claims. Failing capacity rejects the entire action. Each call accepts up to 64 stacks. Claims have UUIDs, a source up to 48 characters, a description up to 96, a creation time and one stack. They never expire. Currency never enters a claim.

List uses an offset and 1–50 rows. Claim with one ID requires a full fit. Claim-all tries each remaining stack in insertion order on a private copy, skipping stacks that cannot fit. Missing component registrations preserve the claim and log a warning. Restore the required mod or registry before retrying. No overflow path drops an item.

## Time

Clock.systemUTC supplies epoch milliseconds. Periods.at accepts the clock and ZoneId from the current timezone setting. Keys contain DAY, WEEK or MONTH and the local starting date. Weeks start Monday. Start is inclusive and next is exclusive. Both use local start of day after calendar arithmetic, so DST, leap days and year boundaries retain their meaning. Playtime counts connected post-ticks at 20 ticks per second and carries the remainder across sessions. Offline time and stopped ticks earn no playtime.

## Trading units and accounting

The server uses the latest validated policies at execution. Every mutation requires a request UUID. Use the revision from the last query for edits and purchases. A changed catalog or target can return CONFLICT. Refresh before submitting a new intent. All player mutations require a live player. Buyers and sellers must differ.

- System and buyback quantities count complete offer units. A unit of two bread bought 32 times delivers 64 bread. Gross equals price times units. A system trade burns gross, consumes finite stock and records quota usage. Buyback removes the specified items with exact components and mints gross. Both reject partial fills, stale definitions and disabled offers. See [counter rules](CONTENT_MANAGEMENT.md).
- Listings and requests use individual items. The maximum in one lot is the smaller of maxQuantity and 64 times that item's verified stack maximum. System deliveries also allow at most 64 resulting stacks. Large lots split into legal stacks. Capacity failure aborts the transaction, including counters and fees.
- Fees.quote computes gross = unitPrice × quantity, buyer fee = floor(gross × buyerBps / 10000), seller tax = floor(gross × marketBps / 10000). Round independently once per purchase. Debit gross + buyer fee, credit gross − tax and burn both charges. For a request, substitute buyer rate zero and requestBps for the seller rate. Partial fills round separately. With 500 and 250 bps, three items at 40 cost 126 and pay 117. Fees and tax burn 9. Products for basis points use BigInteger. Final amounts and money counters use checked longs. Overflow aborts before installation.
- Charge and burn listingFee once on creation. Price and amount edits, cancellation, returning items and relisting have no additional fee. No fee refunds. An offline seller can receive proceeds subject to the same account cap. System revenue is burn outside the fee subtotal. Overview fee and tax totals start with Stage 06 and exclude external addons' undifferentiated burns.
- Requests move the full price into non-spendable escrow. Each fulfillment removes matching seller inventory, delivers to the requester or inbox, pays the seller and subtracts gross from escrow. Remaining escrow always equals price × remaining quantity. Cancellation and expiry refund that exact amount even offline. Available + holds + request reserves must fit maxBalance, preserving refund headroom. Pending monetary refunds are therefore always zero. Holds cannot capture request funds.

## Storefront lifecycle

A listing escrows real matching inventory at creation. Increasing quantity deposits the difference. Decreasing returns the difference or leaves everything unchanged on failure. A price edit changes no items. Quantities stay positive until sale, removal or expiry. All active, paused, locked and pending lots with remaining items count against both seller and shop limits. Removing the last item requires removal of the listing. A shop can be deleted only when it holds no escrow. Closing preserves escrow, lifetime and each listed flag. A paused listing can be edited and resumed without another deposit. Public browsing and buying require an open unlocked shop, a listed unlocked active listing and current time strictly before expiry. Owners cannot purchase or self-fulfill. See [moderation](MODERATION.md).

Market and request results sort newest or by ascending or descending unit price with UUID tie breaks. Search checks the stored item ID and server display name, seller or requester directory name and record UUID. Listing search also checks shop name. Cards quote one item. Requote a selected quantity with Market.quote. Sale summaries cover retained sales. Page offsets start at zero and limits clamp to 1–50.

Lifetimes are fixed at creation, including while hidden. Zero seconds disables scheduled expiry. Public views check deadlines immediately. Each sweep processes at most sweepSize scheduled lots and requests in deadline order. Closing a listing returns inventory first, then claim slots. Failed returns keep the full quantity in PENDING, hidden and unavailable. The sweep retries and login retries the owner's pending records. Restore missing registries, clear storage and collect claims before retrying. Successful retry leaves a closed record with zero escrow. Coin refunds do not wait on inventory.

## Daily claims and notifications

The server derives the local epoch day and next local midnight from its clock and timezone. A matching day rejects a second claim and a later stored day blocks clock rollback. Yesterday continues the streak, other past days start at one. The next reward position is 1 + ((next streak − 1) mod enabled cycle length). The view shows the retained stamp for today and the next eligible reward assuming consecutive claims. Disabled, empty or unavailable rewards fail closed. Delivery and coin mint must both succeed before a stamp is committed.

Age counts whole seconds since firstSeen. Playtime uses saved connected ticks. With antiAlt enabled, both minima must be met unless the account is trusted. Remaining seconds appear separately in Eligibility and as decimal age/play fields in the rejected receipt's before/after. A denial changes no history or streak. This deters casual alternate accounts. It does not detect linked accounts or IP addresses.

Calendar queries cover one month at a time from 24 months before the current month through next month. Stamps retain UTC time, local epoch day, position and reward ID as granted. Changing timezone never rewrites stamps. A forward day change may permit a new claim, a backward one can delay it. Retention counts claims, so older dates may have no retained marker. Claim history trims at the next successful claim.

The outbox stores a UUID, time, stable type, bounded parameters and read flag. Fetch newest first, count unread, mark one or all read. At the configured limit the oldest read notice goes first, otherwise the oldest unread notice rolls off. Notices summarize events. Ledger, sales, claim inbox and outstanding escrow have independent retention. Use the existing claim-all service to collect items.

A quota window earlier than the last recorded day, week or month has no available limited trades. When server time catches up, the saved usage is still in force. Dead or removed players are offline for delivery. A locked shop or listing blocks owner withdrawal, while safe operator returns and automatic expiry remain available.
