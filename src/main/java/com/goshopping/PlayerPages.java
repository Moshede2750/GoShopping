package com.goshopping;

import com.fenestra.ui.api.engine.Node;
import com.fenestra.ui.api.state.*;
import com.fenestra.ui.api.widget.*;
import com.goshopping.api.Economy;
import com.goshopping.api.Economy.Code;
import java.time.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import static com.goshopping.GameData.*;
import static com.goshopping.Protocol.*;
import static com.goshopping.Protocol.Op.*;
import static com.goshopping.Presentation.*;
import static com.goshopping.SettingsService.JSON;
import static com.fenestra.ui.api.engine.Node.Align.*;
import static com.fenestra.ui.api.widget.Ui.Variant.*;

import static com.goshopping.Storefront.*;
import static com.goshopping.api.Economy.Code.*;

final class PlayerPages {
    private final Storefront s;
    private final Ui u;
    private final Op op;
    private final Query q;
    private final Page page;
    private final ServerEconomyInfo info;
    PlayerPages(Storefront s,Ui u) {
        this.s=s; this.u=u; page=s.page; info=s.info; op=s.route.op(); q=s.route.query();
    }
    private Component money(long amount) { return s.money(amount); }
    private Node link(Op next) { return button(u,next.name(),()->s.go(next)); }
    private Node action(String key,boolean allowed,Component reason,Runnable task) {
        return u.button(t(key),task).variant(PRIMARY).size(Ui.Size.SMALL).available(()->allowed,()->reason).build();
    }
    private Node picture(Items.Spec spec,int side,int height) {
        var item=stack(spec);
        return preview(u,()->item,false,side,true).size(-1,height);
    }
    private Component itemName(Items.Spec spec,int units) {
        Component name=plain(stack(spec).getHoverName().getString(128));
        return units>1?t("units",name,units):name;
    }
    private Node shortcut(Op dest,net.minecraft.world.item.Item item) {
        return u.card(true,true,false,u.row(preview(u,item::getDefaultInstance,false,16,false),
            u.button(title(dest),()->s.go(dest)).variant(GHOST).size(Ui.Size.SMALL).icons("","right").build().flex(1,1))
            .gap(1)).padding(6);
    }
    private Node filters(boolean catalog) {
        var labels=catalog?List.of("order","name","price"):List.of("newest","low","high");
        Node rail=u.card(false,true,false,u.heading(t("category"))).padding(7).gap(4).size(128,-1).viewport(false,true);
        List<String> cats=new ArrayList<>(List.of(""));
        cats.addAll(page.categories());
        for(String c:cats) {
            Category group=catalog && !c.isEmpty()?s.category(c):null;
            var model=group!=null?emblem(group):(switch(c) {
                case "food" -> net.minecraft.world.item.Items.APPLE;
                case "blocks" -> net.minecraft.world.item.Items.GRASS_BLOCK;
                case "gear" -> net.minecraft.world.item.Items.DIAMOND_PICKAXE;
                case "" -> net.minecraft.world.item.Items.CHEST;
                default -> net.minecraft.world.item.Items.BUNDLE;
            }).getDefaultInstance();
            Node filter=u.button(c.isEmpty()?t("all"):catalog?categoryName(group):itemType(c),()->s.filter(q.search(),c,q.sort()))
                .variant(GHOST).size(Ui.Size.SMALL).selected(()->q.filter().equals(c)).build().flex(1,1);
            rail.add(u.row(preview(u,()->model,false,14,false),filter).gap(1).flex(0,0));
        }
        rail.add(u.divider(false)).add(u.heading(t("sort")));
        for(int j=0;j<labels.size();j++) {
            int index=j;
            rail.add(u.button(t(labels.get(index)),()->s.filter(q.search(),q.filter(),index))
                .variant(GHOST).selected(()->q.sort()==index).size(Ui.Size.SMALL).build().flex(0,0));
        }
        if(op==MARKET) rail.add(u.divider(false)).add(link(SHOPS));
        if(op==REQUESTS || op==OWN) rail.add(u.divider(false)).add(link(op==OWN?REQUESTS:OWN));
        return rail;
    }
    private void front(Node main) {
        Front front=page.detailAs(Front.class);
        Shop shop=front.featured();
        var daily=front.daily();
        Node pitch=u.column(u.heading(shop==null?t("spotlight"):t("by",t("spotlight"),t("creator",s.display(shop.owner())))),u.display(shop==null?title(MARKET):plain(shop.name()),1.85f),
            u.label(()->shop==null || shop.description().isBlank()?t("hint.MARKET"):plain(shop.description()),2,START,false),
            row(u,primary(u,shop==null?"MARKET":"SHOP",()->{if(shop==null)s.go(MARKET);else s.go(SHOP,shop.id());})))
            .gap(9).size(0,112).flex(1,1).align(CENTER,STRETCH);
        Node art=u.row().align(CENTER,CENTER).gap(4);
        var specs=front.previews().isEmpty() && shop!=null?List.of(shop.icon()):front.previews();
        for(int j=0;j<specs.size();j++) {
            var model=stack(specs.get(j));
            int side=j==specs.size()/2?66:42;
            art.add(preview(u,()->model,false,side,false));
        }
        if(shop==null) art.add(preview(u,net.minecraft.world.item.Items.CHEST::getDefaultInstance,false,56,false));
        Node hero=u.highlight(u.row(pitch,art).align(START,CENTER).percent(1,1)).size(0,144).flex(6,1);
        Node wallet=card(u,u.heading(t("balance")),
            titleRow(u,u.display(money(info.balance()),1.85f),
                u.button(t("claims",front.claims()),()->s.go(INBOX)).size(Ui.Size.SMALL).build()),u.divider(false),
            u.label(t("resetAt",date(daily.reset()))),titleRow(u,u.label(error(daily.status())),link(DAILY)))
            .padding(12).gap(8).size(0,144).flex(4,1);
        main.add(u.row(hero,wallet).percent(1,-1).gap(9));
        main.add(grid(u,5).add(shortcut(SYSTEM,net.minecraft.world.item.Items.EMERALD))
            .add(shortcut(BUYBACK,net.minecraft.world.item.Items.IRON_INGOT))
            .add(shortcut(MARKET,net.minecraft.world.item.Items.DIAMOND))
            .add(shortcut(REQUESTS,net.minecraft.world.item.Items.BOOK))
            .add(shortcut(INBOX,net.minecraft.world.item.Items.BUNDLE)));
        main.add(titleRow(u,u.display(t("arrivals"),1.3f),row(u,button(u,"refresh",()->s.load(s.route)),link(MARKET))));
        Node newest=grid(u,5);
        for(var x:page.rowsAs(Market.Card.class)) {
            var lot=x.listing();
            newest.add(card(u,picture(lot.item(),46,65),u.label(itemName(lot.item(),1)),
                titleRow(u,u.button(plain(x.shop().name()),()->s.go(SHOP,x.shop().id())).variant(GHOST)
                    .size(Ui.Size.SMALL).build(),u.heading(money(lot.price())))));
        }
        if(page.rows().isEmpty()) main.add(u.notice(false,t("empty"),t("hint.MARKET"),link(MINE)));
        else main.add(newest);
    }

