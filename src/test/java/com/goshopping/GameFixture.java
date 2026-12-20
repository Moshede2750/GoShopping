package com.goshopping;

import java.util.*;
import com.goshopping.api.Economy.*;
import com.goshopping.api.GameplayEvent;
import com.goshopping.Items.Spec;
import com.goshopping.Items.Stack;
import org.junit.jupiter.api.BeforeEach;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;

abstract class GameFixture extends Fixture {
    final Spec apple = new Spec("minecraft:apple",64), named = new Spec("apple/special",64);
    final Map<UUID,Stack[]> inventories = new HashMap<>();
    final List<GameplayEvent.Change> changes = new ArrayList<>();
    UUID stale;
    final Items.Storage storage = new Items.Storage() {
        public Stack[] read(UUID player) { return inventories.getOrDefault(player,new Stack[0]).clone(); }
        public void validate(Spec spec) { check(!spec.encoded().startsWith("missing"),ITEM); }
        public boolean same(Spec left, Spec right) { return left.equals(right); }
        public void replace(UUID player, Stack[] before, Stack[] after) {
            check(!player.equals(stale) && Arrays.equals(before,read(player)),CONFLICT);
            inventories.put(player,after);
        }
    };
    Gameplay game;
    Market m;
    Operations ops;
    Catalog c;
    GameData g;

    @BeforeEach void start() {
        inventories.put(A,new Stack[4]);
        inventories.put(B,new Stack[]{new Stack(apple,64),new Stack(named,10),null,null});
        connect();
    }

    void connect() {
        e.changes = changes::add;
        game = new Gameplay(e,new Items(e,storage));
        m = game.market;
        ops = game.ops;
        c = game.catalog;
        g = game.g;
    }

    void reboot() { reload(); connect(); }

    UUID created(Result r) { return UUID.fromString(ok(r).transaction().metadata().get("id")); }
    UUID shop() { return created(m.saveShop(id(),B,null,0,"Apple Store","fruit",apple,true)); }
    UUID listing(UUID shop) { return created(m.list(id(),B,shop,apple,10,50)); }
    UUID order() { return created(m.request(id(),A,apple,10,50)); }
    long rev(UUID id) { return m.listing(id).revision(); }
    Result change(UUID id, Market.Edit edit, long value) { return m.edit(id(),B,id,rev(id),edit,value); }
    int count(UUID player) { return game.items.count(player,apple); }
    Result catalog(Catalog.Edit edit, String id, String arg) { return c.edit(OP,id(),g.revision,edit,id,arg); }
    Result trade(Kind kind, String id, int n) { return c.trade(id(),A,kind,id,n,g.revision); }
}
