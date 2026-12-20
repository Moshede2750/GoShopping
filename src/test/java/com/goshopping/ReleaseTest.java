package com.goshopping;

import com.goshopping.api.Economy.Code;
import example.SettlementConsumer;
import io.netty.buffer.Unpooled;
import java.util.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static com.goshopping.Protocol.*;
import static com.goshopping.GameData.*;
import static org.junit.jupiter.api.Assertions.*;

class ReleaseTest extends GameFixture {
    @Test void independentAddonAcrossReload() {
        var pending=SettlementConsumer.run(e,A,B,now.toEpochMilli()+1000);
        reboot();
        now=now.plusSeconds(2);
        e.sweep();
        code(Code.FORBIDDEN,e.recover(USER,id(),pending.recovery()));
        ok(e.recover(OP,id(),pending.recovery()));
        now=now.plusSeconds(700);
        reboot();
        SettlementConsumer.verify(e,pending,A,B);
        conserved();
    }

    @Test void trimmedReceiptCannotAuthorizeAnotherDelivery() {
        ok(set("cacheSize","1"));
        ok(set("ledgerSize","1"));
        var request=id();
        var revision=g.revision;
        ok(c.trade(request,A,Kind.SYSTEM,"goshopping:bread",1,revision));
        var inventory=inventories.get(A).clone();
        ok(pay(id(),1));
        assertFalse(e.state.cache.containsKey(request));
        assertFalse(e.state.ledger.stream().anyMatch(t->t.request().equals(request)));
        for(int i=0;i<8200;i++) e.state.committed.add(id());
        reboot();
        code(Code.CONFLICT,c.trade(request,A,Kind.SYSTEM,"goshopping:bread",1,revision));
        code(Code.CONFLICT,pay(request,2));
        code(Code.INVALID,pay(ZERO,1));
        assertArrayEquals(inventory,inventories.get(A));
        var tag=new WorldData(e.state).save(new CompoundTag(),null);
        tag.putInt("committedCount",1);
        var damaged=WorldData.load(tag,null);
        assertNull(damaged.state);
        assertEquals(tag,damaged.save(new CompoundTag(),null));
        tag.remove("committedCount");
        tag.remove("committed");
        var legacy=WorldData.load(tag,null);
        assertTrue(legacy.state.committed.containsAll(e.state.cache.keySet()));
        conserved();
    }

    @Test void incompleteAccountRowFailsClosedAndRetainsSource() {
        var tag=new WorldData(e.state).save(new CompoundTag(),null);
        var rows=tag.getList("players",net.minecraft.nbt.Tag.TAG_BYTE_ARRAY);
        var json=com.google.gson.JsonParser.parseString(new String(
            ((net.minecraft.nbt.ByteArrayTag)rows.getFirst()).getAsByteArray(),StandardCharsets.UTF_8)).getAsJsonObject();
        json.getAsJsonObject("account").remove("playtimeSeconds");
        rows.set(0,new net.minecraft.nbt.ByteArrayTag(json.toString().getBytes(StandardCharsets.UTF_8)));
        var failed=WorldData.load(tag,null);
        assertNull(failed.state);
        assertEquals(tag,failed.save(new CompoundTag(),null));
    }

    @Test void rollbackDoesNotOpenAnEarlierWindow() {
        ok(trade(Kind.SYSTEM,"goshopping:bread",1));
        now=now.minusSeconds(86400);
        reboot();
        code(Code.QUOTA,trade(Kind.SYSTEM,"goshopping:bread",1));
        now=now.plusSeconds(86400);
        ok(trade(Kind.SYSTEM,"goshopping:bread",1));
        conserved();
    }

    private Response page(Op op) {
        return game.gateway.handle(new Request(VERSION,id(),op,ZERO,0,0,Query.FIRST,Intent.NONE),A,OP);
    }

