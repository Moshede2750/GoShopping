package com.goshopping;

import com.fenestra.ui.api.engine.*;
import com.fenestra.ui.api.widget.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.core.registries.Registries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import static com.goshopping.Protocol.*;
import static com.goshopping.Protocol.Op.*;

/** Opt-in integrated test only. Never included by the publication build. */
@EventBusSubscriber(modid="goshopping",value=Dist.CLIENT)
public class ClientCheck {
    static int step=-1,frames,wait;
    static boolean boot,zh;
    static final boolean reopen=Boolean.getBoolean("goshopping.reopen");
    static volatile UUID shop;
    static long pauseUntil,helpStart;
    static Node window;
    static Path folder;
    static final List<Op> views=List.of(HOME,SYSTEM,BUYBACK,MARKET,REQUESTS,MINE,MANAGE,DAILY,INBOX,HISTORY,OVERVIEW,
        SETTINGS,OFFERS,RECYCLING,REWARDS,REPORTS,STORES,LOTS,TRUSTED,BLOCKED,HOLDS,AUDIT,NOTICES,PLAYERS,SHOP,OWN,SHOPS,SALES);
    static void inspect(Node n) {
        if(n.failed()) throw new AssertionError(n.id());
        n.children().forEach(ClientCheck::inspect);
    }
    static void check(boolean ok,String what) {
        if(!ok) throw new AssertionError(what+" step="+step);
    }
    static void press(Storefront s,String key) {
        var scene=s.currentScene();
        scene.active(true);
        var layers=scene.root().children();
        Node top=layers.get(layers.size()-2);
        Node button=find(s,top,Storefront.t(key).getString());
        check(button!=null && scene.focus(button),"Missing "+key);
        scene.key(true,257,0,0);
        scene.key(false,257,0,0);
    }
    static Node find(Storefront s,Node n,String label) {
        if(!n.visible()) return null;
        if(n.id().startsWith("action-")) {
            var text=s.description(n,false);
            if(text!=null && text.getString().equals(label)) return n;
        }
        for(Node child:n.children()) {
            var match=find(s,child,label);
            if(match!=null) return match;
        }
        return null;
    }
    static void size(Minecraft mc,int w,int h,int scale) {
        var win=mc.getWindow();
        win.setWidth(w);
        win.setHeight(h);
        mc.resizeDisplay();
        win.setGuiScale(scale==0?win.calculateScale(0,mc.isEnforceUnicode()):scale);
        mc.screen.resize(mc,win.getGuiScaledWidth(),win.getGuiScaledHeight());
    }
    static void snap(Minecraft mc,String key) throws Exception {
        var win=mc.getWindow();
        try(var img=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            check(img.getWidth()==win.getWidth() && img.getHeight()==win.getHeight(),"Framebuffer");
            img.writeToFile(folder.resolve(key+".png"));
        }
    }
    static void load(Storefront s,Op op) {
        ready=net.minecraft.Util.getMillis()+(step>views.size()?60:85);
        s.load(new Presentation.Route(op,op==SHOP || op==MANAGE || op==SALES?shop.toString():"",Query.FIRST,0));
    }
    static void log(String line) throws Exception {
        System.out.println("UI-CHECK "+line);
        Files.writeString(folder.resolve("results.txt"),line+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    static final int[][] sizes={{1600,967},{1600,920},{2560,1440},{800,405},{640,360},{3840,2160},{3440,1440},{854,480},{1280,720},{1920,1080},{1024,768}};
    static int resolution,zoom,phase,action;
    static final Op[] stress=java.util.stream.Stream.concat(views.stream(),java.util.stream.Stream.of(CATEGORIES)).toArray(Op[]::new);
    static com.fenestra.ui.api.layout.Rect stable;
    static long ready;
    static Node input(Node node) {
        if(node.id().startsWith("input-")) return node;
        for(Node child:node.children()) { Node found=input(child); if(found!=null)return found; }
        return null;
    }
    static void checkRow(Storefront s,Node row) {
        check(row.maxLeft()==0,"Horizontal scroll");
        int edge=row.bounds().x();
        for(var child:row.children()) if(child.visible()) {
            check(child.bounds().equals(child.clipped()) && child.bounds().x()>=edge &&
                child.bounds().right()<=row.bounds().right(),"Clipped or overlapping control "+child.id()+" "+child.bounds());
            edge=child.bounds().right();
            if(child.id().startsWith("action-"))
                check(s.description(child,true)==null,"Duplicate help "+s.description(child,true));
        }
    }
    static String proof="alignment/";
    static List<com.fenestra.ui.api.layout.Rect> anchor;
    static List<com.fenestra.ui.api.layout.Rect> controls(Storefront s) {
        return s.pager.children().stream().map(Node::bounds).toList();
    }
    static void evidence(Storefront s,Minecraft mc,String name,boolean first) throws Exception {
        if(first) anchor=controls(s);
        check(anchor.equals(controls(s)),"Moving pager "+name);
        log("Pinned "+name+" "+anchor+" rows="+s.page.rows().size()+" pages="+s.page.pages());
        snap(mc,proof+name);
    }
    static void verifyCards(Storefront s,Node grid,int tracks) {
        var cards=grid.children();
        for(int i=0;i<cards.size();i++) {
            Node card=cards.get(i), peer=cards.get(i-i%tracks);
            var footer=card.children().getLast();
            var ref=peer.children().getLast();
            check(card.bounds().height()==peer.bounds().height(),"Unequal card heights");
            check(footer.bounds().y()==ref.bounds().y() && footer.bounds().bottom()==card.bounds().bottom()-7,
                "Misaligned footer "+s.route.op()+" "+footer.bounds()+" "+card.bounds());
            if(s.route.op()==SYSTEM || s.route.op()==BUYBACK) {
                for(int j=1;j<=4;j++) check(card.children().get(j).bounds().y()==peer.children().get(j).bounds().y(),
                    "Catalog metadata drift");
                var detail=footer.children().getFirst().bounds();
                check(detail.width()>0 && detail.height()>0,"Missing category "+detail);
                var button=footer.children().getLast().bounds();
                check(button.width()==96 && button.height()==20 && button.right()==card.bounds().right()-7,"Action slot");
            }
        }
    }
    static void verify(Storefront s) {
        var scene=s.currentScene();
        check(scene.transform().y()==0 && scene.transform().x()==0,"Window motion");
        check(s.window==window && window.parent()!=null && s.window.bounds().equals(stable),"Changed window");
        checkRow(s,s.header);
        if(!s.route.op().admin) {
            checkRow(s,s.bar);
            check(s.bar.children().size()==10 && s.bar.children().getLast().visible(),"Hidden admin");
        }
        if(s.route.op()==MARKET || s.route.op()==SYSTEM || s.route.op()==BUYBACK || s.route.op()==REQUESTS) {
            Node cards=s.scroll.children().getFirst().children().getLast();
            if(!s.page.rows().isEmpty()) {
                verifyCards(s,cards,3);
                Node first=cards.children().getFirst();
                if(s.scroll.scrollTop()==0)
                    check(first.bounds().equals(first.clipped()),"Partial first card "+first.bounds()+" "+first.clipped());
                else if(step==views.size() && action==44)
                    check(cards.children().getLast().bounds().equals(cards.children().getLast().clipped()),"Partial last card");
                check(first.bounds().width()<cards.bounds().width()/2,"Single item stretched");
            }
        }
        if(s.rail!=null) {
            check(s.rail.bounds().equals(s.rail.clipped()) && s.rail.bounds().bottom()<=s.window.bounds().bottom(),"Rail bounds");
            check(s.rail.maxLeft()==0,"Rail overflow");
        }
        if(s.route.op()==DAILY) {
            var pair=s.scroll.children().getFirst().children().getLast();
            var left=pair.children().getFirst();
            var right=pair.children().getLast();
            check(left.children().getFirst().bounds().y()==right.bounds().y()
                && left.children().getLast().bounds().bottom()==right.bounds().bottom(),"Daily mismatch "+left.bounds()+" "+right.bounds());
            check(right.bounds().bottom()>=s.scroll.bounds().bottom()-7,"Daily underfill "+right.bounds()+" "+s.scroll.bounds());
            check(right.children().getLast().bounds().bottom()==right.bounds().bottom()-11,"Calendar bottom");
        }
        if(s.route.op()==OVERVIEW && s.rail.maxTop()>0) {
            int start=s.rail.scrollTop();
            int body=s.scroll.scrollTop();
            s.rail.scroll(0,s.rail.maxTop());
            scene.layoutNow();
            check(s.rail.scrollTop()==s.rail.maxTop() && s.scroll.scrollTop()==body,"Independent scroll");
            s.rail.scroll(0,start);
            scene.layoutNow();
        }
        if(s.route.op()==AUDIT) {
            var last=s.rail.children().getLast();
            check(last.bounds().equals(last.clipped()),"Last entry not revealed "+last.bounds()+" "+last.clipped());
            check(s.rail.maxTop()==0 || s.rail.scrollTop()>0,"Rail did not scroll");
        }
        if(Set.of(OFFERS,RECYCLING,REWARDS,MANAGE,MINE,STORES,LOTS,SHOPS,OWN,INBOX,NOTICES,HOLDS,SHOP).contains(s.route.op())
             && !s.page.rows().isEmpty()) {
            boolean two=Set.of(OFFERS,RECYCLING,REWARDS,STORES,LOTS,NOTICES,HOLDS).contains(s.route.op());
            verifyCards(s,s.scroll.children().getFirst().children().getLast(),two?2:3);
        }
        if(s.pager!=null) {
            check(s.pager.parent()==s.scroll.parent() && s.pager==s.pager.parent().children().getLast(),"Pager location");
            check(s.scroll.bounds().bottom()==s.pager.bounds().y() && s.pager.bounds().bottom()==s.region.bounds().bottom(),"Pager anchor");
            check(s.pager.bounds().equals(s.pager.clipped()),"Clipped pager");
            var rects=controls(s);
            check(rects.getFirst().width()==88 && rects.getLast().width()==88 && rects.get(1).width()==124,"Pager slots");
        }
        check((s.pager!=null)==(s.page.pages()>1),"Pager visibility");
    }
    static void exercise(Storefront s,Minecraft mc) throws Exception {
        var scene=s.currentScene();
        scene.active(true);
        switch(action++) {
            case 0 -> {
                load(s,HOME);
            }
            case 1 -> {
                check(scene.focus(s.bar.children().getFirst()),"Tab start");
                for(int i=1;i<10;i++) {
                    scene.key(true,258,0,0); scene.key(false,258,0,0);
                    check(scene.focus()==s.bar.children().get(i),"Tab focus "+i);
                }
                scene.key(true,262,0,0); scene.key(false,262,0,0);
                check(scene.focus()==s.bar.children().getFirst(),"Right arrow wrap");
                scene.key(true,263,0,0); scene.key(false,263,0,0);
                check(scene.focus()==s.bar.children().getLast(),"Left arrow wrap");
                scene.key(true,258,0,1); scene.key(false,258,0,1);
                check(scene.focus()==s.bar.children().get(8),"Reverse Tab");
                press(s,"tab.SYSTEM");
            }
            case 2 -> press(s,"refresh");
            case 3 -> press(s,"item.food");
            case 4 -> {
                check(s.route.query().filter().equals("goshopping:food"),"Category");
                check(scene.focus(input(s.region)),"Search focus");
                check(scene.text(Input.Kind.COMPOSE,"面包",0),"IME preview");
                scene.text(Input.Kind.CANCEL_COMPOSITION,"",0);
                scene.text(Input.Kind.TEXT,"bread",0);
                scene.key(true,257,0,0); scene.key(false,257,0,0);
                ready=net.minecraft.Util.getMillis()+450;
            }
            case 5 -> { check(s.route.query().search().equals("bread"),"Search"); load(s,SYSTEM); }
            case 6 -> press(s,"BUY");
            case 7 -> { snap(mc,"purchase"); press(s,"cancel"); }
            case 8 -> { check(!scene.scoped(),"Sheet cancel"); press(s,"BUY"); }
            case 9 -> press(s,"confirm");
            case 10 -> {
                check(s.info.balance()==980,"Expected one purchase");
                check(s.showingReceipt(),"Missing receipt");
                snap(mc,"receipt");
                load(s,REQUESTS);
            }
            case 11 -> press(s,"REQUEST");
            case 12 -> press(s,"registry");
            case 13 -> {
                check(scene.root().children().size()>=4,"Picker missing");
                snap(mc,"picker");
                while(scene.scoped() && s.dismiss()) { }
                load(s,OFFERS);
            }
            case 14 -> press(s,"edit");
            case 15 -> { snap(mc,"editor"); press(s,"confirm"); }
            case 16 -> { check(s.info.catalog()>0,"Catalog update"); load(s,SETTINGS); }
            case 17 -> press(s,"next");
            case 18 -> { check(s.route.query().page()==1,"Next"); press(s,"prev"); }
            case 19 -> { if(zh) { s.themeSelection.set(0); ready=net.minecraft.Util.getMillis()+2300; } check(s.route.query().page()==0,"Previous"); load(s,DAILY); if(zh) ready=net.minecraft.Util.getMillis()+2300; }
            case 20 -> { if(zh) snap(mc,"categories/eligible"); press(s,"CHECK_IN"); }
            case 21 -> press(s,"confirm");
            case 22 -> {
                check(s.info.balance()==990,"Reward");
                ready=net.minecraft.Util.getMillis()+2400;
            }
            case 23 -> { check(!s.showingReceipt(),"Receipt duration"); snap(mc,"claimed"); if(zh) s.themeSelection.set(1); load(s,MARKET); }
            case 24 -> press(s,"item.blocks");
            case 25 -> {
                check(s.page.rows().size()==1 && s.page.rowsAs(Market.Card.class).getFirst().listing().label().startsWith("minecraft:oak_log "),"Blocks");
                snap(mc,"blocks");
                press(s,"item.other");
            }
            case 26 -> {
                check(s.page.rowsAs(Market.Card.class).stream().anyMatch(c->c.listing().label().startsWith("minecraft:redstone ")),"Redstone");
                snap(mc,"other");
                press(s,"REPORT");
            }
            case 27 -> { snap(mc,"report"); press(s,"cancel"); }
            case 28 -> { load(s,MANAGE); }
            case 29 -> press(s,"REMOVE");
            case 30 -> { snap(mc,"return"); press(s,"cancel"); }
            case 31,33,35 -> { if(scene.scoped()) { snap(mc,"create-"+s.route.op()); press(s,"cancel"); } load(s,List.of(OFFERS,RECYCLING,REWARDS).get((action-32)/2)); }
            case 32,34,36 -> press(s,"create");
            case 37 -> { snap(mc,"create-REWARDS"); press(s,"cancel"); }
            case 38 -> load(s,SETTINGS);
            case 39 -> {
                evidence(s,mc,"settings-first",true);
                s.load(s.route.page(s.page.pages()-1));
            }
            case 40 -> {
                evidence(s,mc,"settings-last",false);
                check(!s.page.more(),"Last settings page");
                Node all=find(s,s.region,Storefront.t("all").getString());
                check(all!=null && scene.focus(all),"Currency tab group");
                scene.key(true,262,0,0); scene.key(false,262,0,0);
            }
            case 41 -> {
                check(s.route.query().filter().equals("currency") && s.page.rows().size()==9 &&
                    s.pager==null && s.scroll.maxTop()==0,"Currency must fit");
                log("Currency rows=9 pages=1 scroll=0");
                snap(mc,proof+"currency");
                load(s,SYSTEM);
            }
            case 42 -> {
                evidence(s,mc,"shop-first",true);
                var cards=s.scroll.children().getFirst().children().getLast().children();
                var buttons=cards.subList(0,3).stream().map(c->c.children().getLast().children().getLast().bounds()).toList();
                log("Shop buttons "+buttons);
                var label=cards.get(2).children().get(2);
                var help=s.description(label,true);
                check(help!=null && help.getString().equals(s.page.rowsAs(Catalog.View.class).get(2).definition().description()),
                    "Full description missing");
                check(scene.focus(label) && scene.traverse(scene.root(),true),"Description focus");
                s.keyPressed(258,0,0);
                s.keyReleased(258,0,0);
                check(scene.focus()==label,"Tab to description");
                scene.pointer(Input.Kind.MOVE,label.bounds().x()+2,label.bounds().y()+2,0,0,-1);
                helpStart=s.now();
                check(!s.helpReady(label),"Premature description tooltip");
                ready=net.minecraft.Util.getMillis()+50;
            }
            case 43 -> {
                var target=scene.focus();
                check(target!=null && s.description(target,true)!=null,"Description lost focus");
                long elapsed=s.now()-helpStart;
                if(!s.helpReady(target) && elapsed<1800) {
                    scene.pointer(Input.Kind.MOVE,target.bounds().x()+2,target.bounds().y()+2,0,0,-1);
                    action=43;
                    return;
                }
                check(elapsed>=400 && s.helpReady(target),"Description tooltip delay "+elapsed);
                log("Description help visible after "+elapsed+" active ms");
                snap(mc,proof+"shop-help");
                scene.key(true,257,0,0); scene.key(false,257,0,0);
                check(scene.scoped() && s.dismiss(),"Expand description");
                ready=net.minecraft.Util.getMillis()+400;
                scene.pointer(Input.Kind.MOVE,1,1,0,0,-1);
                scene.focus(null);
                s.scroll.scroll(0,s.scroll.maxTop());
                scene.layoutNow();
            }
            case 44 -> { evidence(s,mc,"shop-scrolled",false); press(s,"next"); }
            case 45 -> {
                evidence(s,mc,"shop-last",false);
                check(!s.page.more() && s.page.rows().size()==2,"Last offer page");
                press(s,"prev");
            }
            case 46 -> { evidence(s,mc,"shop-back",false); load(s,OFFERS); }
            case 47 -> { evidence(s,mc,"admin-first",true); press(s,"next"); }
            case 48 -> { evidence(s,mc,"admin-last",false); load(s,SETTINGS); }
            case 49 -> {
                if(zh && proof.equals("alignment/")) {
                    proof="alignment/1600x920-";
                    size(mc,1600,920,3);
                    stable=null;
                    action=38;
                    load(s,SETTINGS);
                } else if(zh) {
                    stable=null;
                    size(mc,2560,1440,3);
                    s.themeSelection.set(0);
                    load(s,DAILY);
                } else { step=views.size()+1; startSize(mc,s); }
            }
            default -> CategoryCheck.exercise(action-1,s,mc);
        }
    }
    // Bulk seed only the disposable integrated test world, after the normal interaction sequence.
    static void bulk(Gameplay game) {
        var e=game.e;
        var g=game.g;
        var item=game.items.storage.resolve("minecraft:apple");
        var base=g.definitions.get("goshopping:bread");
        for(int i=0;i<700;i++) {
            String key="bulk:offer_"+i;
            g.definitions.put(key,base.copy(key,true,500+i));
        }
        for(int i=0;i<80;i++) {
            UUID owner=UUID.randomUUID(), store=UUID.randomUUID();
            check(e.join(owner,"Trader"+i).ok(),"seed player");
            check(e.run(UUID.randomUUID(),"open",null,List::of,p->{
                p.mint=16;
                p.requestFunds(owner,0,16);
                g.shops.put(store,new GameData.Shop(store,owner,"Orchard "+store.toString().substring(0,5),"",item,true,false,p.now,p.now,p.sequence));
            }).ok(),"seed escrow");
            for(int j=0;j<16;j++) {
                UUID lot=UUID.randomUUID(), order=UUID.randomUUID();
                check(e.run(UUID.randomUUID(),"request.create",null,List::of,p->{
                    p.post(owner,0,0,null,null);
                    g.listings.put(lot,new GameData.Listing(lot,store,owner,item,"Apple",1,1,p.now,p.now+604800000L,GameData.Life.ACTIVE,true,false,p.sequence));
                    g.orders.put(order,new GameData.Order(order,owner,item,"Apple",1,1,1,1,GameData.Life.ACTIVE,p.now,p.now+604800000L,p.sequence));
                    game.notice(p,owner,"return.pending",Map.of("id",lot.toString()));
                }).ok(),"seed rows");
            }
        }
        String terms=String.join(",",java.util.stream.IntStream.range(0,60).mapToObj(i->"word"+i).toList());
        check(e.settings.set(new Admin("qa",()->true),UUID.randomUUID(),e.state.revision,"blocked",terms).ok(),"bulk policy");
        g.validate(e.state);
        check(Engine.totals(e.state).discrepancy().signum()==0,"bulk reconciliation");
        System.out.println("BULK listings="+g.listings.size()+" orders="+g.orders.size()+" definitions="+g.definitions.size()+" ledger="+e.state.ledger.size());
    }
    static void startSize(Minecraft mc,Storefront s) {
        if(resolution==7 && zoom==0) {
            var server=mc.getSingleplayerServer();
            server.execute(()->bulk(GoShopping.game(server)));
        }
        int[] dims=sizes[resolution];
        Effects.configure(resolution==0 && zoom==1
                ? new Effects.Settings(Effects.Mode.OFF,Effects.Quality.LOW,false) : Effects.Settings.DEFAULT);
        size(mc,dims[0],dims[1],zoom);
        s.themeSelection.set(zoom==5 && resolution==0?(zh?1:0):Math.floorMod(zoom+resolution+(zh?1:0),4));
        stable=null;
        load(s,stress[phase]);
    }
    @SubscribeEvent public static void run(RenderFrameEvent.Post event) throws Exception {
        Minecraft mc=Minecraft.getInstance();
        if(mc.getOverlay()!=null || step==999) return;
        if(!boot && mc.screen instanceof TitleScreen) {
            boot=true;
            mc.options.hideGui=true;
            pauseUntil=net.minecraft.Util.getMillis()+2000;
            Effects.configure(Effects.Settings.DEFAULT);
            String name="UI-"+UUID.randomUUID();
            mc.options.guiScale().set(2);
            mc.options.renderDistance().set(3);
            mc.resizeDisplay();
            Files.createDirectories(Path.of("review/categories"));
            var saved=Path.of("review/categories/world.txt");
            if(reopen) {
                String previous=Files.readString(saved);
                check(previous.matches("UI-[a-f0-9-]{36}"),"Unexpected world");
                mc.createWorldOpenFlows().openWorld(previous,()->{throw new AssertionError("Open failed");});
                return;
            }
            Files.writeString(saved,name);
            mc.createWorldOpenFlows().createFreshLevel(name,
                new LevelSettings(name,GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT),
                new WorldOptions(7L,false,false),r -> r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)
                    .createWorldDimensions(),mc.screen);
            return;
        }
        if(mc.player==null || mc.level==null) return;
        if(step<0 && mc.screen==null && ++wait>40) {
            step=0;
            zh=mc.getLanguageManager().getSelected().equals("zh_cn");
            folder=Path.of("review");
            Files.createDirectories(folder.resolve("alignment"));
            if(!reopen) Files.writeString(folder.resolve("results.txt"),"");
            pauseUntil=net.minecraft.Util.getMillis()+2100;
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            if(reopen) {
                step=views.size();
                action=90;
            } else server.execute(()->{
                var game=GoShopping.game(server);
                var storage=game.items.storage;
                var icon=storage.resolve("minecraft:chest");
                var operator=new Admin(player.toString(),()->true);
                game.e.edit(operator,UUID.randomUUID(),Engine.Edit.GIVE,player,1000);
                int order=0;
                for(String item:List.of("golden_carrot","warped_nylium","apple","emerald","diamond","carrot","potato",
                    "oak_log","gold_ingot","iron_ingot","coal","copper_ingot","amethyst_shard")) {
                    order++;
                    String note=switch(order) {
                        case 1 -> zh?"适合远行的口粮。":"Food for a long journey.";
                        case 2 -> (zh?"在诡异森林中采集，适合装饰庭院。使用带精准采集的工具可完整收回。":
                            "Gathered in the warped forest. Ideal for gardens. Use a tool with Silk Touch to collect it intact. ").repeat(3).strip();
                        default -> "";
                    };
                    String id="sample:"+item;
                    var spec=storage.resolve("minecraft:"+item);
                    var definition=new GameData.Definition(id,GameData.Kind.SYSTEM,order==1?(zh?"金胡萝卜":"Golden Carrot"):order==2?(zh?"森林系列":"Forest collection"):"",
                        game.policy().plain(note,512,false,false),order==1?"食物":Set.of(3,6,7).contains(order)?"food":order==2||order==8?"blocks":"other",order,true,
                        order==2?5000:order*3,order%2==0?0:8,Periods.DAY,List.of(new Items.Stack(spec,order==2?64:1)));
                    var result=game.catalog.edit(operator,UUID.randomUUID(),game.g.revision,Catalog.Edit.CREATE,id,
                        SettingsService.JSON.toJson(definition));
                    check(result.ok(),"Offer fixture "+id+" "+result.code());
                }
                game.market.saveShop(UUID.randomUUID(),player,null,0,zh?"山谷杂货铺":"Valley Goods",
                    zh?"来自山谷的矿石、工具与新鲜食材。":"Tools, gems and fresh food from the valley.",icon,true);
                shop=game.g.shops.keySet().iterator().next();
                int index=0;
                for(String key:List.of("redstone","diamond_pickaxe","oak_log","apple","diamond","ender_pearl")) {
                    var spec=storage.resolve("minecraft:"+key);
                    int amount=spec.max()==1?1:8;
                    game.items.deliver(UUID.randomUUID(),player,List.of(new Items.Stack(spec,amount)),"test","supply");
                    game.market.list(UUID.randomUUID(),player,shop,spec,Math.min(amount,6),12+index*7);
                    if(index<3) game.market.request(UUID.randomUUID(),player,spec,1,4+index);
                    index++;
                }
                game.ops.report(UUID.randomUUID(),player,true,game.g.listings.keySet().iterator().next(),"spam",
                    zh?"请核对该商品的描述和价格。":"Please check the item description and price.");
            });
            if(zh) net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(75));
            else mc.getConnection().sendCommand("goshopping menu");
            return;
        }
        if(!(mc.screen instanceof Storefront s)) return;
        // Advance the test client's normal focus-dependent timers even when another OS window has focus.
        if(!mc.isWindowActive()) mc.setWindowActive(true);
        if(stable!=null) {
            check(s.window==window && stable.equals(s.window.bounds()),"Window bounds during interaction");
            check(s.currentScene().transform().y()==0,"Jolt");
        }
        if(s.busy() || net.minecraft.Util.getMillis()<Math.max(pauseUntil,ready)) return;
        check(s.page!=null,"No response "+s.route.op()+" "+s.state.phase);
        if(window==null) {
            window=s.window;
            if(zh) size(mc,2560,1440,3); else size(mc,1600,920,2);
            s.themeSelection.set(zh && !reopen?1:0);
            s.currentScene().focus(null);
            return;
        }
        if(++frames<(step>views.size()?3:10)) return;
        if(stable==null) stable=s.window.bounds();
        verify(s);
        frames=0;
        check(window==s.window && window.parent()!=null,"Remount");
        if(step>views.size()) check(!s.showingReceipt(),"Receipt covered navigation");
        check(s.scroll.maxLeft()==0 && s.region.maxLeft()==0,"Horizontal overflow");
        inspect(s.currentScene().root());
        var win=mc.getWindow();
        Op op=s.route.op();
        String label=win.getWidth()+"x"+win.getHeight()+"-g"+(int)win.getGuiScale()+"-"+op;
        log(label+" "+s.window.bounds()+" "+s.header.bounds()+" "+s.region.bounds()+" "+s.currentScene().transform()
             +" rows="+s.page.rows().size()+" "+s.info.balance()+" theme="+s.themeSelection.get());
        if(step<views.size()) {
            check(op==views.get(step),"Wrong route");
            snap(mc,label);
            if(++step<views.size()) { load(s,views.get(step)); return; }
        }
        if(step==views.size()) { exercise(s,mc); return; }
        int cap=win.calculateScale(0,mc.isEnforceUnicode());
        check((int)win.getGuiScale()==(zoom==0?cap:zoom),"Scale mismatch");
        if(op==MARKET) log("Effects "+label+" "+Effects.status()+" capture="+s.surface().capture());
        boolean sample=resolution==0 && zoom==5 || resolution==1 && zoom==3 || resolution==2 && zoom==3;
        if(resolution==0 && s.themeSelection.get()==3 && (op==SYSTEM || op==SETTINGS))
            snap(mc,"alignment/contrast-"+op);
        if(sample || (zoom==0 && (op==MARKET || op==AUDIT)) || (resolution==0 && (op==HOME || op==MARKET)))
            snap(mc,"matrix-"+win.getWidth()+"x"+win.getHeight()+"-"+(zoom==0?"auto":"g"+zoom)+"-"+op);
        if(resolution==7 && zoom==0 && op==PLAYERS) check(s.page.rows().isEmpty(),"Offline transfer targets");
        if(resolution==7 && zoom==0 && Set.of(OFFERS,MARKET,REQUESTS,BLOCKED).contains(op)) {
            check(s.page.pages()>1 && s.page.rows().size()==op.pageSize(),"Bulk page "+op);
            snap(mc,"alignment/bulk-"+op);
        }
        if(++phase<stress.length) { load(s,stress[phase]); return; }
        phase=0;
        log("PASS "+win.getWidth()+"x"+win.getHeight()+" requested="+zoom+" effective="+win.getGuiScale()+" cap="+cap+" rail="+s.rail.maxTop());
        if(++zoom>Math.max(5,cap)) { resolution++; zoom=0; }
        if(resolution<sizes.length) { startSize(mc,s); return; }
        log("COMPLETE");
        step=999;
        mc.stop();
    }
}