    Node build(Node main) {
        Node rail=Set.of(SYSTEM,BUYBACK,MARKET,SHOP,OWN,REQUESTS).contains(op)?filters(op==SYSTEM || op==BUYBACK):null;
        Node grid=grid(u,op==HISTORY?1:op==NOTICES || op==SALES?2:3);
        switch(op) {
            case HOME -> { front(main); return null; }
            case SYSTEM, BUYBACK -> page.rowsAs(Catalog.View.class).forEach(v->grid.add(product(v)));
            case SHOPS -> page.rowsAs(Shop.class).forEach(x->grid.add(dock(u,card(u,picture(x.icon(),42,60),
                titleRow(u,u.label(plain(x.name())),s.identity(u,x.owner())),description(u,x.description())),
                actions(u,report(x.id(),false),primary(u,"SHOP",()->s.go(SHOP,x.id()))))));
            case SHOP, MARKET, MANAGE -> {
                if(op==SHOP) {
                    Shop shop=page.detailAs(Shop.class);
                    var picture=stack(shop.icon());
                    Node goods=u.row().align(CENTER,CENTER);
                    for(var item:page.rowsAs(Market.Card.class).stream().limit(3).toList()) {
                        var stack=stack(item.listing().item());
                        goods.add(preview(u,()->stack,false,goods.children().size()==1?50:34,false));
                    }
                    main.add(u.highlight(u.row(preview(u,()->picture,false,32,false),
                        u.column(u.display(plain(shop.name()),1.5f),u.label(t("creator",s.display(shop.owner()))),
                            copy(u,plain(shop.description()))).percent(.48,-1),goods,report(shop.id(),false))
                        .align(BETWEEN,CENTER).percent(1,-1)));
                }
                if(op==MANAGE) manage(main,page.detailAs(Summary.class));
                for(var x:page.rowsAs(Market.Card.class)) grid.add(lot(x));
            }
            case REQUESTS, OWN -> {
                main.add(row(u,primary(u,"REQUEST",()->offer(null)),u.label(t("maxRequests",info.requests()))));
                for(var x:page.rowsAs(Wanted.class)) grid.add(wanted(x));
            }
            case MINE -> {
                main.add(row(u,primary(u,"createShop",()->shop(null)),u.label(t("maxShops",info.shops()))));
                for(var x:page.rowsAs(Summary.class)) {
                    var shop=x.shop();
                    grid.add(dock(u,card(u,picture(shop.icon(),42,60),titleRow(u,u.display(plain(shop.name()),1.3f),badge(shop)),
                        description(u,shop.description()),fixed(u,t("lots",x.count(),info.perShop(),info.listings()),2)),
                        footer(u,u.space(0,0),primary(u,"MANAGE",()->s.go(MANAGE,shop.id())))));
                }
            }
            case SALES -> {
                for(var sale:page.rowsAs(Sale.class)) grid.add(card(u,tile(u,sale.item(),sale.quantity()),
                    copy(u,t("sale",money(sale.price()),money(sale.fees().gross()),money(sale.fees().buyerFee()),
                        money(sale.fees().sellerTax()),money(sale.fees().net()),s.display(sale.buyer()))),u.label(date(sale.time()))));
            }
            case DAILY -> { daily(main); return null; }
            case INBOX -> {
                if(!page.rows().isEmpty()) main.add(row(u,button(u,"claimAll",()->Sheet.confirm(s,CLAIM,"claimAll",t("emptyInbox"),Intent.NONE)),
                    copy(u,t("emptyInbox"))));
                for(var x:page.rowsAs(State.Claim.class)) grid.add(dock(u,card(u,tile(u,x.stack().spec(),x.stack().count()),
                    fixed(u,event(x.source()),1)),footer(u,u.label(date(x.time())),primary(u,"CLAIM",()->claim(x.id())))));
            }
            case NOTICES -> {
                main.add(button(u,"readAll",()->read(null)));
                for(var x:page.rowsAs(Notice.class)) {
                    Node c=card(u,u.heading(Text.key(notice(x.type()))),u.label(date(x.time())));
                    for(var param:x.params().entrySet()) if(!param.getKey().equals("id") || !page.names().getOrDefault(param.getValue(),"").isBlank())
                        c.add(u.label(t("pair",t("param."+param.getKey()),param.getKey().equals("cause")?event(param.getValue()):s.display(param.getValue()))));
                    grid.add(dock(u,c,footer(u,u.space(0,0),action("READ",!x.read(),t("readDone"),()->read(x.id())))));
                }
            }
            case HISTORY -> {
                for(var h:page.rowsAs(History.class)) {
                    var entry=h.entry();
                    grid.add(card(u,u.row(u.heading(event(h.type())).flex(1,1),u.label(plain(h.other())).flex(1,1),
                        u.label(t(entry.delta()>0?"credit":"debit",money(entry.delta()),money(entry.balance()))),
                        u.label(date(h.time()))).gap(14)).padding(10));
                }
            }
            case PLAYERS -> {
                for(var p:page.rowsAs(Person.class)) grid.add(card(u,footer(u,u.tip(u.label(plain(p.name())),()->plain(p.id().toString())),
                    action("PAY",info.balance()>=info.minTransfer(),error(FUNDS),()->pay(p)))));
            }
            default -> throw new IllegalStateException(op.name());
        }
        main.add(grid);
        return rail;
    }
    private Component event(String type) {
        String key="goshopping.ui.event."+type.replace(':','.');
        return net.minecraft.client.resources.language.I18n.exists(key)?Text.key(key):t("transaction");
    }
    private Node product(Catalog.View v) {
        boolean buy=op==SYSTEM;
        Definition d=v.definition();
        Items.Stack item=d.stacks().getFirst();
        long stock=v.stock()==null?Long.MAX_VALUE:v.stock();
        int max=(int)Math.min(Math.min(stock,v.remaining()),Math.min(info.units(),
            buy?64L*item.spec().max()/item.count():v.owned()/item.count()));
        if(buy) max=affordable(info,BUY,d.price(),max);
        final int limit=max;
        Code reason=stock==0?STOCK:v.remaining()==0?QUOTA:buy?(info.balance()<d.price()?FUNDS:FULL):
            v.owned()<item.count()?MISSING_ITEMS:CAP;
        Component title=itemName(item.spec(),item.count());
        if(!d.name().isBlank() && !Policy.fold(d.name()).equals(Policy.fold(itemName(item.spec(),1).getString()))
            && !Policy.fold(d.name()).equals(Policy.fold(title.getString()))) title=t("pair",plain(d.name()),title);
        Node c=card(u,picture(item.spec(),32,40),priceLine(title,d.price()),description(u,d.description()),
            fixed(u,buy?t("currentStock",unlimited(stock)):t("owned",v.owned()),1),
            fixed(u,d.limit()==0?t("noQuota"):t(buy?"buyQuota":"sellQuota",t(d.period().name()),v.remaining()),1)).gap(1);
        Node purchase=action(buy?"BUY":"SELL",v.available() && limit>0,error(reason),
            ()->trade(buy?BUY:SELL,d.id(),0,item.spec(),item.count(),d.price(),limit));
        return dock(u,c,footer(u,categoryLabel(u,s.category(d.category())),purchase));
    }

