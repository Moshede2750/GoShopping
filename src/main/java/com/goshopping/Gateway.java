package com.goshopping;

import com.google.gson.JsonElement;
import com.goshopping.api.Economy.*;
import java.util.*;
import java.time.*;
import java.util.stream.Stream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import static com.goshopping.GameData.*;
import static com.goshopping.Protocol.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.Rules.*;

/** Per-world dispatcher. Tickets fence late packets even after service receipt eviction. */
final class Gateway {
    private static final class Session {
        UUID ticket=UUID.randomUUID();
        Request last;
        Receipt receipt;
        boolean admin;
    }
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Gameplay game;
    private final Engine e;
    private final GameData data;
    private long settings, catalog;

    Gateway(Gameplay game) {
        this.game=game;
        e=game.e;
        data=game.g;
        changed();
    }

    boolean changed() {
        boolean dirty=settings!=e.state.revision || catalog!=data.revision;
        settings=e.state.revision;
        catalog=data.revision;
        return dirty;
    }

    void logout(UUID id) { sessions.remove(id); }

    Op permissionChange(UUID id,boolean allowed) {
        Session session=sessions.get(id);
        if(session==null || session.admin==allowed) return null;
        session.admin=allowed;
        return allowed?Op.INVALIDATE:Op.REVOKED;
    }

    Response handle(Request r,UUID player,Admin admin) {
        e.thread();
        try {
            e.throttle("ui/"+player+"/"+r.op().write);
            check(r.version()==VERSION && !r.id().equals(ZERO),INVALID);
            if (r.op().admin) e.require(admin);
            check(e.exists(player) && game.items.storage.online(player),OFFLINE);
            Query q=r.query();
            check(q.page()>=-24 && q.page()<=100000 && q.sort()>=0 && q.sort()<=2,RANGE);
            check(r.op()==Op.DAILY ? q.page()<=1 : q.page()>=0,RANGE);
            check(q.search().length()<=128 && q.filter().length()<=48,LONG_TEXT);
            var i=r.intent();
            check(i.target().length()<=96 && i.action().length()<=160 && i.text().length()<=512 && i.value().length()<=8192,LONG_TEXT);
            check(r.settings()>=0 && r.catalog()>=0,RANGE);
            check(i.quantity()>=0 && i.quantity()<=6336 && i.amount()>=0 && i.revision()>=0,RANGE);
            Session s=sessions.computeIfAbsent(player,k -> new Session());
            var call=new Call(r,player,admin,s);
            if (r.op().write) {
                if (s.last!=null && s.last.id().equals(r.id())) {
                    check(s.last.equals(r),CONFLICT);
                } else {
                    check(s.ticket.equals(r.ticket()) && e.state.revision==r.settings(),CONFLICT);
                    check(!e.state.committed.contains(r.id()),CONFLICT);
                    long before=e.balance(player).orElseThrow();
                    Result result=call.mutate();
                    check(result.ok(),result.code());
                    s.last=r;
                    s.ticket=UUID.randomUUID();
                    s.receipt=new Receipt(e.balance(player).orElseThrow()-before,result.count(),
                        result.transaction()==null ? Map.of() : result.transaction().metadata());
                }
                call.detail=s.receipt;
            } else call.read();
            return Response.result(r,OK,call.page());
        } catch (Failure ex) { return Response.result(r,ex.code,null); }
        catch (ArithmeticException ex) { return Response.result(r,OVERFLOW,null); }
        catch (IllegalArgumentException | IndexOutOfBoundsException | NullPointerException ex) {
            return Response.result(r,INVALID,null);
        } catch (RuntimeException ex) {
            Engine.LOG.error("UI request failed for {}",r.op(),ex);
            return Response.result(r,UNAVAILABLE,null);
        }
    }

