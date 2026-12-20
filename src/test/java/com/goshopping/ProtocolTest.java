package com.goshopping;

import com.goshopping.api.Economy.Code;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static com.goshopping.Protocol.*;
import static com.goshopping.Protocol.Op.*;
import static com.goshopping.SettingsService.JSON;
import static org.junit.jupiter.api.Assertions.*;

class ProtocolTest extends GameFixture {
    Request ask(Op op,Intent intent) {
        return new Request(VERSION,id(),op,ZERO,0,0,Query.FIRST,intent);
    }
    Request change(Op op,Intent intent,ServerEconomyInfo info) {
        return new Request(VERSION,id(),op,info.ticket(),info.settings(),info.catalog(),Query.FIRST,intent);
    }
    Page okPage(Request r,UUID viewer,Admin a) {
        var reply=game.gateway.handle(r,viewer,a);
        assertEquals(Code.OK,reply.code(),r.op().name());
        assertEquals(r.id(),reply.id());
        assertEquals(r.op(),reply.op());
        return JSON.fromJson(reply.body(),Page.class);
    }
    ServerEconomyInfo info(UUID player) { return okPage(ask(HOME,Intent.NONE),player,USER).info(); }
    Intent target(Object id,long rev,int n) { return new Intent(id.toString(),rev,n,0,false,"","",""); }
    Intent setting(String key,String value) { return new Intent(key,0,0,0,false,"","",value); }

    @Test void invalidAmountsAndWrongVersionLeaveTheTicketAndMoneyIntact() {
        var session=info(A);
        for(int count:new int[]{-1,6337,Integer.MAX_VALUE})
            assertEquals(Code.RANGE,game.gateway.handle(change(BUY,target("goshopping:bread",0,count),session),A,USER).code());
        var badPay=new Intent(B.toString(),0,0,-5,false,"","","");
        assertEquals(Code.RANGE,game.gateway.handle(change(PAY,badPay,session),A,USER).code());
        var valid=change(BUY,target("goshopping:bread",0,1),session);
        var wrong=new Request(VERSION+1,valid.id(),BUY,valid.ticket(),valid.settings(),valid.catalog(),valid.query(),valid.intent());
        assertEquals(Code.INVALID,game.gateway.handle(wrong,A,USER).code());
        assertEquals(session.ticket(),info(A).ticket());
        assertEquals(1000,balance(A));
        assertEquals(995,okPage(valid,A,USER).info().balance());
        conserved();
    }

    @Test void namedAllowlistValidationAndIndexedMembersAreRevisionBound() {
        var session=info(A);
        var unknown=new Intent("trusted",0,0,0,false,"players","","Unknown");
        assertEquals(Code.NOT_FOUND,game.gateway.handle(change(VALIDATE,unknown,session),A,OP).code());
        var bob=new Intent("trusted",0,0,0,false,"players","","bOB");
        okPage(change(VALIDATE,bob,session),A,OP);
        assertTrue(game.policy().trusted().isEmpty());
        var saved=okPage(change(SET,bob,session),A,OP);
        assertEquals(B.toString(),game.policy().trusted());
        var both=new Intent("trusted",0,0,0,false,"players","","#0,Alice");
        assertEquals(Code.CONFLICT,game.gateway.handle(change(SET,both,session),A,OP).code());
        okPage(change(SET,both,saved.info()),A,OP);
        reboot();
        var list=okPage(ask(TRUSTED,Intent.NONE),A,OP);
        assertEquals("Bob",list.names().get(B.toString()));
        assertEquals("Alice",list.names().get(A.toString()));
    }

    @Test void staleDayAndIneligibleClaimDoNotConsumeRewardAndRetriesAreSafe() {
        ok(set("antiAlt","true"));
        var page=okPage(ask(DAILY,Intent.NONE),A,USER);
        var view=page.detailAs(CheckIn.View.class);
        assertFalse(view.eligibility().eligible());
        var today=target("",view.day(),0);
        var yesterday=target("",view.day()-1,0);
        assertEquals(Code.CONFLICT,game.gateway.handle(change(CHECK_IN,yesterday,page.info()),A,USER).code());
        assertEquals(Code.INELIGIBLE,game.gateway.handle(change(CHECK_IN,today,page.info()),A,USER).code());
        assertFalse(game.checkIn.view(A).claimed());
        ok(set("trusted",A.toString()));
        var claim=change(CHECK_IN,today,info(A));
        var paid=okPage(claim,A,USER);
        assertEquals(1000+view.next().price(),paid.info().balance());
        assertEquals(paid.info().balance(),okPage(claim,A,USER).info().balance());
        assertEquals(Code.CLAIMED,game.gateway.handle(change(CHECK_IN,today,paid.info()),A,USER).code());
        assertEquals(1,game.checkIn.view(A).streak());
        conserved();
    }