    private Node priceLine(Component name,long price) {
        return titleRow(u,u.label(()->name,1,START,true),u.heading(money(price))
            .limits(0,u.tokens().headingLine(),108,u.tokens().headingLine())).size(-1,u.tokens().headingLine());
    }
    private Component unlimited(long n) { return n==Long.MAX_VALUE?t("unlimited"):plain(Long.toString(n)); }

    private void trade(Op action,String id,long revision,Items.Spec spec,int units,long price,int max) {
        new Sheet(s,action,action.name()).show(false,f->{
            f.add(tile(f.ui(),spec,units));
            f.note(t("priceLine",money(price),max));
            var amount=f.integer("quantity",1,1,max);
            f.preview(()->{
                var cost=quote(info,action,price,(int)amount.getAsLong());
                return t("quote",money(cost.gross()),money(cost.buyerFee()),money(cost.sellerTax()),
                    money(action==SELL || action==FULFILL?cost.net():cost.debit()));
            });
            f.note(t("delivery"));
            return ()->new Intent(id,revision,(int)amount.getAsLong(),0,false,"","","");
        });
    }

    private Node lot(Market.Card row) {
        var x=row.listing();
        Node c=card(u).gap(op==MANAGE?3:2);
        if(op==MANAGE) c.add(row(u,u.badge(t(x.locked()?"locked":x.status()==Life.PENDING?"pending":
            x.listed()?"listed":"unlisted"),x.listed()?Ui.Tone.SUCCESS:Ui.Tone.INFO)));
        c.add(picture(x.item(),op==MANAGE?48:32,op==MANAGE?62:40))
            .add(priceLine(itemName(x.item(),1),x.price()));
        Component stock=t("remaining",x.quantity(),date(x.expires()));
        if(op==MANAGE) {
            boolean active=x.status()==Life.ACTIVE;
            boolean editable=active && !x.locked() && !row.shop().locked();
            Component reason=t(active?"locked":"returning");
            c.add(fixed(u,active?stock:t("returning"),2));
            return dock(u,c,u.column(
                actions(u,editButton(x,x.listed()?Market.Edit.UNLIST:Market.Edit.RELIST,editable,reason),
                    editButton(x,Market.Edit.PRICE,editable,reason)),
                actions(u,editButton(x,Market.Edit.QUANTITY,editable,reason),
                    editButton(x,Market.Edit.REMOVE,editable,reason))).gap(4));
        }
        c.add(u.button(t("by",plain(row.shop().name()),plain(row.seller())),()->s.go(SHOP,x.shop()))
            .variant(LINK).size(Ui.Size.SMALL).build()).add(fixed(u,stock,2));
        int max=affordable(info,PURCHASE,x.price(),Math.min(x.quantity(),info.quantity()));
        Component fee=row.preview()==null?error(Code.OVERFLOW):t("withFee",money(row.preview().debit()));
        c.add(fixed(u,fee,1));
        Node buy=action(row.own()?"yours":"PURCHASE",!row.own() && max>0,row.own()?error(SELF):error(FUNDS),
            ()->trade(PURCHASE,x.id().toString(),x.revision(),x.item(),1,x.price(),max));
        return dock(u,c,actions(u,report(x.id(),true),buy));
    }

