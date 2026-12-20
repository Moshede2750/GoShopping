package com.goshopping;

import java.util.*;
import java.math.BigInteger;
import com.goshopping.Items.Stack;
import org.junit.jupiter.api.Test;
import static com.goshopping.GameData.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.Market.Edit.*;
import static org.junit.jupiter.api.Assertions.*;

class MarketTest extends GameFixture {
    @Test void feesRoundPerTradeAndRejectOverflow() {
        assertEquals(new Fees(99,0,2,99,97,2),Fees.quote(33,3,100,250));
        assertEquals(0,Fees.quote(Long.MAX_VALUE,1,0,10000).net());
        assertThrows(ArithmeticException.class,() -> Fees.quote(Long.MAX_VALUE,1,1,0));
        assertThrows(ArithmeticException.class,() -> Fees.quote(Long.MAX_VALUE,2,0,0));
        code(SETTING,set("buyerBps","10001"));
    }

    @Test void ownerLifecycleEscrowAndSales() {
        ok(set("buyerBps","500"));
        ok(set("listingFee","2"));
        ok(pay(id(),2));
        UUID shop = shop(), id = listing(shop);
        assertEquals(54,count(B));
        code(SELF,m.buy(id(),B,id,rev(id),1));
        code(FORBIDDEN,m.edit(id(),A,id,rev(id),UNLIST,0));
        ok(change(id,UNLIST,0));
        assertTrue(m.listings(A,null,false,"",Market.Sort.LOW,0,10).isEmpty());
        assertFalse(m.listings(B,shop,true,"Bob",Market.Sort.HIGH,0,10).getFirst().listing().listed());
        code(HIDDEN,m.buy(id(),A,id,rev(id),2));
        ok(change(id,PRICE,40));
        ok(change(id,QUANTITY,14));
        assertEquals(50,count(B));
        ok(change(id,QUANTITY,12));
        assertEquals(52,count(B));
        ok(set("perShop","1"));
        code(LIMIT,m.list(id(),B,shop,apple,1,1));
        ok(change(id,RELIST,0));
        long old = rev(id);
        reboot();
        var card = m.listings(A,null,false,"Apple Store",Market.Sort.NEWEST,0,100).getFirst();
        assertEquals(42,card.preview().debit());
        ok(m.buy(id(),A,id,old,3));
        code(CONFLICT,m.buy(id(),A,id,old,1));
        assertEquals(117,balance(B));
        assertEquals(872,balance(A));
        assertEquals(3,count(A));
        ok(m.buy(id(),A,id,rev(id),9));
        assertEquals(Life.SOLD,m.listing(id).status());
        assertEquals(2,m.sales(B,shop,0,20).size());
        assertEquals(BigInteger.valueOf(468),m.summary(B).net());
        assertEquals(26,ops.overview(OP).fees());
        assertEquals(12,ops.overview(OP).taxes());
        assertEquals(2,game.unread(B));
        ok(game.read(id(),B,game.notices(B,0,1).getFirst().id()));
        reboot();
        assertEquals(1,game.unread(B));
        ok(game.read(id(),B,null));
        assertEquals(0,game.unread(B));
        ok(m.deleteShop(id(),B,shop,m.shop(shop).revision()));
        conserved();
    }

    @Test void closedShopAndUnlistedExpiry() {
        ok(set("listingSeconds","1"));
        UUID shop = shop(), one = listing(shop), two = listing(shop);
        ok(m.saveShop(id(),B,shop,m.shop(shop).revision(),"Closed","",apple,false));
        code(HIDDEN,m.buy(id(),A,one,rev(one),1));
        code(LIMIT,m.deleteShop(id(),B,shop,m.shop(shop).revision()));
        ok(change(two,UNLIST,0));
        now = now.plusSeconds(1);
        code(EXPIRED,change(two,RELIST,0));
        code(EXPIRED,m.buy(id(),A,one,rev(one),1));
        assertEquals(2,m.sweep());
        assertEquals(64,count(B));
        assertEquals(Life.EXPIRED,m.listing(two).status());
    }

    @Test void pendingReturnsSurviveFullInboxAndReload() {
        ok(set("inboxSize","1"));
        UUID shop = shop(), x = listing(shop);
        inventories.put(B,new Stack[]{new Stack(named,64)});
        ok(game.items.deliver(id(),B,List.of(new Stack(named,1)),"test","full"));
        code(FULL,change(x,QUANTITY,2));
        assertEquals(10,m.listing(x).quantity());
        ok(change(x,REMOVE,0));
        assertEquals(Life.PENDING,m.listing(x).status());
        code(LIMIT,m.deleteShop(id(),B,shop,m.shop(shop).revision()));
        reboot();
        assertEquals(10,e.reconcile(OP).pendingItems());
        m.sweep();
        inventories.put(B,new Stack[1]);
        m.login(B);
        assertEquals(10,count(B));
        m.login(B);
        assertEquals(10,count(B));
        assertEquals("return.resolved",game.notices(B,0,1).getFirst().type());
        assertEquals(0,e.reconcile(OP).pendingItems());
    }