    @Test void wireRoundTripAndMalformedFrame() {
        var req=change(PAY,new Intent(B.toString(),0,0,10,false,"","测试",""),info(A));
        var b=new FriendlyByteBuf(Unpooled.buffer());
        try {
            Request.CODEC.encode(b,req);
            assertEquals(req,Request.CODEC.decode(b));
            var reply=game.gateway.handle(req,A,USER);
            b.clear();
            Response.CODEC.encode(b,reply);
            assertEquals(reply,Response.CODEC.decode(b));
            b.clear();
            b.writeUUID(id()).writeInt(VERSION);
            b.writeVarInt(10000);
            var bad=Request.CODEC.decode(b);
            assertEquals(MALFORMED,bad.op());
            assertEquals(Code.INVALID,game.gateway.handle(bad,A,USER).code());
            assertEquals(990,balance(A));
        } finally { b.release(); }
    }

    @Test void allAdminReadsAndWritesRequirePermission() {
        for(Op op:Op.values()) if(op.admin)
            assertEquals(Code.FORBIDDEN,game.gateway.handle(ask(op,Intent.NONE),A,USER).code(),op.name());
        assertFalse(info(B).admin());
        assertTrue(okPage(ask(OVERVIEW,Intent.NONE),A,OP).info().admin());
        assertFalse(Presentation.sections(false).contains(OVERVIEW));
    }

    @Test void replayAfterEvictionOrLogoutCannotChargeAgain() {
        var info=info(A);
        var r=change(BUY,target("goshopping:bread",0,2),info);
        var response=okPage(r,A,USER);
        assertEquals(-10,response.detailAs(Receipt.class).delta());
        e.state.cache.clear();
        assertEquals(990,okPage(r,A,USER).info().balance());
        assertEquals(Code.CONFLICT,game.gateway.handle(change(BUY,r.intent(),info),A,USER).code());
        game.gateway.logout(A);
        assertEquals(Code.CONFLICT,game.gateway.handle(r,A,USER).code());
        conserved();
    }

    @Test void readsAndWritesHaveIndependentBudgetsAndPageBounds() {
        var info=info(A);
        ok(set("requestsPerSecond","2"));
        var bad=new Request(VERSION,id(),MARKET,ZERO,0,0,new Query(Integer.MAX_VALUE,0,"",""),Intent.NONE);
        assertEquals(Code.RANGE,game.gateway.handle(bad,A,USER).code());
        assertEquals(Code.RATE,game.gateway.handle(ask(HOME,Intent.NONE),A,USER).code());
        assertEquals(Code.CONFLICT,game.gateway.handle(change(PAY,Intent.NONE,info),A,USER).code());
        assertEquals(Code.OK,game.gateway.handle(ask(HOME,Intent.NONE),B,USER).code());
    }

    @Test void priceAndFeesAreFencedAndRequoted() {
        var x=listing(shop());
        var initial=info(A);
        var purchase=change(PURCHASE,target(x,rev(x),3),initial);
        ok(set("buyerBps","333"));
        assertEquals(Code.CONFLICT,game.gateway.handle(purchase,A,USER).code());
        var current=info(A);
        var quote=Presentation.quote(current,PURCHASE,50,3);
        assertEquals(154,quote.debit());
        var confirmed=okPage(change(PURCHASE,purchase.intent(),current),A,USER);
        assertEquals(1000-quote.debit(),confirmed.info().balance());
        assertEquals(quote.net(),balance(B));
        assertEquals(7,m.listing(x).quantity());
        assertTrue(game.gateway.changed());
        assertFalse(game.gateway.changed());
        conserved();
    }

