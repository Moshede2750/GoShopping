package com.goshopping;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.google.gson.*;
import com.goshopping.Items.Stack;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.GameData.*;
import static com.goshopping.GameData.Kind.*;
import static com.goshopping.Catalog.Edit.*;
import static org.junit.jupiter.api.Assertions.*;

class CatalogTest extends GameFixture {
    final String bread = "goshopping:bread", wheat = "goshopping:wheat";

    String entry(String id, Kind kind, int count, long price, int limit, Periods period) {
        return JSON.toJson(new Definition(id,kind,"Orchard","fruit","test",2,true,price,limit,period,
            List.of(new Stack(named,count))));
    }

    @Test void allKindsCrudRevisionAndAudit() {
        ok(set("requestsPerSecond","200"));
        for (Kind k : Kind.values()) {
            String id = "test:"+k.name().toLowerCase(Locale.ROOT);
            String json = entry(id,k,2,33,0,Periods.DAY);
            code(FORBIDDEN,c.edit(USER,id(),g.revision,CREATE,id,json));
            long rev = g.revision;
            ok(catalog(CREATE,id,json));
            code(com.goshopping.api.Economy.Code.DUPLICATE,catalog(CREATE,id,json));
            code(CONFLICT,c.edit(OP,id(),rev,DISABLE,id,""));
            ok(catalog(DISABLE,id,""));
            assertFalse(c.get(OP,id).definition().enabled());
            ok(catalog(ENABLE,id,""));
            ok(catalog(UPDATE,id,entry(id,k,3,34,0,Periods.DAY)));
            ok(catalog(REORDER,id,"99"));
            ok(catalog(Catalog.Edit.DUPLICATE,id,id+"_copy"));
            assertFalse(c.get(OP,id+"_copy").definition().enabled());
            ok(catalog(DELETE,id+"_copy","confirm"));
            assertEquals(99,c.get(OP,id).definition().order());
            assertEquals(1,c.admin(OP,k,"Orchard",0,5).size());
        }
        reboot();
        assertEquals(7,g.definitions.size());
        assertEquals("catalog.delete",e.audits(OP,0,1).getFirst().action());
        assertEquals(named,c.get(OP,"test:reward").definition().stacks().getFirst().spec());
    }

    @Test void badContentAndStockAreRejected() {
        String data = entry(bread,SYSTEM,1,1,1,Periods.DAY);
        for (String bad : List.of(data.replace("apple/special","missing"),data.replace("apple/special","a".repeat(8193)),
                data.replace("\"limit\":1","\"limit\":-1"),data.replace("\"price\":1","\"price\":-2"),
                data.replace("\"price\":1","\"price\":9223372036854775808"),data.replace("\"max\":64","\"max\":0"),
                data.replace("Orchard","§1"),data.replace("\"price\":1","\"price\":1,\"price\":2"))) {
            assertFalse(catalog(UPDATE,bread,bad).ok());
        }
        code(RANGE,catalog(SET,bread,"-1 invalid"));
        ok(catalog(SET,bread,Long.MAX_VALUE+" test"));
        code(OVERFLOW,catalog(ADD,bread,"1 test"));
        assertEquals(Long.MAX_VALUE,c.get(OP,bread).stock());
        code(SCHEDULE,catalog(CREATE,"test:bad",JSON.toJson(new Definition("test:bad",REWARD,"","","test",0,
            true,0,0,Periods.DAY,List.of()))));
    }

    @Test void finiteStockUnitCountsAndAtomicFailure() {
        ok(catalog(SET,bread,"32 opening"));
        ok(catalog(ADD,bread,"3 extra"));
        ok(catalog(REMOVE,bread,"2 reserve"));
        ok(set("inboxSize","1"));
        inventories.put(A,new Stack[]{new Stack(named,64)});
        ok(game.items.deliver(id(),A,List.of(new Stack(apple,1)),"test","full"));
        code(FULL,trade(SYSTEM,bread,32));
        assertEquals(33,c.get(OP,bread).stock());
        assertEquals(1000,balance(A));
        inventories.put(A,new Stack[2]);
        long rev = g.revision;
        UUID request = id();
        var result = ok(c.trade(request,A,SYSTEM,bread,32,rev));
        reboot();
        assertEquals(result,c.trade(request,A,SYSTEM,bread,32,rev));
        assertEquals(64,inventories.get(A)[0].count());
        assertEquals(840,balance(A));
        assertEquals(1,c.get(OP,bread).stock());
        code(QUOTA,trade(SYSTEM,bread,1));
        ok(catalog(RESET,bread,"correction"));
        code(STOCK,trade(SYSTEM,bread,2));
        conserved();
    }