    private Node editButton(Listing x,Market.Edit edit,boolean enabled,Component reason) {
        return u.button(t(edit.name()),()->edit(x,edit)).variant(edit==Market.Edit.REMOVE?DANGER:Ui.Variant.TONAL)
            .size(Ui.Size.SMALL).available(()->enabled,()->reason).build();
    }

    private Node report(UUID target,boolean listing) {
        return button(u,"REPORT",()->new Sheet(s,REPORT,"REPORT").show(false,f->{
            var category=f.select("category",info.reasons(),info.reasons().getFirst(),Storefront::reasonName);
            var note=f.field("comment","",info.comment());
            return ()->new Intent(target.toString(),0,0,0,listing,category.get(),note.get(),"");
        }));
    }

    private Node wanted(Wanted w) {
        var row=w.offer();
        var x=row.order();
        Node c=card(u,picture(x.item(),38,52),priceLine(itemName(x.item(),1),x.price()),
            fixed(u,t("netUnit",money(row.preview().net())),1),
            fixed(u,t("wanted",plain(row.requester()),x.quantity(),x.requested(),date(x.expires())),2));
        boolean active=x.expires()>info.now() && x.status()==Life.ACTIVE;
        Component status=active?(row.own()?t("yours"):t("owned",w.owned())):t(x.status()==Life.ACTIVE?"EXPIRED":x.status().name());
        int max=Math.min(info.quantity(),Math.min(w.owned(),x.quantity()));
        Node control=row.own()?action("CANCEL",active,status,()->
            Sheet.confirm(s,CANCEL,"CANCEL",t("refund",money(x.escrow())),target(x.id(),x.revision()))):
            action("FULFILL",active && max>0,active?error(MISSING_ITEMS):status,
                ()->trade(FULFILL,x.id().toString(),x.revision(),x.item(),1,x.price(),max));
        return dock(u,c,footer(u,u.label(status),control));
    }
    private void offer(Shop shop) {
        boolean list=shop!=null;
        new Sheet(s,list?LIST:REQUEST,list?"LIST":"REQUEST").show(false,f->{
            var picked=f.item(list,null);
            var n=f.integer("quantity",1,1,info.quantity());
            var price=f.integer("price",info.min(),info.min(),info.max());
            int seconds=list?info.listingSeconds():info.requestSeconds();
            f.note(seconds==0?t("forever"):t("expiry",seconds));
            f.preview(()->list?t("listCost",n.getAsLong(),money(info.fee())):
                t("escrow",money(Math.multiplyExact(n.getAsLong(),price.getAsLong()))));
            return ()->{
                var item=picked.get();
                int quantity=(int)n.getAsLong();
                Rules.check(quantity<=64*item.stack().getMaxStackSize(),AMOUNT);
                Rules.check(!list || quantity<=item.available(),MISSING_ITEMS);
                long total=Math.multiplyExact(quantity,price.getAsLong());
                Rules.check((list?info.fee():total)<=info.balance(),FUNDS);
                return new Intent(list?shop.id().toString():"",list?shop.revision():0,quantity,price.getAsLong(),false,item.key(),"","");
            };
        });
    }

