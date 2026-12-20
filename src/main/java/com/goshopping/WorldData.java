package com.goshopping;

import com.google.gson.*;
import com.goshopping.api.Economy.*;
import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.goshopping.State.*;
import static com.goshopping.SettingsService.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class WorldData extends SavedData {
    private record Player(UUID id, Account account) {}
    private record Request(UUID id, Cached cached) {}
    private record Snapshot(int schema, long sequence, long revision, long minted, long burned,
                            Settings settings, List<Player> players, List<Hold> holds, List<Transaction> ledger,
                            List<Audit> audit, List<Claim> claims, List<Request> cache) {}

    // UTF-8 rows avoid NBT's short string limit, including for a full batch receipt.
    private static <T> Codec<T> row(Class<T> type) {
        return Codec.BYTE_BUFFER.comapFlatMap(buf -> {
            try {
                check(buf.remaining() <= 131072, LIMIT);
                String value = StandardCharsets.UTF_8.newDecoder().decode(buf.duplicate()).toString();
                T record = JSON.fromJson(value,type);
                check(record != null,INVALID);
                return DataResult.success(record);
            } catch (Exception | StackOverflowError ex) {
                return DataResult.error(() -> "Invalid " + type.getSimpleName() + " row");
            }
        // NbtOps writes the entire backing capacity, including any unused encoder padding.
        }, value -> ByteBuffer.wrap(JSON.toJson(value).getBytes(StandardCharsets.UTF_8)));
    }

    private static final Codec<Snapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.intRange(1,3).fieldOf("schema").forGetter(Snapshot::schema),
        Codec.LONG.fieldOf("sequence").forGetter(Snapshot::sequence),
        Codec.LONG.fieldOf("revision").forGetter(Snapshot::revision),
        Codec.LONG.fieldOf("minted").forGetter(Snapshot::minted),
        Codec.LONG.fieldOf("burned").forGetter(Snapshot::burned),
        row(Settings.class).fieldOf("settings").forGetter(Snapshot::settings),
        row(Player.class).listOf(0,100000).fieldOf("players").forGetter(Snapshot::players),
        row(Hold.class).listOf(0,20480).fieldOf("holds").forGetter(Snapshot::holds),
        row(Transaction.class).listOf(0,20000).fieldOf("ledger").forGetter(Snapshot::ledger),
        row(Audit.class).listOf(0,10000).fieldOf("audit").forGetter(Snapshot::audit),
        row(Claim.class).listOf(0,16384).fieldOf("claims").forGetter(Snapshot::claims),
        row(Request.class).listOf(0,4096).fieldOf("cache").forGetter(Snapshot::cache)
    ).apply(i,Snapshot::new));

    final State state;
    private final CompoundTag original;

    WorldData(State state) { this(state,new CompoundTag()); }
    private WorldData(State state, CompoundTag original) { this.state = state; this.original = original; }

    @Override public CompoundTag save(CompoundTag out, HolderLookup.Provider registries) {
        if (state == null) return original.copy();
        Snapshot snapshot = new Snapshot(state.game.initialized ? 3 : 2,state.sequence,state.revision,state.minted,state.burned,state.settings,
            state.accounts.entrySet().stream().map(e -> new Player(e.getKey(),e.getValue())).toList(),
            List.copyOf(state.holds.values()),List.copyOf(state.ledger),List.copyOf(state.audit),
            state.inbox.values().stream().flatMap(List::stream).toList(),
            state.cache.entrySet().stream().map(e -> new Request(e.getKey(),e.getValue())).toList());
        if (state.game.initialized) out.put("gameplay",GameCodec.save(state.game));
        ListTag chunks = new ListTag();
        var ids = state.committed.iterator();
        for (int left = state.committed.size(); left > 0; left -= 4096) {
            long[] block = new long[2 * Math.min(4096,left)];
            for (int i = 0; i < block.length; i += 2) {
                UUID id = ids.next();
                block[i] = id.getMostSignificantBits();
                block[i+1] = id.getLeastSignificantBits();
            }
            chunks.add(new LongArrayTag(block));
        }
        out.put("committed",chunks);
        out.putInt("committedCount",state.committed.size());
        return out.merge(original).merge((CompoundTag)CODEC.encodeStart(NbtOps.INSTANCE,snapshot).getOrThrow());
    }

    static WorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        try {
            check(tag.contains("schema",Tag.TAG_INT), INVALID);
            int version = tag.getInt("schema");
            CompoundTag source = tag.copy();
            if (version == 1 && !source.contains("holds")) source.put("holds",new ListTag());
            Snapshot data = CODEC.parse(NbtOps.INSTANCE,source).getOrThrow();
            if (version==3) {
                // Reject missing numeric and boolean fields that Gson would silently default.
                for (String table : List.of("players","holds","ledger","audit","claims","cache")) {
                    var rows=source.getList(table,Tag.TAG_BYTE_ARRAY);
                    List<?> values=switch(table) {
                        case "players" -> data.players();
                        case "holds" -> data.holds();
                        case "ledger" -> data.ledger();
                        case "audit" -> data.audit();
                        case "claims" -> data.claims();
                        default -> data.cache();
                    };
                    check(rows.size()==values.size(),INVALID);
                    for (int i=0;i<rows.size();i++) {
                        var raw=JsonParser.parseString(new String(((ByteArrayTag)rows.get(i)).getAsByteArray(),StandardCharsets.UTF_8));
                        check(Engine.sorted(raw).toString().equals(Engine.sorted(JSON.toJsonTree(values.get(i))).toString()),INVALID);
                    }
                }
            }
            State state = restore(data);
            boolean upgrade = !source.contains("committed") && !source.contains("committedCount");
            if (upgrade) {
                state.committed.addAll(state.cache.keySet());
                state.ledger.forEach(tx -> state.committed.add(tx.request()));
                state.holds.values().forEach(h -> {
                    state.committed.add(h.request());
                    state.committed.add(h.lastRequest());
                });
            } else {
                check(source.get("committed") instanceof ListTag && source.contains("committedCount",Tag.TAG_INT),INVALID);
                int count = source.getInt("committedCount");
                ListTag blocks = (ListTag)source.get("committed");
                check(count >= 0 && count <= State.MAX_REQUESTS && blocks.size() == (count+4095)/4096,INVALID);
                for (Tag tagBlock : blocks) {
                    check(tagBlock instanceof LongArrayTag,INVALID);
                    long[] block = ((LongArrayTag)tagBlock).getAsLongArray();
                    check(block.length == 2*Math.min(4096,count-state.committed.size()),INVALID);
                    for (int i=0; i<block.length; i+=2)
                        check(state.committed.add(new UUID(block[i],block[i+1])),INVALID);
                }
                check(state.committed.size() == count,INVALID);
                source.remove("committed");
                source.remove("committedCount");
            }
            if (version == 3) {
                JsonObject settings = JsonParser.parseString(new String(source.getByteArray("settings"),StandardCharsets.UTF_8))
                    .getAsJsonObject();
                check(Engine.sorted(settings).toString().equals(Engine.sorted(JSON.toJsonTree(state.settings)).toString()),SETTING);
                GameCodec.load(source.get("gameplay"),state.game);
                state.game.validate(state);
                source.remove("gameplay");
            } else check(!source.contains("gameplay"),INVALID);
            check(Engine.totals(state).discrepancy().signum() == 0,UNBALANCED);
            for (String key : List.of("schema","sequence","revision","minted","burned","settings",
                "players","holds","ledger","audit","claims","cache")) source.remove(key);
            WorldData world = new WorldData(state,source);
            if (upgrade || version == 1 || state.game.migrated || state.settings != data.settings()) world.setDirty();
            return world;
        } catch (RuntimeException | StackOverflowError ex) {
            Engine.LOG.error("Go Shopping disabled for this world. Retaining unreadable economy data for recovery",ex);
            return new WorldData(null,tag.copy());
        }
    }

    private static State restore(Snapshot data) {
        State s = new State();
        check(data.sequence() >= 0 && data.revision() >= 0 && data.minted() >= data.burned() && data.burned() >= 0,INVALID);
        s.sequence = data.sequence();
        s.revision = data.revision();
        s.minted = data.minted();
        s.burned = data.burned();
        try {
            data.settings().validate();
            s.settings = data.settings();
        } catch (RuntimeException ex) {
            if (data.schema() == 3) throw ex;
            Engine.LOG.error("Invalid economy settings. Trying safe defaults",ex);
        }
        for (Player player : data.players()) {
            Account a = player.account();
            text(a.name(),64);
            if (data.schema() == 1 && a.firstSeen() == 0)
                a = new Account(a.balance(),a.created(),a.name(),a.created(),Math.max(a.created(),a.lastSeen()),0,0);
            check(a.created() >= 0 && a.firstSeen() >= a.created() && a.lastSeen() >= a.firstSeen()
                && a.playtimeSeconds() >= 0 && a.extraTicks() >= 0 && a.extraTicks() < 20 && a.balance() >= 0
                && player.id() != null && s.accounts.put(player.id(),a) == null,INVALID);
        }
        int active = 0;
        for (Hold h : data.holds()) {
            key(h.key());
            text(h.purpose(),96);
            metadata(h.metadata());
            check(s.accounts.containsKey(h.owner()) && h.amount() > 0 && h.captured() >= 0 && h.released() >= 0
                && h.remaining() >= 0 && h.created() >= 0 && h.expires() > h.created() && h.status() != null
                && (h.remaining() > 0) == (h.status() == Status.ACTIVE) && h.request() != null
                && h.lastRequest() != null && s.holds.put(h.key(),h) == null,INVALID);
            if (h.remaining() > 0) active++;
        }
        check(active <= 16384 && s.holds.size()-active <= s.settings.closedHolds(),LIMIT);
        Set<UUID> ids = new HashSet<>();
        for (Claim claim : data.claims()) {
            text(claim.source(),48);
            text(claim.description(),96);
            check(claim.id() != null && ids.add(claim.id()) && s.accounts.containsKey(claim.player())
                && claim.stack() != null && claim.time() >= 0,ITEM);
            s.inbox.computeIfAbsent(claim.player(),k -> new ArrayList<>()).add(claim);
        }
        s.inbox.replaceAll((id,list) -> List.copyOf(list));
        long previous = 0;
        for (Transaction tx : data.ledger()) {
            text(tx.type(),96);
            metadata(tx.metadata());
            check(tx.sequence() > previous && tx.sequence() <= s.sequence && tx.id() != null && ids.add(tx.id())
                && tx.request() != null && tx.time() >= 0 && tx.entries().size() <= 48 && tx.legs().size() <= 16
                && tx.entries().stream().allMatch(e -> s.accounts.containsKey(e.player()) && e.balance() >= 0),INVALID);
            java.math.BigInteger net = java.math.BigInteger.ZERO;
            for (Entry entry : tx.entries())
                net = net.add(java.math.BigInteger.valueOf(entry.delta())).add(java.math.BigInteger.valueOf(entry.escrowDelta()));
            check(tx.minted() >= 0 && tx.burned() >= 0 &&
                net.equals(java.math.BigInteger.valueOf(tx.minted()-tx.burned())),UNBALANCED);
            s.ledger.add(tx);
            previous = tx.sequence();
        }
        previous = 0;
        for (Audit audit : data.audit()) {
            text(audit.actor(),96);
            text(audit.action(),96);
            text(audit.target(),128);
            check(audit.sequence() > previous && audit.sequence() <= s.sequence && audit.time() >= 0
                && audit.before().length() <= 128 && audit.after().length() <= 128,INVALID);
            s.audit.add(audit);
            previous = audit.sequence();
        }
        for (Request r : data.cache()) {
            Cached c = r.cached();
            check(r.id() != null && c.signature().matches("[0-9a-f]{64}") && c.time() >= 0 && c.result().ok()
                && c.result().holds().size() <= 16 && (c.result().transaction() == null ||
                r.id().equals(c.result().transaction().request())) && s.cache.put(r.id(),c) == null,INVALID);
        }
        check(s.cache.size() <= s.settings.cacheSize() && s.audit.size() <= s.settings.auditSize()
            && s.ledger.size() <= s.settings.ledgerSize(),INVALID);
        return s;
    }
}