    @Test void wireIntegrityAndFullDirectory() {
        for(int i=0;i<50;i++) {
            var uuid=id();
            ok(e.join(uuid,"Test"+i));
            inventories.put(uuid,new Items.Stack[1]);
        }
        var unknown=new Request(VERSION,id(),Op.SYSTEM,ZERO,0,0,new Query(0,0,"","not-a-category"),Intent.NONE);
        var filtered=game.gateway.handle(unknown,A,USER);
        assertTrue(SettingsService.JSON.fromJson(filtered.body(),Page.class).rows().isEmpty());
        var response=page(Op.PLAYERS);
        var page=SettingsService.JSON.fromJson(response.body(),Page.class);
        page.validate(Op.PLAYERS);
        assertEquals(42,page.rows().size());
        assertThrows(Rules.Failure.class,()->page.validate(Op.MARKET));
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            Response.CODEC.encode(buf,response);
            buf.writeByte(1);
            assertEquals(Op.MALFORMED,Response.CODEC.decode(buf).op());
        } finally { buf.release(); }
        var bad=new Intent("0-0-0-0-1",0,1,1,false,"","","");
        assertThrows(Rules.Failure.class,bad::uuid);
        var huge=new Intent("",0,0,0,false,"","","x".repeat(8193));
        assertEquals(Code.LONG_TEXT,game.gateway.handle(new Request(VERSION,id(),Op.SET,ZERO,0,0,Query.FIRST,huge),A,OP).code());
        conserved();
    }

    @Test void largeWorldBoundedQueriesAndSweeps() {
        UUID store=shop();
        var bread=g.definitions.get("goshopping:bread");
        for(int i=0;i<900;i++) {
            String key="bench:item_"+i;
            g.definitions.put(key,bread.copy(key,true,i+1));
        }
        ok(set("ledgerSize","4096"));
        ok(set("requestsPerSecond","1000"));
        for(int i=0;i<128;i++) {
            UUID player=id();
            ok(e.join(player,"Test"+i));
            List<Notice> rows=new ArrayList<>();
            for(int j=0;j<16;j++) {
                UUID lot=id(), order=id();
                long time=now.toEpochMilli(), deadline=time+60000;
                g.listings.put(lot,new Listing(lot,store,B,apple,"Apple",1,1,time,deadline,Life.ACTIVE,true,false,1));
                g.orders.put(order,new Order(order,player,apple,"Apple",1,1,1,1,Life.ACTIVE,time,deadline,1));
                rows.add(new Notice(id(),time,"return.pending",Map.of("id",lot.toString()),false));
                ok(e.run(id(),"request.create",null,List::of,p->{p.mint=1;p.requestFunds(player,0,1);}));
            }
            g.notices.put(player,List.copyOf(rows));
        }
        reboot();
        conserved();
        System.out.printf("BENCH lots=%d requests=%d notices=%d definitions=%d ledger=%d%n",
            g.listings.size(),g.orders.size(),g.notices.values().stream().mapToInt(List::size).sum(),g.definitions.size(),e.state.ledger.size());
        for(var op:List.of(Op.MARKET,Op.REQUESTS,Op.OFFERS,Op.LOTS,Op.OVERVIEW)) {
            int bytes=0;
            long[] samples=new long[40];
            for(int i=-5;i<samples.length;i++) {
                long start=System.nanoTime();
                var reply=page(op);
                if(i>=0) samples[i]=System.nanoTime()-start;
                assertEquals(Code.OK,reply.code());
                bytes=Math.max(bytes,reply.body().getBytes(StandardCharsets.UTF_8).length);
                var data=SettingsService.JSON.fromJson(reply.body(),Page.class);
                data.validate(op);
                if(op!=Op.OVERVIEW) assertEquals(op.pageSize(),data.rows().size());
            }
            Arrays.sort(samples);
            assertTrue(bytes<=RESPONSE_BYTES);
            System.out.printf(Locale.ROOT,"BENCH %s median=%.3fms p95=%.3fms maxBody=%d%n",op,samples[19]/1e6,samples[37]/1e6,bytes);
        }
        assertEquals(0,m.sweep());
        now=now.plusSeconds(61);
        long[] times=new long[20];
        for(int i=0;i<times.length;i++) {
            long start=System.nanoTime();
            int swept=m.sweep();
            times[i]=System.nanoTime()-start;
            assertTrue(swept>0 && swept<=e.settings.current().sweepSize());
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT,"BENCH sweep budget=%d median=%.3fms p95=%.3fms max=%.3fms%n",
            e.settings.current().sweepSize(),times[9]/1e6,times[18]/1e6,times[19]/1e6);
        assertEquals(2048,g.listings.values().stream().mapToInt(Listing::quantity).sum()+count(B)-64
            +game.items.inbox(B).stream().mapToInt(x->x.stack().count()).sum());
        conserved();
    }
}