    private Node badge(Shop shop) {
        return u.badge(t(shop.locked()?"locked":shop.open()?"open":"closed"),shop.open()?Ui.Tone.SUCCESS:Ui.Tone.WARNING);
    }
    private void manage(Node main,Summary summary) {
        var shop=summary.shop();
        var icon=stack(shop.icon());
        Node bar=row(u,icon(u,()->icon,false),u.heading(plain(shop.name())),badge(shop),
            u.label(t("lots",summary.count(),info.perShop(),info.listings())));
        if(!shop.locked()) {
            bar.add(button(u,"edit",()->shop(shop))).add(primary(u,"LIST",()->offer(shop)));
            String toggle=shop.open()?"pause":"resume";
            bar.add(button(u,toggle,()->Sheet.confirm(s,VISIBILITY,toggle,plain(shop.name()),
                new Intent(shop.id().toString(),shop.revision(),0,0,!shop.open(),"","",""))));
            bar.add(action("DELETE_SHOP",summary.count()==0,t("deleteRule"),()->Sheet.confirm(s,DELETE_SHOP,"DELETE_SHOP",
                t("deleteRule"),target(shop.id(),shop.revision()))));
        }
        var tabs=new Value<>(q.filter().isEmpty()?0:q.filter().equals("true")?1:2);
        Node group=new Controls(u).group(Controls.Group.TABS,List.of("all","listed","unlisted").stream()
            .map(k->new Ui.Option(t(k))).toList(),tabs,false);
        tabs.watch(u.life(),v->s.filter(q.search(),List.of("","true","false").get(v),q.sort()));
        var sort=new Value<>(q.sort());
        Node menu=new Controls(u).select(t("sort"),List.of("newest","low","high").stream()
            .map(x->new Ui.Option(t(x))).toList(),sort).size(140,-1);
        sort.watch(u.life(),v->s.filter(q.search(),q.filter(),v));
        main.add(bar).add(titleRow(u,group,row(u,button(u,"SALES",()->s.go(SALES,shop.id())),menu))).add(copy(u,t("retained")));
    }
    private void shop(Shop old) {
        new Sheet(s,SAVE_SHOP,old==null?"createShop":"edit").show(false,f->{
            var name=f.field("name",old==null?"":old.name(),info.name());
            var description=f.field("description",old==null?"":old.description(),info.description());
            var icon=f.item(false,old==null?null:new Sheet.Pick("#",stack(old.icon())));
            var open=f.toggle("open",old==null || old.open());
            return ()->new Intent(old==null?"":old.id().toString(),old==null?0:old.revision(),
                0,0,open.get(),icon.get().key(),name.get(),description.get());
        });
    }
    private void edit(Listing x,Market.Edit action) {
        new Sheet(s,EDIT,action.name()).show(action==Market.Edit.REMOVE,f->{
            f.add(tile(f.ui(),x.item(),x.quantity()));
            LongSupplier amount=switch(action) {
                case PRICE -> f.integer("price",x.price(),info.min(),info.max());
                case QUANTITY -> f.integer("quantity",x.quantity(),1,Math.min(info.quantity(),64*x.item().max()));
                default -> ()->0;
            };
            if(action==Market.Edit.QUANTITY) f.preview(()->t("difference",amount.getAsLong()-x.quantity()));
            else f.note(t(action==Market.Edit.REMOVE?"return":action==Market.Edit.PRICE?"priceChange":"retained"));
            return ()->new Intent(x.id().toString(),x.revision(),0,amount.getAsLong(),false,action.name(),"","");
        });
    }

