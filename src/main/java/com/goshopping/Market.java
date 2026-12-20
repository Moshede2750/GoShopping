package com.goshopping;

import java.math.BigInteger;
import java.util.*;
import com.goshopping.Items.Spec;
import com.goshopping.api.Economy.Result;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static java.lang.Math.*;

final class Market {
    enum Sort { NEWEST, LOW, HIGH }
    enum Edit { PRICE, QUANTITY, UNLIST, RELIST, REMOVE }
    record Card(Listing listing, Shop shop, String seller, Fees preview, boolean own) {}
    record Wanted(Order order, String requester, Fees preview, boolean own) {}
    record Summary(long inEscrow, long sold, BigInteger gross, BigInteger net) {}
    private record Due(long time, UUID id, boolean order) {}
    private final NavigableSet<Due> due = new TreeSet<>(Comparator.comparingLong(Due::time)
        .thenComparing(Due::id).thenComparing(Due::order));
    private final Map<UUID,Set<UUID>> pending = new HashMap<>();
    private final Deque<UUID> closedListings = new ArrayDeque<>(), closedOrders = new ArrayDeque<>();
    private final Gameplay game;
    private final Engine e;
    private final GameData g;

    Market(Gameplay game) {
        this.game = game;
        e = game.e;
        g = game.g;
        g.listings.values().forEach(x -> index(x,0));
        g.orders.values().forEach(this::index);
    }

    private Policy rules() { return game.policy(); }
    private long expiry(long now, int seconds) { return seconds == 0 ? Long.MAX_VALUE : addExact(now,seconds*1000L); }

    private void index(Listing x, long retry) {
        if (x.status() == Life.PENDING) {
            pending.computeIfAbsent(x.seller(),k -> new LinkedHashSet<>()).add(x.id());
            due.add(new Due(retry,x.id(),false));
        } else if (x.quantity() > 0) due.add(new Due(x.expires(),x.id(),false));
        else closedListings.add(x.id());
    }

    private void index(Order x) {
        if (x.quantity() > 0) due.add(new Due(x.expires(),x.id(),true));
        else closedOrders.add(x.id());
    }

    private final Map<UUID,Long> retries = new HashMap<>();

    void store(Engine.Plan p, Listing x) {
        check(g.listings.containsKey(x.id()) || g.listings.size() < 16384 || !closedListings.isEmpty(),LIMIT);
        p.writes.add(() -> {
            Listing old = g.listings.put(x.id(),x);
            if (old != null) {
                if (old.status() == Life.PENDING) {
                    pending.get(old.seller()).remove(x.id());
                    due.remove(new Due(retries.getOrDefault(x.id(),0L),x.id(),false));
                    retries.remove(x.id());
                } else due.remove(new Due(old.expires(),x.id(),false));
            }
            long next = p.now == Long.MAX_VALUE ? p.now : p.now+1;
            if (x.status() == Life.PENDING) retries.put(x.id(),next);
            index(x,next);
            if (g.listings.size() > 16384) g.listings.remove(closedListings.removeFirst());
        });
        p.signal(x.id(),x.status());
    }

    private void store(Engine.Plan p, Order x) {
        check(g.orders.containsKey(x.id()) || g.orders.size() < 16384 || !closedOrders.isEmpty(),LIMIT);
        p.writes.add(() -> {
            Order old = g.orders.put(x.id(),x);
            if (old != null) due.remove(new Due(old.expires(),x.id(),true));
            index(x);
            if (g.orders.size() > 16384) g.orders.remove(closedOrders.removeFirst());
        });
        p.signal(x.id(),x.status());
    }

    private String label(Spec spec) {
        String label = game.items.storage.label(spec);
        return rules().plain(label,256,true,true);
    }

    Shop shop(UUID id) {
        e.thread();
        Shop x = g.shops.get(id);
        check(x != null,NOT_FOUND);
        return x;
    }

