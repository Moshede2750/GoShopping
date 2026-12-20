package com.goshopping;

import java.util.*;
import com.goshopping.Items.Spec;
import com.goshopping.Items.Stack;
import org.junit.jupiter.api.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemsTest extends Fixture {
    final Spec red = new Spec("apple/red",64), gold = new Spec("apple/gold",64);
    Stack[] slots = new Stack[2];
    boolean stale, missing;
    Items items;

    @BeforeEach void connect() {
        items = new Items(e,new Items.Storage() {
            public Stack[] read(UUID player) { return slots.clone(); }
            public void validate(Spec spec) { check(!missing || !spec.equals(red),ITEM); }
            public boolean same(Spec a, Spec b) { return a.equals(b); }
            public void replace(UUID player, Stack[] expected, Stack[] next) {
                check(!stale && Arrays.equals(slots,expected),CONFLICT);
                slots = next;
            }
        });
    }

    @Test void exactRemovalAcrossStacks() {
        slots = new Stack[]{new Stack(red,3),new Stack(gold,5),new Stack(red,6)};
        assertEquals(9,items.count(A,red));
        assertFalse(items.canRemove(A,red,10));
        assertTrue(items.canRemove(A,red,8));
        code(ITEM,items.remove(id(),A,red,10));
        assertEquals(9,items.count(A,red));
        var request = id();
        ok(items.remove(request,A,red,8));
        ok(items.remove(request,A,red,8));
        assertArrayEquals(new Stack[]{null,new Stack(gold,5),new Stack(red,1)},slots);
    }

    @Test void fullInboxRollsBackPartialDelivery() {
        ok(set("inboxSize","1"));
        slots = new Stack[]{new Stack(red,62),new Stack(gold,64)};
        var both = List.of(new Stack(red,5),new Stack(gold,1));
        assertEquals(FULL,items.simulate(A,both));
        code(FULL,items.deliver(id(),A,both,"test","bundle"));
        assertTrue(items.inbox(A).isEmpty());
        assertEquals(62,slots[0].count());
        var first = List.of(both.getFirst());
        assertEquals(OK,items.simulate(A,first));
        assertEquals(62,slots[0].count());
        var request = id();
        ok(items.deliver(request,A,first,"test","bundle"));
        ok(items.deliver(request,A,first,"test","bundle"));
        assertEquals(64,slots[0].count());
        assertEquals(3,items.inbox(A).getFirst().stack().count());
        code(CONFLICT,items.deliver(request,A,first,"test","changed"));
    }

    @Test void offlinePersistenceAndSelectiveClaims() {
        slots = new Stack[0];
        ok(items.deliver(id(),A,List.of(new Stack(red,8),new Stack(gold,1)),"refund","fruit"));
        var key = items.list(A,0,1).getFirst().id();
        assertEquals(gold,items.list(A,1,1).getFirst().stack().spec());
        code(OFFLINE,items.claim(id(),A,key));
        reload();
        connect();
        slots = new Stack[]{new Stack(red,60),new Stack(gold,63)};
        code(FULL,items.claim(id(),A,key));
        assertEquals(1,ok(items.claim(id(),A,null)).count());
        assertEquals(60,slots[0].count());
        assertEquals(64,slots[1].count());
        assertEquals(key,items.inbox(A).getFirst().id());
        slots[1] = null;
        stale = true;
        code(CONFLICT,items.claim(id(),A,key));
        assertEquals(1,items.inbox(A).size());
        stale = false;
        var request = id();
        ok(items.claim(request,A,key));
        ok(items.claim(request,A,key));
        assertEquals(68,items.count(A,red));
        assertTrue(items.inbox(A).isEmpty());
    }

    @Test void invalidDataPreserved() {
        assertThrows(Failure.class,() -> new Stack(red,65));
        assertThrows(Failure.class,() -> new Spec("",1));
        slots = new Stack[0];
        ok(items.deliver(id(),A,List.of(new Stack(red,3)),"test","red"));
        missing = true;
        slots = new Stack[1];
        assertEquals(ITEM,items.simulate(A,List.of(new Stack(red,3))));
        code(ITEM,items.claim(id(),A,items.inbox(A).getFirst().id()));
        assertEquals(0,ok(items.claim(id(),A,null)).count());
        assertEquals(1,items.inbox(A).size());
        assertNull(slots[0]);
    }
}
