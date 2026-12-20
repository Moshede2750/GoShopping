package com.goshopping;

import org.junit.jupiter.api.*;
import java.util.*;
import com.goshopping.api.Economy.*;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class SettlementTest extends Fixture {
    @Test void partialBurnAndRelease() {
        Key key = hold(800);
        assertEquals(200,balance(A));
        code(FUNDS,pay(id(),201));
        var r = ok(e.capture(id(),"trade",key,500,Map.of(B,480L),20));
        assertEquals(20,r.transaction().burned());
        assertEquals(300,r.holds().getFirst().remaining());
        assertEquals(480,balance(B));
        ok(e.release(id(),"trade",key,100));
        assertEquals(300,balance(A));
        assertEquals(200,e.reconcile(OP).held().longValueExact());
        ok(e.release(id(),"trade",key,200));
        assertEquals(Status.MIXED,e.find(key).orElseThrow().status());
        assertEquals(500,balance(A));
        code(CLOSED,e.release(id(),"trade",key,1));
        conserved();
    }

    @Test void namespaceAndAmounts() {
        code(INVALID,e.hold(id(),"Bad/Name",A,1,"x",Map.of(),0));
        code(AMOUNT,e.hold(id(),"trade",A,0,"x",Map.of(),0));
        code(INVALID,e.hold(id(),"trade",A,1,"x",Map.of("x","a".repeat(97)),0));
        code(FUNDS,e.hold(id(),"trade",A,1001,"x",Map.of(),0));
        Key key = hold(100);
        code(FORBIDDEN,e.release(id(),"other",key,10));
        code(FORBIDDEN,e.capture(id(),"other",key,10,Map.of(),10));
        code(NOT_FOUND,e.release(id(),"other",new Key("other",key.id()),10));
        code(AMOUNT,e.release(id(),"trade",key,-1));
        code(FUNDS,e.release(id(),"trade",key,101));
        code(UNBALANCED,e.capture(id(),"trade",key,100,Map.of(B,99L),0));
        code(UNBALANCED,e.settle(id(),"trade",List.of(new Leg(key,10,true,Map.of(B,10L),0))));
        code(OVERFLOW,e.capture(id(),"trade",key,1,Map.of(B,Long.MAX_VALUE),1));
        code(NOT_FOUND,e.capture(id(),"trade",key,10,Map.of(id(),10L),0));
        assertEquals(100,e.find(key).orElseThrow().remaining());
        conserved();
    }

    @Test void batchRollbackAndCommitWithRepeatedHold() {
        Key x = hold(100), y = hold(300);
        var a = Leg.capture(x,60,Map.of(B,55L),5);
        var b = Leg.capture(y,50,Map.of(A,5L,B,45L),0);
        int before = dirty;
        var ledger = List.copyOf(e.state.ledger);
        var holds = Map.copyOf(e.state.holds);
        UUID request = id();
        code(FUNDS,e.settle(request,"trade",List.of(a,b,Leg.release(x,41))));
        assertEquals(ledger,List.copyOf(e.state.ledger));
        assertEquals(holds,e.state.holds);
        assertEquals(0,balance(B));
        assertEquals(0,e.state.burned);
        assertEquals(before,dirty);
        List<Leg> legs = List.of(a,b,Leg.release(x,40));
        Result r = ok(e.settle(request,"trade",legs));
        assertEquals(r,e.settle(request,"trade",legs));
        code(CONFLICT,e.settle(request,"trade",List.of(b,a)));
        assertEquals(r,events.getLast());
        assertEquals(before+1,dirty);
        assertEquals(legs,r.transaction().legs());
        assertEquals(645,balance(A));
        assertEquals(100,balance(B));
        assertEquals(250,e.find(y).orElseThrow().remaining());
        assertThrows(UnsupportedOperationException.class,() -> r.holds().clear());
        conserved();
        reload();
        assertEquals(r,e.settle(request,"trade",legs));
        conserved();
    }

    @Test void replaySurvivesSaveAndBindsEveryOperation() {
        UUID request = id(), capture = id(), release = id();
        Result r = ok(e.hold(request,"trade",A,100,"order",Map.of(),0));
        Key x = r.holds().getFirst().key();
        Result c = ok(e.capture(capture,"trade",x,20,Map.of(B,20L),0));
        Result l = ok(e.release(release,"trade",x,10));
        reload();
        assertEquals(r,e.hold(request,"trade",A,100,"order",Map.of(),0));
        assertEquals(c,e.capture(capture,"trade",x,20,Map.of(B,20L),0));
        assertEquals(l,e.release(release,"trade",x,10));
        code(CONFLICT,e.settle(release,"trade",List.of(Leg.release(x,10))));
        code(CONFLICT,e.capture(capture,"trade",x,20,Map.of(),20));
        code(CONFLICT,e.hold(request,"other",A,100,"order",Map.of(),0));
        assertEquals(70,e.find(x).orElseThrow().remaining());
    }

    @Test void expiryIsBoundedAndRefundHeadroomIsReserved() {
        ok(set("holdSeconds","2"));
        ok(set("sweepSize","1"));
        ok(set("maxTransfer","1000"));
        ok(set("maxBalance","1000"));
        code(RANGE,e.hold(id(),"trade",A,1,"x",Map.of(),clock.millis()+2001));
        Key x = hold(400), y = hold(500);
        code(CAP,edit(Engine.Edit.GIVE,1));
        reload();
        now = now.plusSeconds(2);
        code(EXPIRED,e.capture(id(),"trade",x,1,Map.of(),1));
        e.sweep();
        assertTrue(balance(A) < 1000 && balance(A) > 100);
        e.sweep();
        assertEquals(1000,balance(A));
        for (Key k : List.of(x,y)) assertEquals(Status.EXPIRED,e.find(k).orElseThrow().status());
        conserved();
    }

    @Test void limitsAndRecovery() {
        ok(set("playerHolds","1"));
        ok(set("namespaceHolds","1"));
        ok(edit(Engine.Edit.GIVE,10));
        ok(pay(id(),5));
        Key k = hold(100);
        code(LIMIT,e.hold(id(),"other",A,1,"test",Map.of(),0));
        code(LIMIT,e.hold(id(),"trade",B,1,"test",Map.of(),0));
        code(FORBIDDEN,e.inspect(USER,id(),null,0));
        code(FORBIDDEN,e.recover(USER,id(),k));
        assertEquals(k,ok(e.inspect(OP,id(),null,0)).holds().getFirst().key());
        ok(e.capture(id(),"trade",k,5,Map.of(),5));
        ok(e.recover(OP,id(),k));
        assertEquals(1000,balance(A));
        assertEquals(Status.RECOVERED,ok(e.inspect(OP,id(),k,0)).holds().getFirst().status());
        assertEquals("admin.release",e.audits(OP,0,2).getLast().action());
        conserved();
    }

    @Test void closedRetentionAndBatchBounds() {
        ok(set("closedHolds","1"));
        Key first = hold(10), second = hold(10), third = hold(10);
        code(LIMIT,e.settle(id(),"trade",Collections.nCopies(17,Leg.release(first,1))));
        ok(e.release(id(),"trade",first,10));
        ok(e.release(id(),"trade",second,10));
        assertTrue(e.find(first).isEmpty());
        assertEquals(Status.RELEASED,e.find(second).orElseThrow().status());
        assertEquals(Status.ACTIVE,e.find(third).orElseThrow().status());
        conserved();
    }

    @Test void destinationCapRollsBackCreditsAndBurn() {
        ok(set("maxTransfer","1000"));
        ok(set("maxBalance","1000"));
        ok(e.edit(OP,id(),Engine.Edit.GIVE,B,990));
        Key key = hold(100);
        code(CAP,e.capture(id(),"trade",key,100,Map.of(B,99L),1));
        assertEquals(990,balance(B));
        assertEquals(100,e.find(key).orElseThrow().remaining());
        assertEquals(0,e.state.burned);
        conserved();
    }

    @Test void randomizedSerialConservation() {
        ok(set("requestsPerSecond","1000"));
        Random random = new Random(25);
        for (int i=0; i<100; i++) {
            long n = random.nextInt(1,10);
            Key k = hold(n);
            long burn = random.nextLong(n+1);
            if (burn > 0) ok(e.capture(id(),"trade",k,burn,Map.of(),burn));
            if (n > burn) ok(e.release(id(),"trade",k,n-burn));
            conserved();
        }
    }
}