    Listing listing(UUID id) {
        e.thread();
        Listing x = g.listings.get(id);
        check(x != null,NOT_FOUND);
        return x;
    }

    private Order order(UUID id) {
        Order x = g.orders.get(id);
        check(x != null,NOT_FOUND);
        return x;
    }

    static boolean publicShop(Shop s) { return s != null && s.open() && !s.locked(); }

    boolean visible(Listing x, long now) {
        return x.status() == Life.ACTIVE && x.listed() && !x.locked() && x.expires() > now && publicShop(g.shops.get(x.shop()));
    }

    Result saveShop(UUID request, UUID owner, UUID id, long revision, String name, String description, Spec icon, boolean open) {
        return game.run(request,owner,id == null ? "shop.create" : open ? "shop.update" : "shop.close",p -> {
            Shop old = id == null ? null : shop(id);
            if (old == null) {
                check(g.shops.size() < 4096 && g.shops.values().stream().filter(x -> x.owner().equals(owner)).count() < rules().shops(),LIMIT);
            } else {
                check(old.owner().equals(owner),FORBIDDEN);
                check(!old.locked(),LOCKED);
                check(old.revision() == revision,CONFLICT);
            }
            label(icon);
            Shop next = new Shop(id == null ? UUID.randomUUID() : id,owner,
                rules().plain(name,rules().nameLength(),true,true),
                rules().plain(description,rules().descriptionLength(),false,true),icon,open,false,
                old == null ? p.now : old.created(),p.now,p.sequence);
            p.writes.add(() -> g.shops.put(next.id(),next));
            p.signal(next.id(),open);
        },String.valueOf(id),revision,name,description,icon,open);
    }

    Result deleteShop(UUID request, UUID owner, UUID id, long revision) {
        return game.run(request,owner,"shop.delete",p -> {
            Shop x = shop(id);
            check(x.owner().equals(owner),FORBIDDEN);
            check(!x.locked(),LOCKED);
            check(x.revision() == revision,CONFLICT);
            check(g.listings.values().stream().noneMatch(l -> l.shop().equals(id) && l.quantity() > 0),LIMIT);
            p.writes.add(() -> g.shops.remove(id));
            p.signal(id,"deleted");
        },id,revision);
    }

    private void bounds(Spec item, int quantity, long price) {
        check(quantity > 0 && quantity <= rules().maxQuantity() && quantity <= 64*item.max(),AMOUNT);
        check(price >= rules().minPrice() && price <= rules().maxPrice(),RANGE);
    }

    Fees quote(long price, int quantity, boolean order) {
        return Fees.quote(price,quantity,order ? 0 : rules().buyerBps(),order ? rules().requestBps() : rules().marketBps());
    }

    Result list(UUID request, UUID owner, UUID shopId, Spec item, int quantity, long price) {
        return game.run(request,owner,"listing.create",p -> {
            Shop shop = shop(shopId);
            check(shop.owner().equals(owner),FORBIDDEN);
            check(!shop.locked(),LOCKED);
            bounds(item,quantity,price);
            quote(price,quantity,false);
            int seller = 0, local = 0;
            for (Listing x : g.listings.values()) if (x.quantity() > 0 && x.seller().equals(owner)) {
                seller++;
                if (x.shop().equals(shopId)) local++;
            }
            check(seller < rules().listings() && local < rules().perShop(),LIMIT);
            p.items = game.take(owner,item,quantity);
            p.burn = p.fee = rules().listingFee();
            p.post(owner,-p.fee,0,null,null);
            Listing next = new Listing(UUID.randomUUID(),shopId,owner,item,label(item),price,quantity,p.now,
                expiry(p.now,rules().listingSeconds()),Life.ACTIVE,true,false,p.sequence);
            p.meta = Map.of("id",next.id().toString(),"fee",""+p.fee,"quantity",""+quantity,"price",""+price);
            store(p,next);
        },shopId,item,quantity,price);
    }