    @Test void reportPrivacyModerationAndOverview() {
        var x=listing(shop());
        var info=info(A);
        var report=new Intent(x.toString(),0,0,0,true,"spam","check this","");
        var posted=okPage(change(REPORT,report,info),A,USER);
        assertEquals(Code.DUPLICATE,game.gateway.handle(change(REPORT,report,posted.info()),A,USER).code());
        var queue=okPage(ask(REPORTS,Intent.NONE),A,OP).rowsAs(ReviewRow.class);
        assertEquals(A,queue.getFirst().report().reporter());
        assertFalse(game.gateway.handle(ask(MARKET,Intent.NONE),B,USER).body().contains("check this"));
        var hide=new Intent(x.toString(),rev(x),0,0,false,"HIDE","investigate","");
        var updated=okPage(change(MODERATE,hide,posted.info()),A,OP);
        assertTrue(okPage(ask(MARKET,Intent.NONE),A,USER).rows().isEmpty());
        var snapshot=okPage(ask(OVERVIEW,Intent.NONE),A,OP).detailAs(Operations.Overview.class);
        assertEquals(1,snapshot.moderated());
        assertEquals(1,snapshot.openReports());
        assertEquals(0,snapshot.totals().discrepancy().signum());
        var r=queue.getFirst().report();
        var close=new Intent(r.id().toString(),r.revision(),0,0,false,"RESOLVED","resolved","");
        okPage(change(REVIEW,close,updated.info()),A,OP);
        assertEquals("goshopping.notice.moderate.hide",Presentation.notice(game.notices(B,0,1).getFirst().type()));
    }

    @Test void settingsValidateWithoutCommitAndTrustChangesEligibility() {
        var info=info(A);
        var input=setting("antiAlt","true");
        okPage(change(VALIDATE,input,info),A,OP);
        assertFalse(game.policy().antiAlt());
        assertEquals(Code.SETTING,game.gateway.handle(change(VALIDATE,setting("buyerBps","10001"),info),A,OP).code());
        var saved=okPage(change(SET,input,info),A,OP);
        var daily=okPage(ask(DAILY,Intent.NONE),A,USER).detailAs(CheckIn.View.class);
        assertEquals(Code.INELIGIBLE,daily.status());
        assertTrue(daily.eligibility().ageLeft()>0);
        var trust=new Intent(A.toString(),0,0,0,true,"","","");
        var trusted=okPage(change(TRUST,trust,saved.info()),A,OP);
        assertTrue(game.checkIn.view(A).eligibility().trusted());
        okPage(change(SET,setting("blocked","banned"),trusted.info()),A,OP);
        reboot();
        assertTrue(game.policy().antiAlt());
        assertEquals("banned",game.policy().blocked());
        assertTrue(game.checkIn.view(A).eligibility().eligible());
    }

    @Test void inventoryReferencesRejectChangedSlotsAndRoundTripComponents() {
        var inventory=okPage(ask(INVENTORY,Intent.NONE),B,USER);
        String key=inventory.rowsAs(Slot.class).getLast().source();
        var draft=new Draft("test:fruit",GameData.Kind.SYSTEM,"Pear","","food",0,true,7,0,Periods.DAY,List.of(new Selection(key,1)));
        var intent=new Intent(draft.id(),0,0,0,false,"CREATE","",JSON.toJson(draft));
        var receipt=okPage(change(CATALOG,intent,inventory.info()),B,OP);
        assertEquals(named,c.get(OP,draft.id()).definition().stacks().getFirst().spec());
        inventories.get(B)[1]=null;
        var request=new Intent("",0,1,2,false,key,"","");
        assertEquals(Code.MISSING_ITEMS,game.gateway.handle(change(REQUEST,request,receipt.info()),B,USER).code());
        assertTrue(g.orders.isEmpty());
    }

    @Test void stateDropsWrongGenerationDuplicateAndLateResults() {
        var model=new Presentation();
        var first=ask(SYSTEM,Intent.NONE);
        var next=ask(BUYBACK,Intent.NONE);
        assertTrue(model.begin(first,0));
        assertTrue(model.begin(next,1));
        assertFalse(model.accept(Response.result(first,Code.OK,null)));
        assertTrue(model.accept(Response.result(next,Code.CONFLICT,null)));
        assertEquals(Presentation.Phase.STALE,model.phase);
        var write=ask(PAY,Intent.NONE);
        assertTrue(model.begin(write,0));
        assertFalse(model.begin(write,2));
        assertTrue(model.expired(12001));
        assertFalse(model.accept(Response.result(write,Code.OK,null)));
        assertEquals(Presentation.Phase.ERROR,model.phase);
    }

