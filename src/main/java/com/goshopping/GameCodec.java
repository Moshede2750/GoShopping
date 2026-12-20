package com.goshopping;

import com.google.gson.*;
import com.mojang.serialization.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.goshopping.GameData.*;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

// One independent UTF-8 row per record, with a mandatory table manifest.
final class GameCodec {
    private record Header(int version, long revision, long fees, long taxes, List<Integer> sizes) {}
    private record Row(String key, JsonElement value) {}
    private static final Codec<List<ByteBuffer>> ROWS = Codec.BYTE_BUFFER.listOf(1,500000);

    private static ByteBuffer bytes(Object data) {
        byte[] raw = JSON.toJson(data).getBytes(StandardCharsets.UTF_8);
        check(raw.length <= 262144,LIMIT);
        return ByteBuffer.wrap(raw);
    }

    static net.minecraft.nbt.Tag save(GameData g) {
        List<ByteBuffer> rows = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        rows.add(null);
        for (Map<?,?> table : List.of(g.definitions,g.stock,g.counters,g.shops,g.listings,g.orders,
                g.daily,g.notices,g.lastReport,g.reports,g.categories)) {
            sizes.add(table.size());
            table.forEach((k,v) -> rows.add(bytes(new Row(k.toString(),JSON.toJsonTree(v)))));
        }
        sizes.add(g.sales.size());
        g.sales.forEach(sale -> rows.add(bytes(sale)));
        rows.set(0,bytes(new Header(2,g.revision,g.fees,g.taxes,sizes)));
        return ROWS.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE,rows).getOrThrow();
    }

    private final Iterator<ByteBuffer> input;
    private final Iterator<Integer> sizes;

    private GameCodec(net.minecraft.nbt.Tag tag, GameData g) {
        input = ROWS.parse(net.minecraft.nbt.NbtOps.INSTANCE,tag).getOrThrow().iterator();
        Header h = read(Header.class);
        check(h.version == 1 || h.version == 2,CONTENT);
        g.revision = h.revision;
        g.fees = h.fees;
        g.taxes = h.taxes;
        sizes = h.sizes.iterator();
        table(g.definitions,String.class,Definition.class);
        table(g.stock,String.class,Long.class);
        table(g.counters,String.class,Usage.class);
        table(g.shops,UUID.class,Shop.class);
        table(g.listings,UUID.class,Listing.class);
        table(g.orders,UUID.class,Order.class);
        table(g.daily,UUID.class,Daily.class);
        for (int n = size(); n > 0; n--) {
            Row row = read(Row.class);
            List<Notice> notices=List.of(JSON.fromJson(row.value,Notice[].class));
            check(Engine.sorted(row.value).equals(Engine.sorted(JSON.toJsonTree(notices))),INVALID);
            check(g.notices.put(UUID.fromString(row.key),notices) == null,INVALID);
        }
        table(g.lastReport,UUID.class,Long.class);
        table(g.reports,UUID.class,Report.class);
        if(h.version==1) Categories.upgrade(g);
        else table(g.categories,String.class,Category.class);
        for (int n = size(); n > 0; n--) g.sales.add(read(Sale.class));
        check(!input.hasNext() && !sizes.hasNext(),INVALID);
        g.initialized = true;
    }

    static void load(net.minecraft.nbt.Tag tag, GameData g) { new GameCodec(tag,g); }

    private int size() {
        int count = sizes.next();
        check(count >= 0 && count <= 100000,LIMIT);
        return count;
    }

    private <K,V> void table(Map<K,V> map, Class<K> key, Class<V> type) {
        for (int n = size(); n > 0; n--) {
            Row row = read(Row.class);
            V value = JSON.fromJson(row.value,type);
            check(value != null && Engine.sorted(JSON.toJsonTree(value)).toString()
                .equals(Engine.sorted(row.value).toString()),INVALID);
            check(value != null && map.put(JSON.fromJson(new JsonPrimitive(row.key),key),value) == null,INVALID);
        }
    }

    private <T> T read(Class<T> type) {
        ByteBuffer buf = input.next().duplicate();
        check(buf.remaining() <= 262144,LIMIT);
        try {
            var tree=JsonParser.parseString(StandardCharsets.UTF_8.newDecoder().decode(buf).toString());
            T record=JSON.fromJson(tree,type);
            check(record!=null && Engine.sorted(tree).toString().equals(Engine.sorted(JSON.toJsonTree(record)).toString()),INVALID);
            return record;
        }
        catch (java.nio.charset.CharacterCodingException ex) { throw new Failure(INVALID); }
    }
}
