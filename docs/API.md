# Go Shopping addon API v1

Use `com.goshopping:goshopping-neoforge:1.0.0` from the workspace Maven repository and declare a required dependency on `goshopping` for integrations that require money. Install Fenestra UI 1.3.1 separately. An optional integration must isolate these imports until it has checked the mod is present. Only `com.goshopping.api` is the supported addon surface. The API is additive within v1.

## Server calls

Call on the owning logical server thread during normal gameplay after server startup. Queue work from other threads via MinecraftServer.execute. Never retain the facade across stops or worlds. Economy.of and wrong-thread use throw IllegalStateException when the session or thread is invalid. A missing account yields an empty OptionalLong. History returns up to 50 immutable groups, newest first. Pass zero for the first cursor and the last sequence for the next page. Each transaction may include other affected accounts. Authorize viewers before exposing history.

```java
import com.goshopping.api.Economy;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

final class PlayerPayments {
    static Economy.Result pay(MinecraftServer server, UUID request, UUID from, UUID to, long units) {
        Economy api = Economy.of(server);
        return api.transfer(request, from, to, units, "example:invoice", Map.of("kind", "service"));
    }

    static String summary(MinecraftServer server, UUID player) {
        Economy api = Economy.of(server);
        if (!api.exists(player)) return "Unknown account";
        long units = api.balance(player).orElseThrow();
        var display = api.currency();
        var recent = api.history(player, 0, 10);
        return display.symbol() + display.number(units) + " " + display.name(units, false)
            + " (" + recent.size() + ")";
    }
}
```

The example summary is diagnostic. For localized player feedback use translation keys with Currency.number, symbol and names selected by language. Currency is an immutable snapshot. Refresh it after settings changes.

## Requests and events

Use a fresh random UUID for each logical mutation and persist it with your intent. Retrying the exact operation within the configured cache horizon returns the original immutable Result. The world cache binds the action, scope and all arguments using SHA-256 of canonical JSON. Map order is irrelevant. Leg order matters. Reuse with changed parameters yields CONFLICT. Only successes are cached. The cache is bounded by count and time and persists with world saves. After eviction or timeout, a committed ID returns CONFLICT. Use a nonzero UUID. Reconcile uncertain outcomes through history, the current hold and your own operation log before issuing any new intent. Older worlds can recover only request IDs still in receipts, ledger groups or holds. See [storage bounds](DATA_SCHEMA.md).

Result.code is the outcome. Check ok() before reading transaction. A successful money receipt has a UUID, monotonic sequence, UTC time, request, type, entries, metadata, mint/burn totals and settlement details where applicable. The reason passed to transfer is its extension type. Use a lowercase namespace of 1–48 letters, digits, dots, underscores or hyphens, a colon and a nonempty path using the same alphabet plus slash. Total length is at most 96. Metadata has up to six namespace-shaped keys with plain values up to 96 characters. Keep secrets out of ledger data.

Subscribe with `NeoForge.EVENT_BUS.addListener((TransactionEvent e) -> observe(e.result()))` in your mod, with an observer accepting Economy.Result. One non-cancellable event follows each successful new money group including opening, expiry, recovery and batch. A replay emits none. Its server() identifies the source. The installed state is already queryable. Reentrant mutations return BUSY. Defer follow-up mutations to a later server tick. A throwing listener is logged and cannot roll back the commit. Other listeners may miss that dispatch, so use history for recovery.

## Result codes

| Codes | Meaning |
| --- | --- |
| OK | Commit or replay |
| INVALID, AMOUNT, RANGE | Malformed input, invalid whole amount or configured range violation |
| NOT_FOUND, AMBIGUOUS, SELF | Missing record, conflicting directory names or self-payment |
| FUNDS, CAP, OVERFLOW | Insufficient funds, insufficient balance headroom or integer overflow |
| CONFLICT, FORBIDDEN | Conflicting request/revision or unauthorized action |
| LIMIT, EXPIRED, CLOSED, UNBALANCED | Bound exceeded, hold expired, already closed or invalid settlement allocation |
| RATE, BUSY | Rate budget exhausted or nested mutation |
| FULL, OFFLINE, ITEM | Internal inventory/inbox capacity, unavailable player or invalid/missing item |
| SETTING, IO, UNAVAILABLE | Internal settings validation, file failure or unavailable session |

See [settlement API](SETTLEMENT_API.md) for escrow semantics and trust assumptions.

## Stage 06 additions

Use `MarketView.of(server).listings(sellerUuid, 0, 20)` and `MarketView.of(server).requests("minecraft:apple", 0, 20)` on the live server thread. Both return immutable pages, capped at 50 records, containing offer ID, owner UUID, plain label, opaque encoded item and maximum, price before fees, remaining individual count, deadline and revision. Search input is at most 128 UTF-16 units. Only publicly available records appear. An expired, unlisted, locked or closed-shop lot is excluded. Never treat a read snapshot as authorization to trade.

Subscribe to GameplayEvent on NeoForge.EVENT_BUS. Read change().action(), id(), detail() and sequence(). Mutations dispatch the transaction event when applicable, then gameplay changes in plan order, then inbox delivery changes. Delivery identifies recipient and new stack count. All occur synchronously after installation. Observer errors are logged. Reentry and replay rules are unchanged. Report and moderation operations dispatch only the reduced gameplay change to protect private case data. Their operation codes include the action or review outcome. Report ID and target are public event identifiers. No reporter identity or comment is sent.

| Action families | Detail |
| --- | --- |
| shop.create, shop.update, shop.close, shop.open, shop.pause, shop.delete | Shop ID with open state or deletion |
| listing.create, listing.price, listing.quantity, listing.unlist, listing.relist, listing.sale, listing.remove, listing.expire, return.resolved | Listing ID and resulting lifecycle |
| request.create, request.fulfill, request.cancel, request.expire | Request ID and resulting lifecycle |
| daily.claim, inbox.delivered, notice.read | Player and reward ID, new claim count or read selection |
| catalog actions, system.buy, buyback.sell | Entry or import mode and revision or unit count |
| report.create, report.dismissed, report.resolved, report.action_taken | Case and target IDs |
| moderate.hide, moderate.clear, moderate.remove, moderate.close, moderate.reopen, moderate.unlock | Target and lifecycle or lock state |

Account history also includes zero-delta player actions. Request escrow postings have an escrowDelta with no hold key. Keep existing hold operations scoped to their real Key. A sale receipt carries id, quantity, gross, buyer surcharge, tax and net. New codes cover DISABLED, STOCK, QUOTA, MISSING_ITEMS, LOCKED, HIDDEN, DUPLICATE, CLAIMED, CLOCK, INELIGIBLE, SCHEDULE, EMPTY_TEXT, LONG_TEXT, BLOCKED, CHARACTERS and CONTENT. See [rules](ECONOMY_RULES.md) and [moderation](MODERATION.md).
