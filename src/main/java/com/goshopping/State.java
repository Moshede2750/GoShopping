package com.goshopping;

import com.goshopping.api.Economy.*;
import java.util.*;

final class State {
    record Account(long balance, long created, String name, long firstSeen, long lastSeen,
                   long playtimeSeconds, int extraTicks) {
        Account money(long next) {
            return new Account(next, created, name, firstSeen, lastSeen, playtimeSeconds, extraTicks);
        }
        Account seen(String latest, long time, int ticks) {
            int total = Math.addExact(extraTicks, ticks);
            return new Account(balance, created, latest, firstSeen, Math.max(lastSeen, time),
                Math.addExact(playtimeSeconds, total / 20), total % 20);
        }
    }

    record Audit(long sequence, long time, String actor, String action, String target, String before, String after) {}
    record Cached(String signature, long time, Result result) {}
    record Claim(UUID id, UUID player, long time, String source, String description, Items.Stack stack) {}

    final GameData game = new GameData();
    SettingsService.Settings settings = SettingsService.Settings.defaults();
    long revision, sequence, minted, burned;
    final Map<UUID,Account> accounts = new LinkedHashMap<>();
    final Map<Key,Hold> holds = new LinkedHashMap<>();
    final Map<UUID,List<Claim>> inbox = new HashMap<>();
    final Deque<Transaction> ledger = new ArrayDeque<>();
    final Deque<Audit> audit = new ArrayDeque<>();
    // Receipt eviction must never make a caller-supplied operation executable again.
    static final int MAX_REQUESTS = 4_194_304;
    final Set<UUID> committed = new HashSet<>();
    final LinkedHashMap<UUID,Cached> cache = new LinkedHashMap<>();
}