    Result visibility(UUID request, UUID owner, UUID id, long revision, boolean open) {
        return game.run(request,owner,open ? "shop.open" : "shop.pause",p -> {
            Shop x = shop(id);
            check(x.owner().equals(owner),FORBIDDEN);
            check(!x.locked(),LOCKED);
            check(x.revision() == revision,CONFLICT);
            Shop next = new Shop(id,owner,x.name(),x.description(),x.icon(),open,false,x.created(),p.now,p.sequence);
            p.writes.add(() -> g.shops.put(id,next));
            p.signal(id,open);
        },id,revision,open);
    }

    Result edit(UUID request, UUID owner, UUID id, long revision, Edit edit, long value) {
        return game.run(request,owner,"listing."+String.valueOf(edit).toLowerCase(Locale.ROOT),p -> {
            Listing x = listing(id);
            check(x.seller().equals(owner),FORBIDDEN);
            check(x.revision() == revision,CONFLICT);
            check(x.status() == Life.ACTIVE,CLOSED);
            check(!x.locked() && !shop(x.shop()).locked(),LOCKED);
            if (edit == Edit.REMOVE) {
                returnItems(p,x,Life.REMOVED,false);
                return;
            }
            check(x.expires() > p.now,EXPIRED);
            int n = x.quantity();
            long price = x.price();
            boolean listed = x.listed();
            switch (edit) {
                case PRICE -> price = value;
                case QUANTITY -> n = toIntExact(value);
                case UNLIST -> listed = false;
                case RELIST -> listed = true;
                default -> throw new Failure(INVALID);
            }
            if (edit != Edit.UNLIST) {
                bounds(x.item(),n,price);
                quote(price,n,false);
            }
            if (n > x.quantity()) p.items = game.take(owner,x.item(),n-x.quantity());
            if (n < x.quantity()) p.items = game.give(p,owner,x.item(),x.quantity()-n,id.toString());
            p.meta = Map.of("id",id.toString(),"oldprice",""+x.price(),"price",""+price,"quantity",""+n,"listed",""+listed);
            store(p,x.change(price,n,Life.ACTIVE,listed,false,p.sequence));
        },id,revision,edit,value);
    }

    void returnItems(Engine.Plan p, Listing x, Life finalState, boolean forced) {
        check(x.quantity() > 0,CLOSED);
        Life status = finalState;
        try { p.items = game.give(p,x.seller(),x.item(),x.quantity(),x.id().toString()); }
        catch (Failure failure) {
            if (failure.code != FULL && failure.code != ITEM && failure.code != OFFLINE) throw failure;
            if (x.status() == Life.PENDING) throw failure;
            status = Life.PENDING;
        }
        boolean waiting = status == Life.PENDING;
        store(p,x.change(x.price(),waiting ? x.quantity() : 0,status,false,forced || x.locked(),p.sequence));
        game.notice(p,x.seller(),waiting ? "return.pending" : x.status() == Life.PENDING ? "return.resolved" : p.type,
            Map.of("id",x.id().toString(),"quantity",""+x.quantity(),"cause",p.type));
    }

    private void paySeller(Engine.Plan p, UUID seller, UUID buyer, Fees cost, UUID id, int n) {
        p.post(seller,cost.net(),0,buyer,null);
        p.fee = cost.buyerFee();
        p.tax = cost.sellerTax();
        p.burn = cost.burn();
        p.meta = cost.receipt(id,n);
    }