    private void daily(Node main) {
        var d=page.detailAs(CheckIn.View.class);
        var elig=d.eligibility();
        var month=YearMonth.from(LocalDate.ofEpochDay(d.day())).plusMonths(q.page());
        var days=page.rowsAs(CalendarDay.class);
        Node reward=card(u,titleRow(u,u.heading(t(d.claimed()?"tomorrowReward":"rewardTitle")),
            u.badge(t(d.claimed()?"today":"unmarked"),Ui.Tone.INFO))).padding(11).align(BETWEEN,STRETCH).flex(1,0);
        if(d.next()!=null) {
            var rewardItems=d.next().stacks();
            reward.add(u.row(preview(u,net.minecraft.world.item.Items.GOLD_INGOT::getDefaultInstance,false,32,true),
                u.column(u.label(t("rewardPosition",d.position())),u.display(money(d.next().price()),1.45f)).flex(1,1))
                .align(START,CENTER).gap(9));
            if(!rewardItems.isEmpty()) {
                Node items=grid(u,2);
                for(var item:rewardItems) {
                    var model=stack(item.spec());
                    items.add(u.row(icon(u,()->model,false),u.label(()->itemName(item.spec(),item.count()),1,START,true)
                        .size(0,16).flex(1,1)));
                }
                reward.add(items);
            }
            reward.add(categoryLabel(u,s.category(d.next().category())));
        } else reward.add(copy(u,error(SCHEDULE)));
        Component status=error(d.status());
        Node detail=card(u,titleRow(u,u.heading(status),u.badge(t("streakCount",d.streak()),Ui.Tone.INFO)),
            titleRow(u,u.label(t("serverZone")),u.label(plain(d.zone()))),
            titleRow(u,u.label(t("nextReset")),u.label(plain(java.time.format.DateTimeFormatter
                .ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(Text.locale()).withZone(ZoneId.of(d.zone()))
                .format(Instant.ofEpochMilli(d.reset()))))),
            u.divider(false),copy(u,t("eligibility",elig.ageLeft(),elig.playLeft(),t(elig.trusted()?"yes":"no"))),
            u.progress(()->elig.eligible()?1:0,()->t(elig.eligible()?"qualified":"waiting")),
            action("CHECK_IN",d.status()==OK,status,()->Sheet.confirm(s,CHECK_IN,"CHECK_IN",
                t("nextReward",d.position(),money(d.next().price())),target("",d.day()))))
            .gap(6).padding(11).align(BETWEEN,STRETCH).flex(2,0);
        main.flex(1,0);
        main.add(u.row(u.column(reward,detail).percent(.39,-1).gap(7).flex(0,0),
            calendar(month,d.day(),days).size(0,-1).flex(1,1))
            .gap(8).align(START,STRETCH).percent(1,-1).flex(1,0));
    }