    @Test void routeAndExactBounds() {
        var route=new Presentation.Route(MARKET).page(3).filter("apple","",2);
        assertEquals(0,route.query().page());
        assertEquals(12,route.page(2).query().offset(REWARDS));
        assertEquals(24,route.page(2).query().offset(MARKET));
        assertEquals(36,route.page(2).query().offset(SETTINGS));
        assertEquals(3,Presentation.affordable(info(A),PURCHASE,320,20));
        assertEquals(0,Presentation.affordable(info(A),PURCHASE,Long.MAX_VALUE,6336));
        assertEquals(3,Presentation.number("3",1,3));
        assertThrows(Rules.Failure.class,()->Presentation.number("2.5",1,3));
        assertThrows(Rules.Failure.class,()->Presentation.number("9",1,3));
    }

    @Test void escrowControlsArePrivateAndPreserveExactStacks() {
        var shop=shop();
        var lot=listing(shop);
        var pause=new Intent(lot.toString(),rev(lot),0,0,false,"UNLIST","","");
        var first=okPage(change(EDIT,pause,info(B)),B,USER);
        assertEquals(54,count(B));
        assertTrue(okPage(ask(MARKET,Intent.NONE),A,USER).rows().isEmpty());
        var manage=ask(MANAGE,target(shop,0,0));
        assertEquals(Code.FORBIDDEN,game.gateway.handle(manage,A,USER).code());
        assertFalse(okPage(manage,B,USER).rowsAs(Market.Card.class).getFirst().listing().listed());
        var relist=new Intent(lot.toString(),rev(lot),0,0,false,"RELIST","","");
        var next=okPage(change(EDIT,relist,first.info()),B,USER);
        assertEquals(54,count(B));
        var decrease=new Intent(lot.toString(),rev(lot),0,7,false,"QUANTITY","","");
        var adjusted=okPage(change(EDIT,decrease,next.info()),B,USER);
        assertEquals(57,count(B));
        var remove=new Intent(lot.toString(),rev(lot),0,0,false,"REMOVE","","");
        okPage(change(EDIT,remove,adjusted.info()),B,USER);
        assertEquals(64,count(B));
        conserved();
    }

    @Test void partialFillCancelDeliveryAndRead() {
        var buyer=info(A);
        var request=new Intent("",0,10,40,false,"minecraft:apple","","");
        var creation=okPage(change(REQUEST,request,buyer),A,USER);
        assertEquals(600,creation.info().balance());
        var order=okPage(ask(REQUESTS,Intent.NONE),B,USER).rowsAs(Wanted.class).getFirst().offer().order();
        var seller=info(B);
        var preview=Presentation.quote(seller,FULFILL,40,3);
        var payout=okPage(change(FULFILL,target(order.id(),order.revision(),3),seller),B,USER);
        assertEquals(preview.net(),payout.info().balance());
        var left=g.orders.get(order.id());
        var cancel=okPage(change(CANCEL,target(left.id(),left.revision(),0),creation.info()),A,USER);
        assertEquals(880,cancel.info().balance());
        assertEquals(2,cancel.info().unread());
        assertEquals(0,okPage(change(READ,Intent.NONE,cancel.info()),A,USER).info().unread());
        assertEquals(3,count(A));
        conserved();
    }

    @Test void liveCatalogAndSettingsFencesSurvivePermissionChange() {
        var previous=okPage(ask(OFFERS,Intent.NONE),A,OP).info();
        var input=target("goshopping:bread",0,1);
        var stock=new Intent(input.target(),0,0,0,false,"SET","","1 test");
        var next=okPage(change(CATALOG,stock,previous),A,OP);
        assertEquals(REVOKED,game.gateway.permissionChange(A,false));
        assertNull(game.gateway.permissionChange(A,false));
        assertEquals(Code.FORBIDDEN,game.gateway.handle(change(CATALOG,stock,next.info()),A,USER).code());
        assertEquals(Code.CONFLICT,game.gateway.handle(new Request(VERSION,id(),BUY,next.info().ticket(),
            previous.settings(),previous.catalog(),Query.FIRST,input),A,USER).code());
        okPage(change(BUY,input,next.info()),A,USER);
        assertEquals(0,c.current(A,GameData.Kind.SYSTEM,input.target()).stock());
        conserved();
    }