    Result buy(UUID request, UUID buyer, UUID id, long revision, int n) {
        return game.run(request,buyer,"listing.sale",p -> {
            Listing x = listing(id);
            check(x.status() == Life.ACTIVE,CLOSED);
            check(x.expires() > p.now,EXPIRED);
            check(visible(x,p.now),HIDDEN);
            check(x.revision() == revision,CONFLICT);
            check(!x.seller().equals(buyer),SELF);
            check(n <= x.quantity(),AMOUNT);
            bounds(x.item(),n,x.price());
            Fees cost = quote(x.price(),n,false);
            p.post(buyer,-cost.debit(),0,x.seller(),null);
            paySeller(p,x.seller(),buyer,cost,id,n);
            p.items = game.give(p,buyer,x.item(),n,id.toString());
            int left = x.quantity()-n;
            store(p,x.change(x.price(),left,left == 0 ? Life.SOLD : Life.ACTIVE,left > 0,false,p.sequence));
            Sale sale = new Sale(x.shop(),id,x.seller(),buyer,x.item(),n,x.price(),cost,p.now);
            int limit = rules().salesHistory();
            p.writes.add(() -> {
                g.sales.addLast(sale);
                while (g.sales.size() > limit) g.sales.removeFirst();
            });
            game.notice(p,x.seller(),p.type,p.meta);
        },id,revision,n);
    }

    Result request(UUID request, UUID player, Spec item, int n, long price) {
        return game.run(request,player,"request.create",p -> {
            bounds(item,n,price);
            check(g.orders.values().stream().filter(x -> x.requester().equals(player)
                && x.quantity() > 0).count() < rules().requests(),LIMIT);
            long escrow = quote(price,n,true).gross();
            p.requestFunds(player,-escrow,escrow);
            store(p,new Order(UUID.randomUUID(),player,item,label(item),price,n,n,escrow,Life.ACTIVE,p.now,
                expiry(p.now,rules().requestSeconds()),p.sequence));
        },item,n,price);
    }

    Result fulfill(UUID request, UUID seller, UUID id, long revision, int n) {
        return game.run(request,seller,"request.fulfill",p -> {
            Order x = order(id);
            check(x.status() == Life.ACTIVE,CLOSED);
            check(x.expires() > p.now,EXPIRED);
            check(x.revision() == revision,CONFLICT);
            check(!x.requester().equals(seller),SELF);
            check(n <= x.quantity(),AMOUNT);
            bounds(x.item(),n,x.price());
            Fees cost = quote(x.price(),n,true);
            p.items = game.take(seller,x.item(),n);
            p.delivery = game.give(p,x.requester(),x.item(),n,id.toString());
            p.requestFunds(x.requester(),0,-cost.gross());
            paySeller(p,seller,x.requester(),cost,id,n);
            int left = x.quantity()-n;
            store(p,new Order(id,x.requester(),x.item(),x.label(),x.price(),x.requested(),left,
                multiplyExact(x.price(),left),left == 0 ? Life.FULFILLED : Life.ACTIVE,x.created(),x.expires(),p.sequence));
            game.notice(p,x.requester(),p.type,p.meta);
        },id,revision,n);
    }

    Result cancel(UUID request, UUID player, UUID id, long revision) {
        return game.run(request,player,"request.cancel",p -> {
            Order x = order(id);
            check(x.requester().equals(player),FORBIDDEN);
            check(x.revision() == revision,CONFLICT);
            refund(p,x,Life.CANCELLED);
        },id,revision);
    }

    private void refund(Engine.Plan p, Order x, Life status) {
        check(x.status() == Life.ACTIVE,CLOSED);
        p.requestFunds(x.requester(),x.escrow(),-x.escrow());
        store(p,new Order(x.id(),x.requester(),x.item(),x.label(),x.price(),x.requested(),0,0,status,x.created(),x.expires(),p.sequence));
        game.notice(p,x.requester(),p.type,Map.of("id",x.id().toString(),"amount",""+x.escrow()));
    }

    private Result expire(Due task) {
        boolean retry = !task.order() && listing(task.id()).status() == Life.PENDING;
        return e.run(UUID.randomUUID(),task.order() ? "request.expire" : retry ? "return.resolved" : "listing.expire",
            null,() -> List.of(task),p -> {
                if (task.order()) {
                    Order order = order(task.id());
                    check(order.expires() <= p.now,INVALID);
                    refund(p,order,Life.EXPIRED);
                } else {
                    Listing x = listing(task.id());
                    check(retry || x.expires() <= p.now,INVALID);
                    returnItems(p,x,retry ? Life.REMOVED : Life.EXPIRED,false);
                }
            });
    }

