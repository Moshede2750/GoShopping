package com.goshopping;

import com.goshopping.Items.Stack;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static com.goshopping.GameData.*;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class GameplayIntegrationTest extends GameFixture {
    @Test void bilingualOperatorMessagesAndTypes() throws Exception {
        var base = Path.of("src/main/resources/assets/goshopping/lang");
        var english = JsonParser.parseString(Files.readString(base.resolve("en_us.json"))).getAsJsonObject();
        var chinese = JsonParser.parseString(Files.readString(base.resolve("zh_cn.json"))).getAsJsonObject();
        String commands = Files.readString(Path.of("src/main/java/com/goshopping/OperatorCommands.java"));
        var calls = java.util.regex.Pattern.compile("say\\(\"([a-z]+)\"").matcher(commands);
        while (calls.find()) {
            assertTrue(english.has("goshopping."+calls.group(1)));
            assertTrue(chinese.has("goshopping."+calls.group(1)));
        }
        for (String event : List.of("listing.expire","listing.sale","return.pending","return.resolved",
            "moderate.hide","moderate.close","moderate.remove","daily.claim","request.fulfill","request.expire"))
            assertTrue(chinese.has("goshopping.notice."+event));
    }

    @Test void livePolicyFileAndExportValidation() throws Exception {
        ok(e.settings.exportFile(OP,id()));
        Path path = dir.resolve("goshopping-settings.json");
        var root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        var settings = root.getAsJsonObject("settings");
        settings.addProperty("marketBps",1000);
        settings.addProperty("antiAlt",true);
        settings.addProperty("trusted",A.toString());
        settings.addProperty("categories","spam,spam");
        Files.writeString(path,root.toString());
        code(SETTING,e.settings.importFile(OP,id()));
        assertEquals(250,game.policy().marketBps());
        settings.addProperty("categories","spam,ads");
        Files.writeString(path,root.toString());
        ok(e.settings.importFile(OP,id()));
        reboot();
        assertEquals(90,m.quote(50,2,false).net());
        assertTrue(game.checkIn.view(A).eligibility().trusted());
        assertEquals(INELIGIBLE,game.checkIn.view(B).status());
        code(SETTING,set("blocked","abc,".repeat(65)));
        code(SETTING,set("trusted","no"));
    }

    @Test void replayThroughReloadAndOwnerVisibility() {
        UUID key = id();
        var r = ok(m.saveShop(key,B,null,0,"shop","",apple,true));
        UUID shop = created(r);
        UUID listing = listing(shop);
        ok(m.visibility(id(),B,shop,m.shop(shop).revision(),false));
        assertTrue(m.shops(A,false,"Bob",0,10).isEmpty());
        reboot();
        assertEquals(r,m.saveShop(key,B,null,0,"shop","",apple,true));
        assertEquals(1,m.shops(B,true,"",0,10).size());
        ok(m.visibility(id(),B,shop,m.shop(shop).revision(),true));
        UUID pause = id();
        long rev = rev(listing);
        var paused = ok(m.edit(pause,B,listing,rev,Market.Edit.UNLIST,0));
        assertEquals(paused,m.edit(pause,B,listing,rev,Market.Edit.UNLIST,0));
        assertEquals(54,count(B));
        inventories.remove(B);
        code(OFFLINE,change(listing,Market.Edit.RELIST,0));
        ok(ops.moderate(OP,id(),Operations.Action.REMOVE,listing,rev(listing),"review"));
        assertEquals(10,game.items.inbox(B).getFirst().stack().count());
        assertEquals(0,m.summary(B).inEscrow());
        code(FORBIDDEN,m.purge(USER,id(),e.state.sequence,true));
        code(CONFLICT,m.purge(OP,id(),0,true));
        ok(m.purge(OP,id(),e.state.sequence,true));
        assertFalse(g.listings.containsKey(listing));
        assertEquals(10,game.items.inbox(B).getFirst().stack().count());
    }

    @Test void paymentsAndItemFailureDoNotConsumeStockOrListing() {
        UUID id = listing(shop());
        stale = A;
        code(CONFLICT,m.buy(id(),A,id,rev(id),2));
        assertEquals(10,m.listing(id).quantity());
        assertEquals(1000,balance(A));
        assertEquals(0,balance(B));
        ok(catalog(Catalog.Edit.SET,"goshopping:bread","5 test"));
        code(CONFLICT,trade(Kind.SYSTEM,"goshopping:bread",1));
        assertEquals(5,g.stock.get("goshopping:bread"));
        assertTrue(g.counters.isEmpty());
        assertTrue(g.sales.isEmpty());
        assertEquals(0,game.unread(B));
        conserved();
    }

    @Test void checkLockOnCommandsAndSessionThread() throws Exception {
        UUID listing = listing(shop());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var task = pool.submit(() -> game.checkIn.claim(id(),A));
            assertInstanceOf(IllegalStateException.class,assertThrows(ExecutionException.class,task::get).getCause());
        }
        code(FORBIDDEN,m.maintenance(USER,id(),listing,false,rev(listing),"expired"));
        assertThrows(Rules.Failure.class,() -> ops.pending(USER,0,1));
        assertThrows(Rules.Failure.class,() -> c.admin(USER,null,"",0,1));
        e.changes = event -> {
            code(BUSY,m.request(id(),A,apple,1,1));
            throw new IllegalStateException("observer");
        };
        ok(m.buy(id(),A,listing,rev(listing),1));
        assertEquals(1,count(A));
        assertEquals(950,balance(A));
        assertTrue(g.orders.isEmpty());
        conserved();
    }

    @Test void notificationRetentionAndQuotaChanges() {
        ok(set("notifications","2"));
        UUID listing = listing(shop());
        ok(m.buy(id(),A,listing,rev(listing),1));
        var first = game.notices(B,0,1).getFirst();
        ok(m.buy(id(),A,listing,rev(listing),1));
        ok(game.read(id(),B,game.notices(B,0,1).getFirst().id()));
        ok(m.buy(id(),A,listing,rev(listing),1));
        assertEquals(first,game.notices(B,1,1).getFirst());
        assertEquals(2,game.unread(B));
        ok(set("reports","2"));
        ok(set("reportSeconds","0"));
        ok(set("reporterLimit","1"));
        UUID report = created(ops.report(id(),A,true,listing,"spam",""));
        code(LIMIT,ops.report(id(),A,false,m.listing(listing).shop(),"spam",""));
        ok(ops.review(OP,id(),report,g.reports.get(report).revision(),Review.ACTION_TAKEN,"removed spam"));
        assertEquals(0,ops.overview(OP).openReports());
    }

    @Test void exactBulkStackAndInventoryCap() {
        ok(set("tradeUnits","100"));
        String id = "goshopping:bread";
        var d = c.get(OP,id).definition();
        var updated = new Definition(id,d.kind(),"","","food",0,true,1,0,Periods.DAY,List.of(new Stack(apple,2)));
        ok(catalog(Catalog.Edit.UPDATE,id,SettingsService.JSON.toJson(updated)));
        ok(trade(Kind.SYSTEM,id,100));
        assertEquals(200,count(A));
        assertEquals(8,inventories.get(A)[3].count());
        ok(set("maxPrice","10"));
        code(RANGE,m.request(id(),A,apple,1,11));
        code(AMOUNT,m.request(id(),A,new Items.Spec("sword",1),65,10));
        assertEquals(900,balance(A));
        conserved();
    }
}