    @Test void searchOnlyDeliversFinalCommittedTextAndPreservesRoute() {
        var seen=new ArrayList<String>();
        var search=new com.fenestra.ui.api.state.Debounce<String>(320,seen::add);
        search.offer("a",0);
        search.offer("apple",100);
        search.tick(419);
        assertTrue(seen.isEmpty());
        search.tick(420);
        search.offer("next",430);
        search.cancel();
        search.tick(900);
        assertEquals(List.of("apple"),seen);
        var route=new Presentation.Route(SHOP,"shop",new Query(2,1,"apple","food"),118);
        assertEquals(118,route.scroll());
        assertEquals(0,route.page(1).scroll());
        assertEquals("apple",route.page(1).query().search());
    }

    @Test void everySettingHasDisplayTextBoundsAndGroup() throws Exception {
        for(String locale:List.of("en_us","zh_cn")) {
            var path=java.nio.file.Path.of("src/main/resources/assets/goshopping/lang/"+locale+".json");
            var labels=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
            for(String key:e.settings.keys()) {
                assertTrue(labels.has("goshopping.ui.key."+key),key);
                assertTrue(labels.has("goshopping.ui.bounds."+key),key);
                assertTrue(labels.has("goshopping.ui."+Presentation.group(key)),key);
            }
        }
    }
    @Test void generatedCatalogKeysAndOrderAreStableForAllThreeEditors() {
        for(var kind:GameData.Kind.values()) {
            int expected=c.nextOrder(kind);
            Draft d=new Draft("",kind,"Pear","","food",779,true,7,0,Periods.DAY,
                List.of(new Selection("minecraft:apple",1)));
            var create=change(CATALOG,new Intent("",0,0,0,false,"CREATE","",JSON.toJson(d)),info(A));
            var after=okPage(create,A,OP);
            String key="goshopping:"+create.id();
            assertEquals(expected,c.get(OP,key).definition().order());
            okPage(create,A,OP);
            assertEquals(expected+1,c.nextOrder(kind));
            d=new Draft(key,kind,"Fruit","","food",42,true,8,0,Periods.DAY,List.of(new Selection("#0",1)));
            var edit=new Intent(key,0,0,0,false,"UPDATE","",JSON.toJson(d));
            var edited=okPage(change(CATALOG,edit,after.info()),A,OP);
            assertEquals("Fruit",c.get(OP,key).definition().name());
            assertEquals(expected,c.get(OP,key).definition().order());
            var move=new Intent(key,0,0,0,false,"up","","");
            okPage(change(CATALOG,move,edited.info()),A,OP);
            assertEquals(expected-1,c.get(OP,key).definition().order());
        }
    }

    @Test void catalogSlicesUseTheRequestedViewAndCountOnlyMatchingRows() {
        var expected=new ArrayList<String>();
        for(int i=1;i<=14;i++) {
            String key="test:orchard_"+i;
            var offer=new GameData.Definition(key,GameData.Kind.SYSTEM,"Orchard "+i,
                i%2==0?"":"Seasonal fruit",i<=9?"fruit":"other",i,true,5,0,Periods.DAY,
                List.of(new Items.Stack(apple,1)));
            ok(catalog(Catalog.Edit.CREATE,key,JSON.toJson(offer)));
            expected.add(key);
        }
        for(Op view:List.of(SYSTEM,OFFERS)) {
            var ids=new ArrayList<String>();
            for(int n=0;n<2;n++) {
                var request=new Request(VERSION,id(),view,ZERO,0,0,new Query(n,0,"orchard",""),Intent.NONE);
                var page=okPage(request,A,view.admin?OP:USER);
                assertEquals(2,page.pages());
                assertEquals(n==0,page.more());
                assertEquals(n==0?view.pageSize():14-view.pageSize(),page.rows().size());
                page.rowsAs(Catalog.View.class).forEach(v->ids.add(v.definition().id()));
            }
            assertEquals(expected,ids);
        }
        var filtered=okPage(new Request(VERSION,id(),SYSTEM,ZERO,0,0,
            new Query(0,0,"orchard","fruit"),Intent.NONE),A,USER);
        assertEquals(1,filtered.pages());
        assertFalse(filtered.more());
        assertEquals(expected.subList(0,9),filtered.rowsAs(Catalog.View.class).stream()
            .map(v->v.definition().id()).toList());
    }