    static String source(int slot,Items.Spec spec) {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(spec.encoded().getBytes(StandardCharsets.UTF_8));
            return "@"+slot+"/"+HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    private final class Call {
        final Request r;
        final UUID me,id;
        final Admin a;
        final Session session;
        final Query q;
        final Intent i;
        final int offset,limit;
        final Market market=game.market;
        final Operations ops=game.ops;
        final Items.Storage storage=game.items.storage;
        Object detail;
        List<?> rows=List.of();
        List<String> categories=List.of();
        List<Category> registry=List.of();

        Call(Request r,UUID me,Admin a,Session session) {
            this.r=r; this.me=me; this.a=a; this.session=session;
            id=r.id(); i=r.intent(); q=r.query(); limit=r.op()==Op.REWARDS && Categories.bytes(data.categories)>100000?2:r.op().pageSize();
            offset=Math.multiplyExact(limit,q.page());
        }

        int total;
        final Map<String,String> names=new HashMap<>();
        void identify(Object key) {
            if(key==null) return;
            String raw=key.toString();
            if(data.categories.containsKey(raw)) {
                names.put(raw,data.categories.get(raw).en());
                return;
            }
            Definition d=data.definitions.get(raw);
            if(d!=null) {
                String title=d.name();
                if(title.isBlank() && !d.stacks().isEmpty()) title=storage.label(d.stacks().getFirst().spec()).replaceFirst("^\\S+ ","");
                names.put(raw,title);
                return;
            }
            UUID uuid;
            try { uuid=UUID.fromString(raw); } catch(IllegalArgumentException ex) { return; }
            String title=name(uuid);
            if(data.shops.containsKey(uuid)) title=data.shops.get(uuid).name();
            if(data.listings.containsKey(uuid)) title=data.listings.get(uuid).label().replaceFirst("^\\S+ ","");
            if(data.orders.containsKey(uuid)) title=data.orders.get(uuid).label().replaceFirst("^\\S+ ","");
            if(data.reports.containsKey(uuid)) title=data.reports.get(uuid).snapshot().split(" / ",2)[0];
            names.put(raw,title);
        }
        void describe(Object row) {
            switch(row) {
                case Shop x -> { identify(x.owner()); identify(x.id()); }
                case Listing x -> { identify(x.seller()); identify(x.id()); identify(x.shop()); }
                case Sale x -> identify(x.buyer());
                case Hold x -> identify(x.owner());
                case State.Audit x -> {
                    identify(x.actor()); identify(x.target());
                    if(x.target().equals("trusted")) {
                        for(String csv:List.of(x.before(),x.after()))
                            for(String who:csv.split(",")) identify(who);
                    }
                }
                case Setting x -> {
                    if(x.key().equals("trusted"))
                        for(String who:Policy.csv(x.value(),128)) identify(who);
                }
                case ReviewRow x -> { identify(x.report().reviewer()); identify(x.report().target()); identify(x.report().id()); }
                case String x -> { if(r.op()==Op.TRUSTED) identify(x); }
                case Notice x -> identify(x.params().get("id"));
                default -> { }
            }
        }

        Page page() {
            var c=e.settings.current();
            var p=c.policy();
            session.admin=a.allowed().getAsBoolean();
            var info=new ServerEconomyInfo(c.currency(),c.timezone(),e.clock.millis(),e.state.revision,data.revision,
                e.state.sequence,session.ticket,session.admin,e.balance(me).orElseThrow(),game.unread(me),
                c.minTransfer(),c.maxTransfer(),c.maxBalance(),p.buyerBps(),p.marketBps(),p.requestBps(),p.listingFee(),
                p.minPrice(),p.maxPrice(),p.shops(),p.listings(),p.perShop(),p.requests(),p.maxQuantity(),p.tradeUnits(),
                p.listingSeconds(),p.requestSeconds(),p.checkIn(),p.nameLength(),p.descriptionLength(),p.commentLength(),
                Policy.csv(p.categories(),16));
            List<JsonElement> values=rows.stream().limit(limit).map(JSON::toJsonTree).toList();
            rows.stream().limit(limit).forEach(this::describe);
            if(detail instanceof Shop shop) describe(shop);
            if(detail instanceof Front front && front.featured()!=null) describe(front.featured());
            int pages=Math.max(1,(total+limit-1)/limit);
            return new Page(info,detail==null?null:JSON.toJsonTree(detail),values,q.page()+1<pages && total>0,categories,pages,names,registry);
        }

        String name(UUID who) {
            var account=e.state.accounts.get(who);
            return account==null?"":account.name();
        }
        String subject(String key) {
            try {
                UUID id=UUID.fromString(key);
                if(data.shops.containsKey(id)) return data.shops.get(id).name();
                if(data.listings.containsKey(id)) return data.listings.get(id).label();
                return name(id);
            } catch(IllegalArgumentException ex) { return ""; }
        }
        Summary summary(Shop shop) {
            return new Summary(shop,name(shop.owner()),data.listings.values().stream()
                .filter(x -> x.shop().equals(shop.id()) && x.quantity()>0).count());
        }
        <T> List<T> slice(Stream<T> source) {
            List<T> selected=new ArrayList<>(limit);
            source.forEachOrdered(item->{
                if(total++>=offset && selected.size()<limit) selected.add(item);
            });
            return selected;
        }

        void read() {
            String search=q.search(), filter=q.filter();
            String term=Gameplay.search(search);
            Market.Sort sort=Market.Sort.values()[q.sort()];
            switch (r.op()) {
                case HOME -> {
                    var latest=market.listings(me,null,false,"",Market.Sort.NEWEST,0,5);
                    Shop feature=latest.isEmpty()?market.shops(me,false,"",0,1).stream().findFirst().orElse(null):latest.getFirst().shop();
                    var previews=feature==null?List.<Items.Spec>of():market.listings(me,feature.id(),false,"",Market.Sort.NEWEST,0,3)
                        .stream().map(x->x.listing().item()).toList();
                    detail=new Front(game.checkIn.view(me),feature,previews,game.items.inbox(me).size());
                    rows=latest;
                }
                case CATEGORIES -> {
                    var counts=new HashMap<String,Integer>();
                    data.definitions.values().forEach(d->counts.merge(d.category(),1,Integer::sum));
                    rows=slice(game.catalog.ordered().stream().filter(c->Gameplay.matches(term,c.en(),c.zh(),c.id())))
                        .stream().map(c->new CategoryRow(c,counts.getOrDefault(c.id(),0))).toList();
                }
                case SYSTEM, BUYBACK, OFFERS, RECYCLING, REWARDS -> {
                    Kind kind=switch (r.op()) {
                        case SYSTEM, OFFERS -> Kind.SYSTEM;
                        case BUYBACK, RECYCLING -> Kind.BUYBACK;
                        default -> Kind.REWARD;
                    };
                    if (r.op().admin) {
                        registry=game.catalog.ordered();
                        rows=slice(game.catalog.sorted(kind,search,"",Catalog.Sort.ORDER,true)).stream()
                            .map(d->game.catalog.view(null,d)).toList();
                        if (kind==Kind.REWARD) detail=game.catalog.cycle().size();
                    } else {
                        Set<String> used=new HashSet<>();
                        data.definitions.values().stream().filter(d->d.kind()==kind && d.enabled())
                            .forEach(d->used.add(d.category()));
                        registry=game.catalog.ordered().stream().filter(c->used.contains(c.id())).toList();
                        categories=registry.stream().filter(Category::enabled).map(Category::id).toList();
                        String selected=Categories.alias(data.categories,filter);
                        // An invalidated category sends back the current choices but no unrelated offers.
                        if(!filter.isEmpty() && !categories.contains(selected)) break;
                        rows=slice(game.catalog.sorted(kind,search,selected,Catalog.Sort.values()[q.sort()],false)).stream()
                            .map(d->game.catalog.view(me,d)).toList();
                    }
                }
                case MARKET, SHOP, MANAGE -> {
                    boolean mine=r.op()==Op.MANAGE;
                    UUID shop=r.op()==Op.MARKET?null:i.uuid();
                    if (mine) {
                        Shop x=market.shop(shop);
                        check(x.owner().equals(me),FORBIDDEN);
                        detail=summary(x);
                    } else if (shop!=null) detail=market.publicView(shop);
                    if (!mine) categories=List.of("food","blocks","gear","other");
                    check(filter.isEmpty() || (mine?List.of("true","false"):categories).contains(filter),INVALID);
                    Boolean listed=mine && !filter.isEmpty()?Boolean.valueOf(filter):null;
                    rows=slice(market.listingsStream(me,shop,mine,search,sort,listed,mine?"":filter)).stream()
                        .map(x->market.present(x,me)).toList();
                }
                case SHOPS -> rows=slice(market.shopsStream(me,false,search));
                case MINE -> rows=slice(market.shopsStream(me,true,search)).stream().map(this::summary).toList();
                case SALES -> rows=slice(market.salesStream(me,i.optional()));
                case REQUESTS, OWN -> {
                    categories=List.of("food","blocks","gear","other");
                    check(filter.isEmpty() || categories.contains(filter),INVALID);
                    rows=slice(market.ordersStream(me,r.op()==Op.OWN,search,sort)
                        .filter(x->filter.isEmpty() || storage.category(x.label()).equals(filter))).stream()
                        .map(x->new Wanted(market.present(x,me),game.items.count(me,x.item()))).toList();
                }
                case DAILY -> {
                    var view=game.checkIn.view(me);
                    detail=view;
                    if(view.next()!=null) registry=List.of(data.categories.get(view.next().category()));
                    var month=YearMonth.from(LocalDate.ofEpochDay(view.day())).plusMonths(q.page());
                    rows=game.checkIn.calendar(me,month).stream().map(d ->
                        new CalendarDay(d.day(),d.claim()==null?"":d.claim().reward())).toList();
                }
                case INBOX -> rows=slice(game.items.inbox(me).stream());
                case HISTORY -> rows=slice(e.state.ledger.reversed().stream().flatMap(t -> t.entries().stream()
                    .filter(x -> me.equals(x.player()) && x.delta()!=0).map(x -> new History(t.type(),t.time(),x,name(x.counterparty())))));
                case NOTICES -> rows=slice(data.notices.getOrDefault(me,List.of()).reversed().stream());
                case PLAYERS -> rows=slice(e.state.accounts.keySet().stream().filter(x -> !x.equals(me)
                    && Gameplay.matches(term,x,name(x)) && storage.online(x)).map(x -> new Person(x,name(x))));
                case INVENTORY -> {
                    var slots=storage.read(me);
                    List<Slot> inventory=new ArrayList<>();
                    for(int j=0;j<slots.length;j++) if(slots[j]!=null)
                        inventory.add(new Slot(source(j,slots[j].spec()),slots[j]));
                    rows=inventory;
                }
                case OVERVIEW -> detail=ops.overview(a);
                case REPORTS -> rows=slice(ops.reportsStream(a,filter.isEmpty()?null:Review.valueOf(filter),search))
                    .stream().map(x -> new ReviewRow(x,name(x.owner()),name(x.reporter()))).toList();
                case STORES -> rows=slice(ops.shopsStream(a,search));
                case LOTS -> rows=slice(ops.listingsStream(a,search));
                case HOLDS -> rows=slice(e.state.holds.values().stream()
                    .filter(h -> Gameplay.matches(term,h.key(),h.owner(),name(h.owner()),h.purpose(),h.status())));
                case AUDIT -> rows=slice(e.state.audit.reversed().stream()
                    .filter(x -> Gameplay.matches(term,x.actor(),x.action(),x.target(),subject(x.actor()),subject(x.target()))));
                case SETTINGS -> {
                    var defaults=SettingsService.values(SettingsService.Settings.defaults());
                    rows=slice(e.settings.keys().stream().filter(k -> Gameplay.matches(term,k)
                        && (filter.isEmpty() || Presentation.group(k).equals(filter)))
                        .sorted(Comparator.comparingInt((String k)->Presentation.GROUPS.indexOf(Presentation.group(k)))
                            .thenComparing(Comparator.naturalOrder()))
                        .map(k -> new Setting(k,e.settings.get(a,k),defaults.get(k).getAsString())));
                }
                case TRUSTED, BLOCKED -> rows=slice(Policy.csv(e.settings.get(a,r.op()==Op.TRUSTED?"trusted":"blocked"),128)
                    .stream().filter(x -> Gameplay.matches(term,x,r.op()==Op.TRUSTED?subject(x):"")));
                case VALIDATE -> e.settings.validate(a,r.settings(),i.target(),setting());
                default -> throw new Failure(INVALID);
            }
        }

        Items.Spec resolve(String key) {
            check(key!=null && key.length()<=160,ITEM);
            if (key.startsWith("@")) {
                var slots=storage.read(me);
                for (int j=0;j<slots.length;j++)
                    if (slots[j]!=null && source(j,slots[j].spec()).equals(key)) return slots[j].spec();
                throw new Failure(MISSING_ITEMS);
            }
            Catalog.identifier(key);
            return storage.resolve(key);
        }

        Result category() {
            check(data.revision==r.catalog(),CONFLICT);
            var action=Catalog.Operation.valueOf(i.action());
            var old=data.categories.get(i.target());
            String key=action==Catalog.Operation.CREATE?"goshopping:"+id:i.target();
            Items.Spec icon=null;
            if(action==Catalog.Operation.UPDATE || action==Catalog.Operation.CREATE) {
                check(i.value().length()<=512,CONTENT);
                String[] names=ContentFile.parse(i.value(),String[].class);
                check(names.length==2,CONTENT);
                icon=i.text().equals("#") && old!=null && action==Catalog.Operation.UPDATE?old.icon():resolve(i.text());
                return game.catalog.category(a,id,r.catalog(),action,key,names[0],names[1],icon,i.flag());
            }
            return game.catalog.category(a,id,r.catalog(),action,key,"","",null,false);
        }

        Result catalog() {
            check(data.revision==r.catalog(),CONFLICT);
            if(i.action().equals("up") || i.action().equals("down"))
                return game.catalog.move(a,id,r.catalog(),i.target(),i.action().equals("up")?-1:1);
            Catalog.Edit action=Catalog.Edit.valueOf(i.action());
            String target=i.target();
            if(action==Catalog.Edit.DUPLICATE && i.value().isBlank()) {
                var d=game.catalog.get(a,target).definition();
                target="goshopping:"+id;
                return game.catalog.edit(a,id,r.catalog(),Catalog.Edit.CREATE,target,
                    JSON.toJson(d.copy(target,false,game.catalog.nextOrder(d.kind()))));
            }
            String arg=i.value();
            if(action==Catalog.Edit.CREATE || action==Catalog.Edit.UPDATE) {
                Draft d=ContentFile.parse(arg,Draft.class);
                check(d.stacks().size()<=16 && d.id().equals(i.target()),CONTENT);
                // The original v1 client sent the short keys of the six defaults.
                check(data.categories.containsKey(d.category()) ||
                    Categories.seed().containsKey("goshopping:"+d.category()) &&
                    data.categories.containsKey("goshopping:"+d.category()),CONTENT);
                var stacks=new ArrayList<Items.Stack>();
                for (Selection sel:d.stacks()) {
                    String key=sel.source();
                    Items.Spec spec;
                    if(key.startsWith("#")) {
                        check(action==Catalog.Edit.UPDATE,ITEM);
                        spec=game.catalog.get(a,d.id()).definition().stacks().get(Integer.parseInt(key.substring(1))).spec();
                    } else spec=resolve(key);
                    stacks.add(new Items.Stack(spec,sel.count()));
                }
                if(action==Catalog.Edit.CREATE && target.isBlank()) target="goshopping:"+id;
                int order=action==Catalog.Edit.CREATE?game.catalog.nextOrder(d.kind()):game.catalog.get(a,target).definition().order();
                arg=JSON.toJson(new Definition(target,d.kind(),d.name(),d.description(),d.category(),order,
                    d.enabled(),d.price(),d.limit(),d.period(),stacks));
            }
            return game.catalog.edit(a,id,r.catalog(),action,target,arg);
        }

        String setting() {
            if(i.action().equals("players")) {
                check(i.target().equals("trusted"),SETTING);
                List<String> known=Policy.csv(game.policy().trusted(),128);
                var ids=new ArrayList<String>();
                for(String part:Policy.csv(i.value(),128)) {
                    if(part.matches("#[0-9]{1,3}")) ids.add(known.get(Integer.parseInt(part.substring(1))));
                    else if(part.length()==36) ids.add(UUID.fromString(part).toString());
                    else {
                        var matches=e.state.accounts.entrySet().stream().filter(x->x.getValue().name().equalsIgnoreCase(part))
                            .limit(2).toList();
                        check(matches.size()==1,NOT_FOUND);
                        ids.add(matches.getFirst().getKey().toString());
                    }
                }
                return String.join(",",ids);
            }
            if (!i.action().equals("member")) return i.value();
            check(i.target().equals("blocked") && !i.value().contains(","),SETTING);
            text(i.value(),48);
            var list=new LinkedHashSet<>(Policy.csv(game.policy().blocked(),64));
            check(i.flag()?list.add(i.value()):list.remove(i.value()),i.flag()?DUPLICATE:NOT_FOUND);
            return String.join(",",list);
        }

        Result mutate() {
            long rev=i.revision(), amount=i.amount();
            int n=i.quantity();
            String key=i.target(), action=i.action();
            return switch (r.op()) {
                case BUY, SELL -> game.catalog.trade(id,me,r.op()==Op.BUY?Kind.SYSTEM:Kind.BUYBACK,key,n,r.catalog());
                case PURCHASE -> market.buy(id,me,i.uuid(),rev,n);
                case SAVE_SHOP -> {
                    Items.Spec icon;
                    if(action.equals("#")) {
                        Shop shop=market.shop(i.uuid());
                        check(me.equals(shop.owner()),FORBIDDEN);
                        icon=shop.icon();
                    } else icon=resolve(action);
                    yield market.saveShop(id,me,i.optional(),rev,i.text(),i.value(),icon,i.flag());
                }
                case VISIBILITY -> market.visibility(id,me,i.uuid(),rev,i.flag());
                case DELETE_SHOP -> market.deleteShop(id,me,i.uuid(),rev);
                case LIST -> {
                    check(action.startsWith("@") && market.shop(i.uuid()).revision()==rev,CONFLICT);
                    yield market.list(id,me,i.uuid(),resolve(action),n,amount);
                }
                case EDIT -> market.edit(id,me,i.uuid(),rev,Market.Edit.valueOf(action),amount);
                case REQUEST -> market.request(id,me,resolve(action),n,amount);
                case CANCEL -> market.cancel(id,me,i.uuid(),rev);
                case FULFILL -> market.fulfill(id,me,i.uuid(),rev,n);
                case CHECK_IN -> {
                    check(r.catalog()==data.revision && rev==game.checkIn.view(me).day(),CONFLICT);
                    yield game.checkIn.claim(id,me);
                }
                case CLAIM -> game.items.claim(id,me,i.optional());
                case READ -> game.read(id,me,i.optional());
                case PAY -> {
                    check(storage.online(i.uuid()),OFFLINE);
                    yield e.transfer(id,me,i.uuid(),amount,"goshopping:pay",Map.of());
                }
                case REPORT -> game.ops.report(id,me,i.flag(),i.uuid(),action,i.text());
                case CATALOG -> catalog();
                case CATEGORY -> category();
                case SET -> e.settings.set(a,id,r.settings(),key,setting());
                case TRUST -> e.settings.trust(a,id,r.settings(),i.uuid(),i.flag());
                case MODERATE -> ops.moderate(a,id,Operations.Action.valueOf(action),i.uuid(),rev,i.text());
                case REVIEW -> ops.review(a,id,i.uuid(),rev,Review.valueOf(action),i.text());
                case RELEASE -> {
                    Key hold=new Key(action,i.uuid());
                    check(e.find(hold).orElseThrow(() -> new Failure(NOT_FOUND)).lastRequest().toString().equals(i.text()),CONFLICT);
                    yield e.recover(a,id,hold);
                }
                case EXCHANGE -> switch(action) {
                    case "settings.export" -> e.settings.exportFile(a,id);
                    case "settings.import" -> e.settings.importFile(a,id);
                    case "catalog.export" -> game.catalog.exportFile(a,id);
                    case "catalog.import" -> game.catalog.importFile(a,id,r.catalog(),i.flag(),true);
                    default -> throw new Failure(INVALID);
                };
                default -> throw new Failure(INVALID);
            };
        }
    }
}
