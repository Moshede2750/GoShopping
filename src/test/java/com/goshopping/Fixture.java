package com.goshopping;

import java.util.*;
import java.time.*;
import java.nio.file.Path;
import com.goshopping.api.Economy.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

abstract class Fixture {
    static final UUID A = new UUID(1,1), B = new UUID(2,2);
    static final Admin OP = new Admin("operator",() -> true), USER = new Admin("user",() -> false);
    @TempDir Path dir;
    final Thread thread = Thread.currentThread();
    final List<Result> events = new ArrayList<>();
    Instant now = Instant.parse("2024-02-29T12:00:00Z");
    final Clock clock = new Clock() {
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now,zone); }
        public Instant instant() { return now; }
    };
    Engine e;
    int dirty;

    Engine open(State state) {
        return new Engine(state,dir,clock,() -> thread == Thread.currentThread(),() -> dirty++,events::add);
    }

    @BeforeEach void setup() {
        e = open(new State());
        ok(e.join(A,"Alice"));
        ok(e.join(B,"Bob"));
        ok(edit(Engine.Edit.GIVE,1000));
    }

    UUID id() { return UUID.randomUUID(); }
    Result ok(Result r) { assertEquals(Code.OK,r.code()); return r; }
    void code(Code c, Result r) { assertEquals(c,r.code()); }
    long balance(UUID player) { return e.balance(player).orElseThrow(); }
    Result edit(Engine.Edit edit, long amount) { return e.edit(OP,id(),edit,A,amount); }
    Result pay(UUID request, long n) { return e.transfer(request,A,B,n,"test:pay",Map.of()); }
    Result set(String key, String value) { return e.settings.set(OP,id(),e.state.revision,key,value); }
    Key hold(long amount) {
        return ok(e.hold(id(),"trade",A,amount,"order",Map.of("book","1"),0)).holds().getFirst().key();
    }
    void conserved() { assertEquals(0,e.reconcile(OP).discrepancy().signum()); }
    WorldData reload() {
        var data = new WorldData(e.state);
        var loaded = WorldData.load(data.save(new net.minecraft.nbt.CompoundTag(),null),null);
        assertNotNull(loaded.state);
        e = open(loaded.state);
        return loaded;
    }
}