    @Test void completeFilteredSettingsAndBoundedPages() {
        for(String group:Presentation.GROUPS) {
            var request=new Request(VERSION,id(),SETTINGS,ZERO,0,0,new Query(0,0,"",group),Intent.NONE);
            assertEquals(Code.FORBIDDEN,game.gateway.handle(request,A,USER).code());
            var page=okPage(request,A,OP);
            assertEquals(1,page.pages(),group);
            assertFalse(page.more());
            var keys=page.rowsAs(Setting.class).stream().map(Setting::key).toList();
            assertEquals(e.settings.keys().stream().filter(k->Presentation.group(k).equals(group)).sorted().toList(),keys);
            if(group.equals("currency")) assertEquals(9,keys.size());
        }
        var found=new HashSet<String>();
        for(int index=0;;index++) {
            var query=new Query(index,0,"","");
            var page=okPage(new Request(VERSION,id(),SETTINGS,ZERO,0,0,query,Intent.NONE),A,OP);
            assertTrue(page.rows().size()<=SETTINGS.pageSize());
            for(var setting:page.rowsAs(Setting.class)) assertTrue(found.add(setting.key()));
            if(!page.more()) break;
        }
        assertEquals(new HashSet<>(e.settings.keys()),found);
    }

    @Test void exactPagesNamesAndNonMonetaryEvents() {
        UUID shop=shop();
        listing(shop);
        var stores=okPage(ask(STORES,Intent.NONE),A,OP);
        assertEquals("Apple Store",stores.names().get(shop.toString()));
        assertEquals(e.state.accounts.get(B).name(),stores.names().get(B.toString()));
        assertEquals(1,stores.pages());
        assertFalse(stores.more());
        var history=okPage(ask(HISTORY,Intent.NONE),B,USER);
        assertTrue(history.rowsAs(History.class).stream().noneMatch(x->x.entry().delta()==0));
        var first=okPage(ask(SETTINGS,Intent.NONE),A,OP);
        assertEquals((e.settings.keys().size()+SETTINGS.pageSize()-1)/SETTINGS.pageSize(),first.pages());
        assertTrue(first.more());
        var last=okPage(new Request(VERSION,id(),SETTINGS,ZERO,0,0,
            new Query(first.pages()-1,0,"",""),Intent.NONE),A,OP);
        assertFalse(last.more());
        assertEquals(first.pages(),last.pages());
        assertFalse(last.rows().isEmpty());
    }
    @Test void categoryDraftUsesServerInventoryAndDoesNotLeakUnusedGroups() {
        var session=info(B);
        var intent=new Intent("",0,0,0,true,"CREATE",Gateway.source(1,named),"[\"Harvest\",\"丰收\"]");
        var create=change(CATEGORY,intent,session);
        assertEquals(Code.FORBIDDEN,game.gateway.handle(create,B,USER).code());
        var saved=okPage(create,B,OP);
        String key="goshopping:"+create.id();
        assertEquals(named,g.categories.get(key).icon());
        assertEquals(saved.info().catalog(),okPage(create,B,OP).info().catalog());
        var groups=okPage(ask(CATEGORIES,Intent.NONE),B,OP).rowsAs(CategoryRow.class);
        assertTrue(groups.stream().anyMatch(row->row.category().id().equals(key) && row.uses()==0));
        var publicView=okPage(ask(SYSTEM,Intent.NONE),A,USER);
        assertEquals(List.of("goshopping:food"),publicView.categories());
        assertEquals(1,publicView.registry().size());
        var edit=new Intent(key,0,0,0,true,"UPDATE","#","[\"Food\",\"丰收\"]");
        assertEquals(Code.DUPLICATE,game.gateway.handle(change(CATEGORY,edit,saved.info()),B,OP).code());
        var oldIcon=change(CATEGORY,intent,saved.info());
        inventories.get(B)[1]=null;
        assertEquals(Code.MISSING_ITEMS,game.gateway.handle(oldIcon,B,OP).code());
        var draft=new Draft("",GameData.Kind.SYSTEM,"Pear","","unknown",0,true,7,0,Periods.DAY,
            List.of(new Selection("minecraft:apple",1)));
        assertEquals(Code.CONTENT,game.gateway.handle(change(CATALOG,
            new Intent("",0,0,0,false,"CREATE","",JSON.toJson(draft)),saved.info()),B,OP).code());
        assertEquals(7,g.categories.size());
    }
}