    @Test void requestsPartialCancelAndRefundHeadroom() {
        ok(set("maxTransfer","1000"));
        ok(set("maxBalance","1000"));
        UUID x = order();
        code(CAP,edit(Engine.Edit.GIVE,1));
        long rev = g.orders.get(x).revision();
        code(SELF,m.fulfill(id(),A,x,rev,1));
        code(FORBIDDEN,m.cancel(id(),B,x,rev));
        ok(m.fulfill(id(),B,x,rev,4));
        assertEquals(4,count(A));
        assertEquals(60,count(B));
        assertEquals(195,balance(B));
        reboot();
        assertEquals(BigInteger.valueOf(300),e.reconcile(OP).requests());
        ok(m.cancel(id(),A,x,g.orders.get(x).revision()));
        assertEquals(800,balance(A));
        assertEquals(0,g.orders.get(x).escrow());
        conserved();
    }

    @Test void failureAcrossTwoInventoriesAndOfflineFulfillment() {
        ok(set("inboxSize","1"));
        UUID x = order();
        long rev = g.orders.get(x).revision();
        stale = A;
        code(CONFLICT,m.fulfill(id(),B,x,rev,3));
        assertEquals(64,count(B));
        stale = null;
        inventories.remove(A);
        ok(m.fulfill(id(),B,x,rev,3));
        code(FULL,m.fulfill(id(),B,x,g.orders.get(x).revision(),7));
        assertEquals(61,count(B));
        assertEquals(350,g.orders.get(x).escrow());
        assertEquals(3,game.items.inbox(A).getFirst().stack().count());
        inventories.put(A,new Stack[2]);
        ok(m.fulfill(id(),B,x,g.orders.get(x).revision(),7));
        assertEquals(Life.FULFILLED,g.orders.get(x).status());
        conserved();
    }

    @Test void expiryRefundAndBoundedSweeps() {
        ok(set("requestSeconds","1"));
        ok(set("sweepSize","1"));
        UUID x = order();
        order();
        now = now.plusSeconds(1);
        assertTrue(m.orders(B,false,"",Market.Sort.LOW,0,1).isEmpty());
        code(EXPIRED,m.fulfill(id(),B,x,g.orders.get(x).revision(),1));
        inventories.remove(A);
        assertEquals(1,m.sweep());
        assertEquals(500,balance(A));
        reboot();
        assertEquals(1,m.sweep());
        assertEquals(1000,balance(A));
        assertEquals(2,ops.overview(OP).expiredRequests());
        conserved();
    }

    @Test void randomizedConservationWithHoldsAndMixedTrades() {
        ok(edit(Engine.Edit.GIVE,100000));
        ok(set("requestSeconds","8"));
        ok(set("listingSeconds","9"));
        ok(set("buyerBps","300"));
        UUID shop = shop();
        hold(50);
        Random random = new Random(6709);
        for (int i=0; i<400; i++) {
            now = now.plusSeconds(1);
            var offers = m.listings(B,shop,true,"",Market.Sort.NEWEST,0,10);
            var wants = m.orders(B,false,"",Market.Sort.HIGH,0,10);
            switch (random.nextInt(8)) {
                case 0 -> m.list(id(),B,shop,apple,3,40);
                case 1 -> m.request(id(),A,apple,2,50);
                case 2,3 -> {
                    if (!offers.isEmpty()) {
                        Listing x = offers.getFirst().listing();
                        if (random.nextBoolean()) m.buy(id(),A,x.id(),x.revision(),1);
                        else change(x.id(),x.listed() ? UNLIST : RELIST,0);
                    }
                }
                case 4,5 -> {
                    if (!wants.isEmpty()) {
                        Order x = wants.getFirst().order();
                        if (random.nextBoolean()) m.cancel(id(),A,x.id(),x.revision());
                        else m.fulfill(id(),B,x.id(),x.revision(),1);
                    }
                }
                default -> m.sweep();
            }
            if (i%80 == 0) reboot();
            var v = ops.overview(OP);
            assertEquals(0,v.totals().discrepancy().signum());
            assertEquals(64,count(A)+count(B)+v.totals().escrowItems()+v.unclaimedItems());
            assertEquals(50,ops.reserves(OP,0,1).getFirst().amount());
            assertEquals(101000-v.fees()-v.taxes(),v.supply());
            for (Order x : g.orders.values()) assertEquals(x.price()*x.quantity(),x.escrow());
        }
        assertTrue(g.taxes > 0 && g.fees > 0);
    }
}