    int sweep() {
        e.thread();
        int count = 0;
        List<Due> failed = new ArrayList<>();
        int budget = min(e.settings.current().sweepSize(),due.size());
        for (int i=0; i<budget && !due.isEmpty(); i++) {
            Due task = due.first();
            if (task.time() > e.clock.millis()) break;
            Result result = expire(task);
            if (result.ok()) count++;
            else {
                due.remove(task);
                failed.add(task);
                if (result.code() != FULL) Engine.LOG.warn("Retry {} failed with {}",task.id(),result.code());
            }
        }
        for (Due task : failed) {
            if (!task.order() && listing(task.id()).status() == Life.PENDING) {
                long next = e.clock.millis() == Long.MAX_VALUE ? Long.MAX_VALUE : e.clock.millis()+1;
                retries.put(task.id(),next);
                due.add(new Due(next,task.id(),false));
            } else due.add(task);
        }
        return count;
    }

    void login(UUID owner) {
        e.thread();
        for (UUID id : pending.getOrDefault(owner,Set.of()).stream().limit(e.settings.current().sweepSize()).toList())
            expire(new Due(0,id,false));
    }

    Result purge(Admin a, UUID request, long sequence, boolean confirm) {
        return e.adminRun(a,request,"market.purge",() -> List.of(sequence,confirm),p -> {
            check(confirm,INVALID);
            check(e.state.sequence == sequence,CONFLICT);
            int max = e.settings.current().sweepSize();
            int listings = min(max,closedListings.size());
            int orders = min(max-listings,closedOrders.size());
            p.writes.add(() -> {
                for (int i=0; i<listings; i++) g.listings.remove(closedListings.removeFirst());
                for (int i=0; i<orders; i++) g.orders.remove(closedOrders.removeFirst());
            });
            p.audit(a,"closed",""+sequence,listings+"/"+orders);
            p.signal(listings,orders);
        });
    }

    Result maintenance(Admin admin, UUID request, UUID id, boolean isOrder, long revision, String note) {
        return e.adminRun(admin,request,isOrder ? "request.expire" : "listing.expire",() -> {
            text(note,80);
            check(id != null,INVALID);
            return List.of(id,revision,note);
        },p -> {
            if (isOrder) {
                Order x = order(id);
                check(x.revision() == revision,CONFLICT);
                refund(p,x,Life.EXPIRED);
            } else {
                Listing x = listing(id);
                check(x.revision() == revision,CONFLICT);
                if (x.status() == Life.PENDING) p.type = "return.resolved";
                returnItems(p,x,Life.EXPIRED,false);
            }
            p.audit(admin,id.toString(),""+revision,note);
        });
    }

    private String name(UUID id) { return e.state.accounts.get(id).name(); }