    @Test void exactBuybackAndLiveEdit() {
        inventories.put(A,new Stack[]{new Stack(apple,64),new Stack(named,7)});
        ok(catalog(UPDATE,wheat,entry(wheat,BUYBACK,3,20,3,Periods.MONTH)));
        assertEquals(7,c.browse(A,BUYBACK,"orch","test",Catalog.Sort.NAME,0,50).getFirst().owned());
        code(MISSING_ITEMS,trade(BUYBACK,wheat,3));
        ok(trade(BUYBACK,wheat,2));
        assertEquals(1040,balance(A));
        assertEquals(64,count(A));
        ok(catalog(UPDATE,wheat,entry(wheat,BUYBACK,1,1,3,Periods.MONTH)));
        ok(trade(BUYBACK,wheat,1));
        assertEquals(1041,balance(A));
        code(QUOTA,trade(BUYBACK,wheat,1));
        ok(catalog(DISABLE,wheat,""));
        code(DISABLED,trade(BUYBACK,wheat,1));
        ok(catalog(DELETE,wheat,"confirm"));
        code(NOT_FOUND,trade(BUYBACK,wheat,1));
        conserved();
    }

    @Test void tombstonesPeriodAndDst() {
        ok(set("timezone","America/New_York"));
        now = Instant.parse("2024-03-10T05:00:00Z");
        String day = entry(bread,SYSTEM,2,10,1,Periods.DAY);
        ok(catalog(UPDATE,bread,day));
        ok(catalog(SET,bread,"10 start"));
        ok(trade(SYSTEM,bread,1));
        ok(catalog(DELETE,bread,"confirm"));
        ok(catalog(CREATE,bread,day));
        code(QUOTA,trade(SYSTEM,bread,1));
        ok(catalog(UPDATE,bread,entry(bread,SYSTEM,3,1,1,Periods.WEEK)));
        ok(trade(SYSTEM,bread,1));
        ok(catalog(UPDATE,bread,day));
        reboot();
        assertEquals(8,c.get(OP,bread).stock());
        now = now.plusSeconds(23*3600-1);
        code(QUOTA,trade(SYSTEM,bread,1));
        now = now.plusSeconds(1);
        ok(trade(SYSTEM,bread,1));
        assertEquals(7,inventories.get(A)[0].count());
        assertEquals(979,balance(A));
    }

    @Test void atomicContentExchangePreservesRuntime() throws Exception {
        UUID order = order();
        ok(catalog(SET,bread,"40 initial"));
        ok(trade(SYSTEM,bread,2));
        ok(c.exportFile(OP,id()));
        Path file = dir.resolve("goshopping-content.json");
        JsonObject data = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        JsonArray entries = data.getAsJsonArray("entries");
        entries.get(0).getAsJsonObject().addProperty("price",8);
        entries.add(entries.get(0));
        Files.writeString(file,data.toString());
        code(com.goshopping.api.Economy.Code.DUPLICATE,c.importFile(OP,id(),g.revision,true,true));
        assertEquals(5,c.get(OP,bread).definition().price());
        entries.remove(entries.size()-1);
        Files.writeString(file,data.toString());
        code(INVALID,c.importFile(OP,id(),g.revision,true,false));
        ok(c.importFile(OP,id(),g.revision,true,true));
        code(CONFLICT,c.importFile(OP,id(),g.revision,false,true));
        reboot();
        assertEquals(8,c.get(OP,bread).definition().price());
        assertEquals(38,c.get(OP,bread).stock());
        assertEquals(30,c.browse(A,SYSTEM,"","",Catalog.Sort.PRICE,0,1).getFirst().remaining());
        assertEquals(500,g.orders.get(order).escrow());
        conserved();
    }
}
