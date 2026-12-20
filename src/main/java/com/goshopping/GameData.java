package com.goshopping;

import java.util.*;
import com.goshopping.Items.Spec;
import com.goshopping.Items.Stack;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class GameData {
    record Category(String id,String en,String zh,Spec icon,int order,boolean enabled) {
        Category position(int n) { return new Category(id,en,zh,icon,n,enabled); }
    }
    enum Kind { SYSTEM, BUYBACK, REWARD }
    record Definition(String id, Kind kind, String name, String description, String category, int order,
                      boolean enabled, long price, int limit, Periods period, List<Stack> stacks) {
        Definition { stacks = List.copyOf(stacks); }
        Definition copy(String next, boolean active, int position) {
            return new Definition(next,kind,name,description,category,position,active,price,limit,period,stacks);
        }
    }
    record Usage(String key, long used) {}
    record Shop(UUID id, UUID owner, String name, String description, Spec icon, boolean open,
                boolean locked, long created, long updated, long revision) {}
    enum Life { ACTIVE, SOLD, PENDING, REMOVED, EXPIRED, FULFILLED, CANCELLED }
    record Listing(UUID id, UUID shop, UUID seller, Spec item, String label, long price, int quantity,
                   long created, long expires, Life status, boolean listed, boolean locked, long revision) {
        Listing change(long value, int amount, Life life, boolean visible, boolean lock, long rev) {
            return new Listing(id,shop,seller,item,label,value,amount,created,expires,life,visible,lock,rev);
        }
    }
    record Sale(UUID shop, UUID listing, UUID seller, UUID buyer, Spec item, int quantity, long price,
                Fees fees, long time) {}
    record Order(UUID id, UUID requester, Spec item, String label, long price, int requested, int quantity,
                 long escrow, Life status, long created, long expires, long revision) {}
    record Stamp(long day, long time, String reward, int position) {}
    record Daily(long last, long streak, List<Stamp> history) {
        Daily { history = List.copyOf(history); }
    }
    record Notice(UUID id, long time, String type, Map<String,String> params, boolean read) {
        Notice { params = Map.copyOf(params); }
    }
    enum Review { OPEN, DISMISSED, RESOLVED, ACTION_TAKEN }
    record Report(UUID id, UUID target, boolean listing, UUID owner, String snapshot, UUID reporter,
                  long time, String category, String comment, Review status, String reason, String reviewer,
                  long reviewed, long revision) {}

    boolean initialized, migrated;
    final Map<String,Category> categories=new LinkedHashMap<>();
    long revision, fees, taxes;
    final Map<String,Definition> definitions = new LinkedHashMap<>();
    final Map<String,Long> stock = new HashMap<>();
    final Map<String,Usage> counters = new HashMap<>();
    final Map<UUID,Shop> shops = new LinkedHashMap<>();
    final Map<UUID,Listing> listings = new LinkedHashMap<>();
    final Map<UUID,Order> orders = new LinkedHashMap<>();
    final Deque<Sale> sales = new ArrayDeque<>();
    final Map<UUID,Daily> daily = new HashMap<>();
    final Map<UUID,List<Notice>> notices = new HashMap<>();
    final Map<UUID,Long> lastReport = new HashMap<>();
    final Map<UUID,Report> reports = new LinkedHashMap<>();

    void checkLimits(Policy policy) {
        check(reports.values().stream().filter(r -> r.status == Review.OPEN).count() <= policy.reports(),LIMIT);
    }

    void validate(State s) {
        check(initialized && revision >= 0 && revision <= s.sequence && fees >= 0 && taxes >= 0
            && Math.addExact(fees,taxes) <= s.burned,INVALID);
        check(definitions.size() <= 1024 && stock.size() <= 4096 && counters.size() <= 100000
            && shops.size() <= 4096 && listings.size() <= 16384 && orders.size() <= 16384
            && sales.size() <= 8192 && reports.size() <= 16384,LIMIT);
        Categories.validate(categories);
        definitions.forEach((id,d) -> {
            check(id.equals(d.id) && categories.containsKey(d.category),CONTENT);
            Catalog.shape(d);
        });
        stock.forEach((id,n) -> { Catalog.identifier(id); check(n >= 0,STOCK); });
        counters.forEach((key,u) -> { text(key,160); text(u.key,64); check(u.used >= 0,QUOTA); });
        shops.forEach((id,x) -> {
            check(id.equals(x.id) && s.accounts.containsKey(x.owner) && x.icon != null && x.revision > 0,INVALID);
            text(x.name,96);
            if (!x.description.isEmpty()) text(x.description,512);
        });
        listings.forEach((id,x) -> {
            check(id.equals(x.id) && s.accounts.containsKey(x.seller) && x.item != null && x.price > 0
                && x.quantity >= 0 && x.quantity <= 64*x.item.max() && x.revision > 0
                && EnumSet.of(Life.ACTIVE,Life.PENDING,Life.SOLD,Life.EXPIRED,Life.REMOVED).contains(x.status)
                && (x.quantity > 0) == (x.status == Life.ACTIVE || x.status == Life.PENDING)
                && (x.quantity == 0 || shops.get(x.shop).owner.equals(x.seller)),INVALID);
            text(x.label,256);
        });
        orders.forEach((id,x) -> {
            check(id.equals(x.id) && s.accounts.containsKey(x.requester) && x.item != null && x.price > 0
                && x.quantity >= 0 && x.quantity <= x.requested && x.requested <= 64*x.item.max()
                && EnumSet.of(Life.ACTIVE,Life.FULFILLED,Life.CANCELLED,Life.EXPIRED).contains(x.status)
                && (x.quantity > 0) == (x.status == Life.ACTIVE) && x.escrow == Math.multiplyExact(x.price,x.quantity),INVALID);
            text(x.label,256);
        });
        for (Sale sale : sales) {
            Fees f = sale.fees;
            check(sale.shop != null && sale.listing != null && s.accounts.containsKey(sale.buyer)
                && s.accounts.containsKey(sale.seller) && sale.quantity > 0 && sale.item != null && sale.price > 0
                && f.gross() == Math.multiplyExact(sale.price,sale.quantity) && f.buyerFee() >= 0 && f.sellerTax() >= 0
                && f.net() >= 0 && f.gross()-f.sellerTax() == f.net()
                && Math.addExact(f.gross(),f.buyerFee()) == f.debit()
                && Math.addExact(f.sellerTax(),f.buyerFee()) == f.burn(),INVALID);
        }
        daily.forEach((id,d) -> {
            check(s.accounts.containsKey(id) && d.streak > 0 && d.streak < Long.MAX_VALUE && d.history.size() <= 730
                && d.history.getLast().day == d.last,INVALID);
            long previous = Long.MIN_VALUE;
            for (Stamp stamp : d.history) {
                Catalog.identifier(stamp.reward);
                check(stamp.position > 0 && stamp.position <= 366 && stamp.day > previous,INVALID);
                previous = stamp.day;
            }
        });
        notices.forEach((id,rows) -> {
            check(s.accounts.containsKey(id) && rows.size() <= 256,INVALID);
            rows.forEach(n -> { text(n.type,48); metadata(n.params); check(n.id != null,INVALID); });
        });
        reports.forEach((id,r) -> check(id.equals(r.id) && s.accounts.containsKey(r.reporter)
            && s.accounts.containsKey(r.owner) && r.status != null && r.target != null && r.snapshot.length() <= 512
            && r.comment.length() <= 512 && r.reason.length() <= 128 && r.category.matches("[a-z0-9_-]{1,24}")
            && r.reviewer.length() <= 96 && r.revision > 0 && r.revision <= s.sequence,INVALID));
        check(s.accounts.keySet().containsAll(lastReport.keySet()),INVALID);
        checkLimits(s.settings.policy());
    }
}
