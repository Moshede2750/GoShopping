package com.goshopping;

import java.util.*;
import java.util.concurrent.*;
import java.math.BigInteger;
import com.goshopping.api.Economy.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.Engine.Edit.*;

class EconomyTest extends Fixture {
    @Test void transferLimitsAndFailures() {
        code(AMOUNT,pay(id(),-1));
        code(AMOUNT,pay(id(),0));
        code(FUNDS,pay(id(),1001));
        code(RANGE,pay(id(),Long.MAX_VALUE));
        code(SELF,e.transfer(id(),A,A,1,"demo:a",Map.of()));
        code(INVALID,e.transfer(id(),A,B,1,"demo",Map.of()));
        code(NOT_FOUND,e.transfer(id(),A,id(),1,"demo:a",Map.of()));
        assertFalse(e.exists(id()));
        assertEquals(3,dirty);
        assertEquals(1000,balance(A));
        var tx = ok(pay(id(),900)).transaction();
        assertEquals(-900,tx.entries().getFirst().delta());
        assertEquals(B,tx.entries().getFirst().counterparty());
        assertEquals(900,balance(B));
        conserved();
    }

    @Test void giveTakeSetAndPermission() {
        code(FORBIDDEN,e.edit(USER,id(),GIVE,A,4));
        assertThrows(Rules.Failure.class,() -> e.reconcile(USER));
        assertThrows(Rules.Failure.class,() -> e.audits(USER,0,1));
        code(AMOUNT,edit(SET,-1));
        code(FUNDS,edit(TAKE,1001));
        assertEquals(11,ok(edit(TAKE,11)).transaction().burned());
        assertEquals(1,ok(edit(SET,990)).transaction().minted());
        assertEquals(990,ok(edit(SET,0)).transaction().burned());
        assertEquals(0,balance(A));
        var row = e.audits(OP,0,1).getFirst();
        assertEquals("operator",row.actor());
        assertEquals("admin.set",row.action());
        assertEquals("990",row.before());
        assertEquals(3,e.audits(OP,row.sequence(),50).size());
        conserved();
    }

    @Test void capAndOverflow() {
        code(CAP,edit(GIVE,1_000_000_000_000L));
        ok(set("maxBalance",Long.toString(Long.MAX_VALUE)));
        ok(edit(SET,Long.MAX_VALUE));
        code(OVERFLOW,edit(GIVE,1));
        code(OVERFLOW,e.edit(OP,id(),GIVE,B,1));
        assertEquals(Long.MAX_VALUE,balance(A));
        assertEquals(0,balance(B));
        conserved();
    }

    @Test void retryConflictTtlAndFailure() {
        var id = id();
        code(FUNDS,pay(id,1100));
        ok(edit(GIVE,500));
        Result r = ok(pay(id,1100));
        int size = events.size();
        assertEquals(r,pay(id,1100));
        assertEquals(size,events.size());
        code(CONFLICT,pay(id,1));
        code(CONFLICT,e.transfer(id,A,B,1100,"test:pay",Map.of("key","value")));
        code(CONFLICT,e.edit(OP,id,GIVE,A,1));
        now = now.plusSeconds(600);
        code(CONFLICT,pay(id,1));
        code(CONFLICT,pay(id,1100));
        assertEquals(1100,balance(B));
        ok(pay(id(),1));
        assertEquals(1101,balance(B));
    }

    @Test void ledgerGroupsAndCacheEviction() {
        ok(set("ledgerSize","2"));
        ok(set("cacheSize","2"));
        UUID id = id();
        ok(pay(id,1));
        ok(pay(id(),2));
        ok(pay(id(),3));
        assertFalse(e.state.cache.containsKey(id));
        code(CONFLICT,pay(id,1));
        var rows = e.history(A,0,100);
        assertEquals(2,rows.size());
        assertEquals(2,rows.getFirst().entries().size());
        assertEquals(-3,rows.getFirst().entries().getFirst().delta());
        assertEquals(rows.getLast(),e.history(B,rows.getFirst().sequence(),1).getFirst());
        assertTrue(e.history(A,rows.getLast().sequence(),5).isEmpty());
        conserved();
    }

    @Test void directoryTracksActualTicksAndRenames() {
        long first = now.toEpochMilli();
        now = now.plusSeconds(999);
        e.seen(A,"Alice",19);
        reload();
        ok(e.join(A,"ALICIA"));
        e.seen(A,"ALICIA",22);
        assertEquals(A,e.resolve("alicia"));
        assertEquals(NOT_FOUND,assertThrows(Rules.Failure.class,() -> e.resolve("Alice")).code);
        var a = e.state.accounts.get(A);
        assertEquals(2,a.playtimeSeconds());
        assertEquals(1,a.extraTicks());
        assertEquals(first,a.firstSeen());
        assertEquals(now.toEpochMilli(),a.lastSeen());
        ok(e.join(B,"alicia"));
        assertEquals(AMBIGUOUS,assertThrows(Rules.Failure.class,() -> e.resolve("ALICIA")).code);
        assertEquals(1000,balance(A));
    }

    @Test void reconciliationDetectsDiscrepancyWithoutRepair() {
        e.state.accounts.put(A,e.state.accounts.get(A).money(999));
        assertEquals(BigInteger.valueOf(-1),e.reconcile(OP).discrepancy());
        assertEquals(999,balance(A));
    }

    @Test void eventsCannotReenterOrUndo() {
        List<Code> results = new ArrayList<>();
        e = new Engine(e.state,dir,clock,() -> true,() -> dirty++,r -> {
            results.add(pay(id(),3).code());
            throw new IllegalArgumentException("listener failure");
        });
        UUID request = id();
        ok(pay(request,10));
        ok(pay(request,10));
        assertEquals(List.of(BUSY),results);
        assertEquals(990,balance(A));
        conserved();
    }

    @Test void concurrentRequestsMustQueueOnServer() throws Exception {
        var k = hold(10);
        UUID id = id();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Result>> attempts = new ArrayList<>();
            for (int i=0; i<12; i++) attempts.add(pool.submit(() -> e.release(id,"trade",k,10)));
            for (var f : attempts)
                assertInstanceOf(IllegalStateException.class,assertThrows(ExecutionException.class,f::get).getCause());
        }
        assertEquals(990,balance(A));
        for (int i=0; i<12; i++) ok(e.release(id,"trade",k,10));
        assertEquals(1000,balance(A));
        conserved();
    }
}
