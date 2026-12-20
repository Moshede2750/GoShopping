package com.goshopping;

import java.util.*;
import com.goshopping.api.Economy.*;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class Operations {
    enum Action { HIDE, CLEAR, REMOVE, CLOSE, REOPEN, UNLOCK }
    record Overview(Engine.Totals totals, long supply, long fees, long taxes, long pendingFunds,
                    int shops, long listed, long unlisted, long moderated, long activeRequests,
                    long expiredRequests, long pendingReturns, int reports, long openReports,
                    int claims, long unclaimedItems, int accounts) {}
    record Group(String namespace, Status status) {}
    record Reserve(Group group, int count, long amount) {}
    private final Gameplay game;
    private final Engine e;
    private final GameData g;
    private final Market market;
    private Overview cached;
    private List<Reserve> holds;
    private long lastSequence = -1, lastSecond;

    Operations(Gameplay game) {
        this.game = game;
        e = game.e;
        g = game.g;
        market = game.market;
    }

    Result report(UUID request, UUID player, boolean listing, UUID target, String category, String comment) {
        return game.run(request,player,"report.create",p -> {
            Policy policy = game.policy();
            check(Policy.csv(policy.categories(),16).contains(category),INVALID);
            String clean = policy.plain(comment,policy.commentLength(),false,true);
            Listing item = listing ? market.listing(target) : null;
            Shop shop = market.shop(listing ? item.shop() : target);
            check(listing ? market.visible(item,p.now) : Market.publicShop(shop),HIDDEN);
            int reporter = 0, reported = 0;
            List<UUID> closed = new ArrayList<>();
            for (Report r : g.reports.values()) {
                if (r.status() != Review.OPEN) { closed.add(r.id()); continue; }
                boolean same = r.target().equals(target) && r.listing() == listing;
                if (r.reporter().equals(player)) {
                    check(!same,DUPLICATE);
                    reporter++;
                }
                if (same) reported++;
            }
            check(reporter < policy.reporterLimit() && reported < policy.targetLimit(),LIMIT);
            int evict = Math.max(0,g.reports.size()+1-policy.reports());
            check(closed.size() >= evict,LIMIT);
            Long last = g.lastReport.get(player);
            check(last == null || p.now-last >= policy.reportSeconds()*1000L,RATE);
            String snapshot = shop.name()+" / "+(listing ? item.label()+" / "+item.price()+" / "+item.quantity() : shop.description());
            if (snapshot.length() > 512) snapshot = snapshot.substring(0,Character.isHighSurrogate(snapshot.charAt(511)) ? 511 : 512);
            UUID id = UUID.randomUUID();
            Report row = new Report(id,target,listing,shop.owner(),snapshot,player,p.now,category,clean,
                Review.OPEN,"","",0,p.sequence);
            p.writes.add(() -> {
                for (int i=0; i<evict; i++) g.reports.remove(closed.get(i));
                g.lastReport.put(player,p.now);
                g.reports.put(id,row);
            });
            p.signal(id,target);
        },listing,target,category,comment);
    }

    private String reason(String note) { return game.policy().plain(note,96,true,false); }

    Result review(Admin a, UUID request, UUID id, long revision, Review status, String note) {
        return e.adminRun(a,request,"report."+String.valueOf(status).toLowerCase(Locale.ROOT),() -> {
            check(status != null && status != Review.OPEN && id != null,INVALID);
            return List.of(id,revision,reason(note));
        },p -> {
            Report r = g.reports.get(id);
            check(r != null,NOT_FOUND);
            check(r.revision() == revision,CONFLICT);
            check(r.status() == Review.OPEN,CLOSED);
            String reason = reason(note);
            Report next = new Report(id,r.target(),r.listing(),r.owner(),r.snapshot(),r.reporter(),r.time(),
                r.category(),r.comment(),status,reason,a.actor(),p.now,p.sequence);
            p.writes.add(() -> g.reports.put(id,next));
            p.audit(a,id.toString(),r.status().name(),reason);
            p.signal(id,r.target());
        });
    }

    Result moderate(Admin a, UUID request, Action action, UUID id, long revision, String note) {
        return e.adminRun(a,request,"moderate."+String.valueOf(action).toLowerCase(Locale.ROOT),() -> {
            check(action != null && id != null,INVALID);
            return List.of(id,revision,reason(note));
        },p -> {
            UUID owner;
            switch (action) {
                case CLOSE, REOPEN, UNLOCK -> {
                    Shop x = market.shop(id);
                    check(x.revision() == revision,CONFLICT);
                    owner = x.owner();
                    Shop next = new Shop(id,owner,x.name(),x.description(),x.icon(),
                        action == Action.REOPEN || action == Action.UNLOCK && x.open(),
                        action == Action.CLOSE,x.created(),p.now,p.sequence);
                    p.writes.add(() -> g.shops.put(id,next));
                    p.signal(id,next.locked());
                }
                default -> {
                    Listing x = market.listing(id);
                    check(x.revision() == revision,CONFLICT);
                    check(x.status() == Life.ACTIVE,CLOSED);
                    owner = x.seller();
                    if (action == Action.REMOVE) market.returnItems(p,x,Life.REMOVED,true);
                    else market.store(p,x.change(x.price(),x.quantity(),x.status(),x.listed(),action == Action.HIDE,p.sequence));
                }
            }
            if (action != Action.REMOVE) game.notice(p,owner,p.type,Map.of("id",id.toString()));
            p.audit(a,id.toString(),""+revision,reason(note));
        });
    }

    List<Report> reports(Admin a, Review status, String query, int offset, int limit) {
        return reportsStream(a,status,query).skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    java.util.stream.Stream<Report> reportsStream(Admin a, Review status, String query) {
        e.require(a);
        String q = Gameplay.search(query);
        return g.reports.values().stream().filter(r -> status == null || r.status() == status)
            .filter(r -> Gameplay.matches(q,r.status(),r.id(),r.target(),r.snapshot(),r.owner(),r.reporter(),r.category(),
                name(r.owner()),name(r.reporter())));
    }

    private String name(UUID id) { return e.state.accounts.get(id).name(); }

    private String query(String input) {
        String q = Gameplay.search(input);
        if (q.length() == 36) {
            try {
                Report report = g.reports.get(UUID.fromString(q));
                if (report != null) return report.target().toString();
            } catch (IllegalArgumentException ignored) { return q; }
        }
        return q;
    }

    List<Shop> shops(Admin a, String input, int offset, int limit) {
        return shopsStream(a,input).skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    java.util.stream.Stream<Shop> shopsStream(Admin a, String input) {
        e.require(a);
        String q = query(input);
        return g.shops.values().stream().filter(x -> Gameplay.matches(q,x.id(),x.owner(),name(x.owner()),x.name(),
            x.open() ? "open" : "closed",x.locked() ? "locked" : ""));
    }

    List<Listing> listings(Admin a, String input, int offset, int limit) {
        return listingsStream(a,input).skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    java.util.stream.Stream<Listing> listingsStream(Admin a, String input) {
        e.require(a);
        String q = query(input);
        return g.listings.values().stream().filter(x -> q.equals("listed") ? x.listed() : Gameplay.matches(q,x.id(),x.shop(),x.seller(),name(x.seller()),
            x.label(),x.status(),x.listed() ? "listed" : "unlisted",x.locked() ? "locked" : "",
            g.shops.containsKey(x.shop()) ? market.shop(x.shop()).name() : ""));
    }

    List<Listing> pending(Admin a, int offset, int limit) {
        e.require(a);
        return g.listings.values().stream().filter(x -> x.status() == Life.PENDING)
            .skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    List<Order> orders(Admin a, String input, int offset, int limit) {
        e.require(a);
        String q = query(input);
        return g.orders.values().stream().filter(x -> Gameplay.matches(q,x.id(),x.requester(),name(x.requester()),x.label(),x.status()))
            .skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    Overview overview(Admin a) {
        e.require(a);
        long now = e.clock.millis();
        if (lastSequence == e.state.sequence && lastSecond == now/1000) return cached;
        Engine.Totals totals = e.reconcile(a);
        long listed = 0, unlisted = 0, moderated = g.shops.values().stream().filter(Shop::locked).count();
        long active = 0, expired = 0, pending = 0;
        for (Listing x : g.listings.values()) {
            if (x.locked() && x.quantity() > 0) moderated++;
            if (x.status() == Life.PENDING) pending++;
            if (x.status() == Life.ACTIVE) {
                if (x.listed()) listed++;
                else unlisted++;
            }
        }
        for (Order x : g.orders.values()) {
            if (x.status() == Life.EXPIRED || x.quantity() > 0 && x.expires() <= now) expired++;
            else if (x.quantity() > 0) active++;
        }
        Map<Group,Reserve> groups = new LinkedHashMap<>();
        for (Hold hold : e.state.holds.values()) {
            Group key = new Group(hold.key().namespace(),hold.status());
            Reserve old = groups.getOrDefault(key,new Reserve(key,0,0));
            groups.put(key,new Reserve(key,old.count()+1,Math.addExact(old.amount(),hold.remaining())));
        }
        holds = List.copyOf(groups.values());
        cached = new Overview(totals,Math.subtractExact(totals.minted(),totals.burned()),g.fees,g.taxes,0,
            g.shops.size(),listed,unlisted,moderated,active,expired,pending,g.reports.size(),
            g.reports.values().stream().filter(r -> r.status() == Review.OPEN).count(),e.claimCount,
            e.state.inbox.values().stream().flatMap(List::stream).mapToLong(c -> c.stack().count()).sum(),e.state.accounts.size());
        lastSequence = e.state.sequence;
        lastSecond = now/1000;
        return cached;
    }

    List<Reserve> reserves(Admin a, int offset, int limit) {
        overview(a);
        return holds.stream().skip(Math.max(0,offset)).limit(page(limit)).toList();
    }
}
