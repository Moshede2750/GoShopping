# Coin settlement API v1

Use the [server API](API.md) for independently named addons that need coin escrow. The service owns spendable balances and hold records. Store the returned Key and request IDs in your own order records. Never maintain a parallel authoritative balance. This interface has no item escrow access.

## Lifecycle

```text
spendable --hold--> ACTIVE --partial capture or release--> ACTIVE
                       |
                       +--last capture----> CAPTURED or MIXED
                       +--last release----> RELEASED or MIXED
                       +--expiry sweep----> EXPIRED
                       +--admin recovery--> RECOVERED

capture  -> named accounts plus explicit burn
release  -> original owner only
```

A Key pairs the caller namespace with a server-generated UUID. Economy.find reads a retained snapshot. Hold.remaining equals amount minus captured and released. Closing never changes the recorded original amount. Closed snapshots age out according to closedHolds. Active reservations remain until resolved. Expiry and recovery statuses describe the final action even after a partial capture.

## Calls

- `hold(request, namespace, owner, amount, purpose, metadata, expires)` moves positive spendable units into non-spendable escrow. Purpose is plain text up to 96 characters. Metadata follows the [API limits](API.md). Pass an absolute future epoch millisecond time no later than now plus holdSeconds, or zero for that maximum. Read `result.holds().getFirst().key()` on success.
- `capture(request, namespace, key, amount, credits, burn)` consumes a positive remaining amount. Every credit is positive. Burn must be nonnegative. The exact sum of credits and burn must equal amount. For a retained fee, credit its known account. For a destroyed fee, include it in burn. Burn-only legs use an empty map.
- `release(request, namespace, key, amount)` refunds a positive amount only to the original owner. There is no caller-selected release recipient.
- `settle(request, namespace, legs)` applies 1–16 ordered legs with up to 32 credit destinations in aggregate. All keys must belong to the same caller. Repeated keys see earlier legs. The receipt contains the exact ordered legs, signed balance and escrow entries, aggregate burn and one final snapshot for each changed hold. Any rejected leg aborts the whole group.
- `find(key)` returns an immutable snapshot or an empty Optional. Retry receipts reflect the original commit. Read again for the latest status.

## Example

With a known buyer holding at least 100 units, reserve 100, then credit the seller 57, burn 3 and return 40 together. The caller supplies two durable, distinct UUIDs.

```java
import com.goshopping.api.Economy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class Settlement {
    static Economy.Result fill(Economy api, UUID reserveId, UUID fillId,
                               UUID buyer, UUID seller, String orderId) {
        var reserve = api.hold(reserveId, "example", buyer, 100L, "purchase",
                               Map.of("order", orderId), 0L);
        if (!reserve.ok()) return reserve;
        var key = reserve.holds().getFirst().key();
        var payment = Economy.Leg.capture(key, 60L, Map.of(seller, 57L), 3L);
        var change = Economy.Leg.release(key, 40L);
        return api.settle(fillId, "example", List.of(payment, change));
    }
}
```

Reservation and settlement are two commits. Persist the reservation key before settling in production. On settlement failure the reservation remains available according to its lifetime. To split settlement over time use capture and release with separate request IDs. For a multi-order batch, pass legs using different keys in the same namespace.

## Limits, authorization and recovery

The default maximum lifetime is 86400 seconds with 1024 active holds per namespace, 32 per owner across namespaces and 16384 globally. See [settings](SETTINGS.md) for changes. Available plus held stays within maxBalance, so refunds retain headroom. The server sweeps the earliest expired active holds every 20 ticks, up to sweepSize. Ordinary settlement rejects expired holds immediately. A level-2 operator may inspect and release through [commands](COMMANDS.md). Recovery and expiry refund only the remainder, append ledger groups and trigger post-commit events. Operator inspection and recovery are audited.

A mismatched caller returns FORBIDDEN. Invalid or missing keys return INVALID or NOT_FOUND. Check EXPIRED, CLOSED, LIMIT, AMOUNT, RANGE, UNBALANCED, FUNDS, CAP, OVERFLOW, RATE, CONFLICT and BUSY using the [result table](API.md). Namespace ownership is a server-side programming contract. Installed Java mods share a process and can impersonate a namespace. Only install trusted mods. Derive namespace, debit authority, owner, price, recipients and fees on the server. Never forward unvalidated client input.

Active reserves are included in reconciliation and survive world saves together with idempotency receipts. Schema 1 inputs without reservations migrate to an empty hold set. Schema 2 preserves original and latest request references. See [schema and recovery](DATA_SCHEMA.md) and [atomicity limits](ARCHITECTURE.md).

The executable [independent consumer](../src/test/java/example/SettlementConsumer.java) uses only Economy and its public records. The host advances time, reloads the world and performs privileged recovery. A late retry after receipt expiration returns CONFLICT for a recorded UUID. Query the current hold before deciding how to proceed. Never treat a lost receipt as evidence of a failed charge.
