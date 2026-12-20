package com.goshopping.api;

import com.goshopping.GoShopping;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/**
 * Go Shopping API v1. Use only on the owning server thread while the world is live.
 * Treat request IDs as globally unique. All times are UTC epoch milliseconds.
 */
public interface Economy {
    /** Obtain the current world's facade. Do not cache across server stops. */
    static Economy of(MinecraftServer server) { return GoShopping.economy(server); }

    /** Stable failure codes. Only OK is committed. */
    enum Code {
        OK, INVALID, NOT_FOUND, AMBIGUOUS, SELF, AMOUNT, RANGE, FUNDS, CAP, OVERFLOW,
        CONFLICT, FORBIDDEN, LIMIT, EXPIRED, CLOSED, UNBALANCED, FULL, OFFLINE,
        ITEM, SETTING, IO, UNAVAILABLE, RATE, BUSY,
        DISABLED, STOCK, QUOTA, MISSING_ITEMS, LOCKED, HIDDEN, DUPLICATE, CLAIMED, CLOCK,
        INELIGIBLE, SCHEDULE, EMPTY_TEXT, LONG_TEXT, BLOCKED, CHARACTERS, CONTENT
    }

    /** Configured names and symbol for display or synchronization. */
    record Currency(String singular, String plural, String chinese, String symbol) {
        /** Select the server-configured label. */
        public String name(long amount, boolean zh) {
            return zh ? chinese : amount == 1 ? singular : plural;
        }
        /** Group exact integral units without conversion to floating point. */
        public String number(long amount) { return String.format(Locale.ROOT, "%,d", amount); }
    }

    /** An opaque hold key, including its owning namespace. */
    record Key(String namespace, UUID id) {
        @Override public String toString() { return namespace + ":" + id; }
    }

    /** Lifecycle of an escrow reservation. */
    enum Status { ACTIVE, CAPTURED, RELEASED, MIXED, EXPIRED, RECOVERED }

    /** Immutable reservation snapshot, including its first and most recent requests. */
    record Hold(Key key, UUID owner, String purpose, Map<String,String> metadata, long amount,
                long captured, long released, Status status, long created, long expires,
                UUID request, UUID lastRequest) {
        public Hold { metadata = Map.copyOf(metadata); }
        /** Coins still reserved for this owner. */
        public long remaining() { return Math.subtractExact(Math.subtractExact(amount, captured), released); }
    }

    /** Explicit settlement instruction. A release has no credits or burn. */
    record Leg(Key key, long amount, boolean release, Map<UUID,Long> credits, long burn) {
        public Leg { credits = Map.copyOf(credits); }
        /** Credit one or more accounts and/or burn coins. */
        public static Leg capture(Key key, long amount, Map<UUID,Long> credits, long burn) {
            return new Leg(key, amount, false, credits, burn);
        }
        /** Refund the owner exclusively. */
        public static Leg release(Key key, long amount) { return new Leg(key, amount, true, Map.of(), 0); }
    }

    /** Signed account and escrow changes. Counterparty and hold are optional. */
    record Entry(UUID player, long delta, long balance, long escrowDelta, UUID counterparty, Key hold) {}

    /** One indivisible ledger group. Legs record the complete capture, release and burn breakdown. */
    record Transaction(long sequence, UUID id, long time, UUID request, String type,
                       Map<String,String> metadata, List<Entry> entries, List<Leg> legs,
                       long minted, long burned) {
        public Transaction {
            metadata = Map.copyOf(metadata);
            entries = List.copyOf(entries);
            legs = List.copyOf(legs);
        }
    }

    /** Money successes include a transaction and the final snapshots of changed holds. */
    record Result(Code code, Transaction transaction, List<Hold> holds, String before, String after, int count) {
        public Result { holds = List.copyOf(holds); }
        /** True for a commit or its exact replay. */
        public boolean ok() { return code == Code.OK; }
    }

    /** Query a known player's spendable funds. */
    OptionalLong balance(UUID player);
    /** Unknown accounts are never implicitly created by addons. */
    default boolean exists(UUID player) { return balance(player).isPresent(); }
    /** Current currency display settings. */
    Currency currency();
    /** Newest groups first, exclusive sequence cursor, zero starts at the newest. */
    List<Transaction> history(UUID player, long before, int limit);
    /** Read an immutable reservation by its full key. */
    Optional<Hold> find(Key key);
    /** Transfer with a namespace:path reason and bounded metadata. */
    Result transfer(UUID request, UUID from, UUID to, long amount, String reason, Map<String,String> metadata);
    /** Reserve spendable funds. A zero expiry selects the configured maximum lifetime. */
    Result hold(UUID request, String namespace, UUID owner, long amount, String purpose,
                Map<String,String> metadata, long expires);
    /** Settle a single capture with an explicit balanced allocation. */
    Result capture(UUID request, String namespace, Key key, long amount, Map<UUID,Long> credits, long burn);
    /** Return some or all remaining funds to the owner. */
    Result release(UUID request, String namespace, Key key, long amount);
    /** Execute ordered legs together, with one transaction and one request ID. */
    Result settle(UUID request, String namespace, List<Leg> legs);
}