    // Only actual weeks participate in the flex column. Each is an ordinary row of Fenestra actions.
    private Node calendar(YearMonth month,long today,List<CalendarDay> days) {
        var locale=Text.locale();
        var caption=plain(month.format(java.time.format.DateTimeFormatter.ofPattern(
            locale.getLanguage().equals("zh")?"yyyy年M月":"MMMM yyyy",locale)));
        Node weekdays=u.row().gap(4);
        for(var day:DayOfWeek.values()) weekdays.add(u.label(()->plain(day.getDisplayName(
            java.time.format.TextStyle.SHORT,locale)),1,CENTER,false).size(0,16).flex(1,1));
        Node box=card(u,u.row(u.iconButton("left",t("prev"),()->month(-1)),
            u.label(()->caption,1,CENTER,false).flex(1,1),u.iconButton("right",t("next"),()->month(1))),
            weekdays).padding(11).gap(5);
        int first=month.atDay(1).getDayOfWeek().getValue()-1;
        List<Node> cells=new ArrayList<>();
        for(int start=-first;start<days.size();start+=7) {
            Node week=u.row().align(START,STRETCH).gap(4).flex(1,0);
            for(int i=start;i<start+7;i++) {
                if(i<0 || i>=days.size()) { week.add(u.space(0,0).flex(1,1)); continue; }
                var day=days.get(i);
                boolean claimed=!day.reward().isEmpty(), current=day.day()==today;
                Component description=t("day",LocalDate.ofEpochDay(day.day()).toString(),t(claimed?"marked":"unmarked"));
                Node cell=u.button(plain(Integer.toString(i+1)),()->s.toast(Ui.Tone.INFO,description))
                    .variant(current?PRIMARY:TONAL).icons(claimed?"check":"","").tab(()->claimed && !current)
                    .build().limits(0,28,Node.LIMIT,Node.LIMIT).size(0,-1).flex(1,1);
                u.name(cell,()->description);
                week.add(cell);
                cells.add(cell);
            }
            box.add(week);
        }
        box.on((node,event,scene)->{
            if(event.kind()!=com.fenestra.ui.api.engine.Input.Kind.KEY) return false;
            int index=cells.indexOf(scene.focus());
            int step=switch(event.code()) { case 263->-1; case 262->1; case 265->-7; case 264->7; default->0; };
            int next=index+step;
            return index>=0 && step!=0 && next>=0 && next<cells.size() && scene.focus(cells.get(next));
        });
        return box;
    }
    private void month(int step) {
        int index=q.page()+step;
        if(index>=-24 && index<=1) s.load(s.route.page(index));
        else s.toast(Ui.Tone.WARNING,error(RANGE));
    }
    private void read(UUID id) { Sheet.confirm(s,READ,"READ",t("mark"),target(id,0)); }
    private void claim(UUID id) { Sheet.confirm(s,CLAIM,"CLAIM",t("delivery"),target(id,0)); }
    private void pay(Person person) {
        new Sheet(s,PAY,"PAY").show(false,f->{
            f.note(t("recipient",plain(person.name())));
            var amount=f.integer("amount",info.minTransfer(),info.minTransfer(),Math.min(info.balance(),info.maxTransfer()));
            f.preview(()->t("send",money(amount.getAsLong()),plain(person.name())));
            return ()->new Intent(person.id().toString(),0,0,amount.getAsLong(),false,"","","");
        });
    }
}