    List<Shop> shops(UUID viewer, boolean mine, String query, int offset, int limit) {
        return shopsStream(viewer,mine,query).skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    java.util.stream.Stream<Shop> shopsStream(UUID viewer, boolean mine, String query) {
        e.thread();
        String q = Gameplay.search(query);
        return g.shops.values().stream().filter(s -> mine ? s.owner().equals(viewer) : publicShop(s))
            .filter(s -> Gameplay.matches(q,s.name(),s.owner(),name(s.owner()),s.id()));
    }

    Shop publicView(UUID id) {
        Shop s = shop(id);
        check(publicShop(s),HIDDEN);
        return s;
    }

    List<Card> listings(UUID viewer, UUID shop, boolean mine, String query, Sort sort, int offset, int limit) {
        return listings(viewer,shop,mine,query,sort,offset,limit,null,"");
    }

    List<Card> listings(UUID viewer, UUID shop, boolean mine, String query, Sort sort, int offset, int limit,
                        Boolean listed, String category) {
        return listingsStream(viewer,shop,mine,query,sort,listed,category).skip(Math.max(0,offset)).limit(page(limit)).map(x->present(x,viewer)).toList();
    }

    Card present(Listing x,UUID viewer) { return new Card(x,shop(x.shop()),name(x.seller()),preview(x),x.seller().equals(viewer)); }

    java.util.stream.Stream<Listing> listingsStream(UUID viewer, UUID shop, boolean mine, String query, Sort sort, Boolean listed, String category) {
        e.thread();
        String q = Gameplay.search(query);
        long now = e.clock.millis();
        check(sort != null,INVALID);
        Comparator<Listing> by = switch (sort) {
            case NEWEST -> Comparator.comparingLong(Listing::created).reversed();
            case LOW -> Comparator.comparingLong(Listing::price);
            case HIGH -> Comparator.comparingLong(Listing::price).reversed();
        };
        return g.listings.values().stream().filter(x -> shop == null || shop.equals(x.shop()))
            .filter(x -> mine ? x.seller().equals(viewer) && x.quantity() > 0 : visible(x,now))
            .filter(x -> listed == null || listed == x.listed())
            .filter(x -> category.isEmpty() || game.items.storage.category(x.label()).equals(category))
            .filter(x -> Gameplay.matches(q,x.label(),shop(x.shop()).name(),name(x.seller()),x.id()))
            .sorted(by.thenComparing(Listing::id));
    }

    private Fees preview(Listing x) {
        try { return quote(x.price(),1,false); }
        catch (ArithmeticException ex) { return null; }
    }

    List<Wanted> orders(UUID viewer, boolean mine, String query, Sort sort, int offset, int limit) {
        return ordersStream(viewer,mine,query,sort).skip(Math.max(0,offset)).limit(page(limit)).map(x->present(x,viewer)).toList();
    }

    Wanted present(Order x,UUID viewer) { return new Wanted(x,name(x.requester()),quote(x.price(),1,true),x.requester().equals(viewer)); }

    java.util.stream.Stream<Order> ordersStream(UUID viewer, boolean mine, String query, Sort sort) {
        e.thread();
        String q = Gameplay.search(query);
        long now = e.clock.millis();
        check(sort != null,INVALID);
        Comparator<Order> by = switch (sort) {
            case NEWEST -> Comparator.comparingLong(Order::created).reversed();
            case LOW -> Comparator.comparingLong(Order::price);
            case HIGH -> Comparator.comparingLong(Order::price).reversed();
        };
        return g.orders.values().stream().filter(x -> mine ? x.requester().equals(viewer)
            : x.quantity() > 0 && x.expires() > now)
            .filter(x -> Gameplay.matches(q,x.label(),name(x.requester()),x.id()))
            .sorted(by.thenComparing(Order::id));
    }

    List<Sale> sales(UUID seller, UUID shop, int offset, int limit) {
        return salesStream(seller,shop).skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    java.util.stream.Stream<Sale> salesStream(UUID seller, UUID shop) {
        e.thread();
        return g.sales.reversed().stream().filter(x -> x.seller().equals(seller) && (shop == null || x.shop().equals(shop)));
    }

    Summary summary(UUID seller) {
        e.thread();
        long count = g.listings.values().stream().filter(x -> x.seller().equals(seller)).mapToLong(Listing::quantity).sum();
        long sold = 0;
        BigInteger gross = BigInteger.ZERO, net = BigInteger.ZERO;
        for (Sale sale : g.sales) if (sale.seller().equals(seller)) {
            gross = gross.add(BigInteger.valueOf(sale.fees().gross()));
            net = net.add(BigInteger.valueOf(sale.fees().net()));
            sold += sale.quantity();
        }
        return new Summary(count,sold,gross,net);
    }
}
