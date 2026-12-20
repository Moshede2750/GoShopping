package com.goshopping;

import java.time.*;
import java.util.*;
import com.goshopping.Items.Stack;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static com.goshopping.GameData.*;
import static com.goshopping.Operations.Action.*;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class SafetyTest extends GameFixture {
    @Test void normalizeFilterBoundsAndEdits() {
        UUID shop = shop();
        ok(set("blocked","fraud,坏词"));
        long revision = m.shop(shop).revision();
        for (String name : List.of("ＦＲＡＵＤ","f\u200braud","F r A u D","坏 词","frаud","fra\u0301ud"))
            code(BLOCKED,m.saveShop(id(),B,shop,revision,name,"",apple,true));
        code(CHARACTERS,m.saveShop(id(),B,shop,revision,"§k","",apple,true));
        code(EMPTY_TEXT,m.saveShop(id(),B,null,0,"\u200B","",apple,true));
        code(LONG_TEXT,m.saveShop(id(),B,null,0,"x".repeat(49),"",apple,true));
        code(BLOCKED,ops.report(id(),A,false,shop,"abuse","fraud"));
        assertEquals("Apple Store",m.shop(shop).name());
        ok(set("filter","false"));
        ok(m.saveShop(id(),B,shop,revision,"  Fraud  shop ","",apple,true));
        assertEquals("Fraud shop",m.shop(shop).name());
    }

    @Test void reportsRemainPrivateAndUnresolvedAreRetained() {
        UUID shop = shop(), listing = listing(shop);
        ok(set("reports","1"));
        code(NOT_FOUND,ops.report(id(),A,false,id(),"abuse",""));
        code(INVALID,ops.report(id(),A,true,listing,"invalid",""));
        int count = events.size();
        UUID report = created(ops.report(id(),A,true,listing,"abuse","private"));
        assertEquals(count,events.size());
        assertFalse(changes.getLast().toString().contains(A.toString()));
        assertFalse(changes.getLast().toString().contains("private"));
        assertEquals(0,game.unread(B));
        code(DUPLICATE,ops.report(id(),A,true,listing,"abuse",""));
        code(LIMIT,ops.report(id(),A,false,shop,"spam",""));
        assertThrows(Rules.Failure.class,() -> ops.reports(USER,null,"",0,50));
        reboot();
        Report row = ops.reports(OP,Review.OPEN,"Alice",0,10).getFirst();
        assertEquals(report,row.id());
        assertEquals(listing,ops.listings(OP,report.toString(),0,1).getFirst().id());
        code(FORBIDDEN,ops.review(USER,id(),report,row.revision(),Review.RESOLVED,"ok"));
        ok(ops.review(OP,id(),report,row.revision(),Review.DISMISSED,"duplicate"));
        code(CONFLICT,ops.review(OP,id(),report,row.revision(),Review.RESOLVED,"again"));
        code(RATE,ops.report(id(),A,false,shop,"spam",""));
        now = now.plusSeconds(60);
        ok(ops.report(id(),A,false,shop,"spam",""));
        assertEquals(1,ops.overview(OP).openReports());
        assertThrows(Rules.Failure.class,() -> ops.overview(USER));
    }

    @Test void moderationAndPendingForceRemoval() {
        UUID shop = shop(), x = listing(shop);
        long old = rev(x);
        code(FORBIDDEN,ops.moderate(USER,id(),HIDE,x,old,"case"));
        ok(ops.moderate(OP,id(),HIDE,x,old,"case"));
        reboot();
        code(CONFLICT,ops.moderate(OP,id(),CLEAR,x,old,"case"));
        code(LOCKED,change(x,Market.Edit.REMOVE,0));
        code(LOCKED,change(x,Market.Edit.RELIST,0));
        code(LOCKED,change(x,Market.Edit.QUANTITY,20));
        code(HIDDEN,m.buy(id(),A,x,rev(x),1));
        assertTrue(m.listings(A,null,false,"",Market.Sort.LOW,0,10).isEmpty());
        assertTrue(ops.listings(OP,"locked",0,10).getFirst().locked());
        ok(ops.moderate(OP,id(),CLEAR,x,rev(x),"reviewed"));
        ok(ops.moderate(OP,id(),CLOSE,shop,m.shop(shop).revision(),"case"));
        code(LOCKED,change(x,Market.Edit.REMOVE,0));
        code(LOCKED,m.saveShop(id(),B,shop,m.shop(shop).revision(),"new","",apple,true));
        code(HIDDEN,m.buy(id(),A,x,rev(x),1));
        ok(ops.moderate(OP,id(),REOPEN,shop,m.shop(shop).revision(),"approved"));
        ok(set("inboxSize","1"));
        inventories.remove(B);
        ok(game.items.deliver(id(),B,List.of(new Stack(named,1)),"test","full"));
        ok(ops.moderate(OP,id(),REMOVE,x,rev(x),"unsafe"));
        assertEquals(Life.PENDING,m.listing(x).status());
        assertEquals("unsafe",e.audits(OP,0,1).getFirst().after());
        assertEquals("return.pending",game.notices(B,0,1).getFirst().type());
        reboot();
        inventories.put(B,new Stack[1]);
        assertEquals(1,m.sweep());
        assertEquals(10,count(B));
        assertEquals(Life.REMOVED,m.listing(x).status());
    }

    @Test void agePlaytimeAllowlistAndStreakProtection() {
        var daily = game.checkIn;
        ok(daily.claim(id(),A));
        ok(set("antiAlt","true"));
        ok(set("ageSeconds","100000"));
        now = now.plusSeconds(86400);
        var denial = daily.claim(id(),A);
        code(INELIGIBLE,denial);
        assertEquals("13600",denial.before());
        assertEquals("3600",denial.after());
        assertEquals(1010,balance(A));
        assertEquals(1,daily.view(A).streak());
        assertFalse(daily.view(A).claimed());
        e.seen(A,"Alice",20*3500+19);
        reboot();
        e.seen(A,"Alice",20*99+1);
        assertEquals(0,game.checkIn.view(A).eligibility().playLeft());
        now = now.plusSeconds(13600);
        ok(game.checkIn.claim(id(),A));
        assertEquals(2,game.checkIn.view(A).streak());
        code(FORBIDDEN,e.settings.trust(USER,id(),e.state.revision,B,true));
        ok(e.settings.trust(OP,id(),e.state.revision,B,true));
        reboot();
        assertTrue(game.checkIn.view(B).eligibility().trusted());
        ok(game.checkIn.claim(id(),B));
        ok(e.settings.trust(OP,id(),e.state.revision,B,false));
        assertFalse(game.checkIn.view(B).eligibility().eligible());
    }

    @Test void calendarDstRollbackCycleAndScheduleChanges() {
        ok(set("timezone","America/New_York"));
        now = Instant.parse("2024-03-10T05:00:00Z");
        var d = game.checkIn;
        assertEquals(now.plusSeconds(23*3600).toEpochMilli(),d.view(A).reset());
        UUID key = id();
        var first = ok(d.claim(key,A));
        assertEquals(first,d.claim(key,A));
        code(CLAIMED,d.claim(id(),A));
        now = now.minusSeconds(1);
        code(CLOCK,d.claim(id(),A));
        now = now.plusSeconds(23*3600+1);
        assertEquals(2,d.view(A).position());
        ok(d.claim(id(),A));
        assertEquals(1,count(A));
        now = now.plusSeconds(86400);
        assertEquals(1,d.view(A).position());
        ok(catalog(Catalog.Edit.DISABLE,"goshopping:first",""));
        ok(d.claim(id(),A));
        assertEquals(1040,balance(A));
        assertEquals(3,d.calendar(A,YearMonth.of(2024,3)).stream().filter(x -> x.claim() != null).count());
        assertThrows(Rules.Failure.class,() -> d.calendar(A,YearMonth.of(2050,1)));
        now = now.plusSeconds(2*86400);
        assertEquals(1,d.view(A).nextStreak());
        ok(catalog(Catalog.Edit.DISABLE,"goshopping:second",""));
        code(SCHEDULE,d.claim(id(),A));
        reboot();
        assertEquals(3,g.daily.get(A).history().size());
        assertTrue(c.cycle().isEmpty());
    }

    @Test void failedRewardDeliveryDoesNotConsumeDay() {
        ok(set("inboxSize","1"));
        ok(catalog(Catalog.Edit.DISABLE,"goshopping:first",""));
        inventories.put(A,new Stack[]{new Stack(named,64)});
        ok(game.items.deliver(id(),A,List.of(new Stack(named,1)),"test","full"));
        UUID request = id();
        code(FULL,game.checkIn.claim(request,A));
        assertFalse(g.daily.containsKey(A));
        assertEquals(1000,balance(A));
        inventories.put(A,new Stack[1]);
        ok(game.checkIn.claim(request,A));
        assertEquals(1015,balance(A));
        assertEquals(1,count(A));
    }

    @Test void migrationAndCorruptEscrowQuarantine() {
        g.initialized = false;
        var tag = new WorldData(e.state).save(new CompoundTag(),null);
        assertEquals(2,tag.getInt("schema"));
        var settings = com.google.gson.JsonParser.parseString(new String(tag.getByteArray("settings"),
            java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        settings.remove("policy");
        tag.putByteArray("settings",settings.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        e = open(WorldData.load(tag,null).state);
        connect();
        assertEquals(4,g.definitions.size());
        assertEquals(1000,balance(A));
        order();
        var migrated = new WorldData(e.state).save(new CompoundTag(),null);
        assertEquals(3,migrated.getInt("schema"));
        migrated.remove("gameplay");
        var locked = WorldData.load(migrated,null);
        assertNull(locked.state);
        assertEquals(migrated,locked.save(new CompoundTag(),null));
    }
}
