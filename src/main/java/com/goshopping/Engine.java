package com.goshopping;

import com.google.gson.*;
import com.goshopping.api.Economy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.*;
import java.time.Clock;
import java.util.*;
import java.util.function.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.Rules.*;
import static com.goshopping.State.*;
import static com.goshopping.SettingsService.JSON;
import static java.lang.Math.*;

final class Engine implements Economy {
    static final Logger LOG = LoggerFactory.getLogger("goshopping");
    final State state;
    final Path directory;
    Consumer<com.goshopping.api.GameplayEvent.Change> changes = change -> LOG.debug("Committed {}",change);
    final SettingsService settings;
    final Clock clock;
    private final BooleanSupplier onThread;
    private final Runnable dirty;
    private final Consumer<Result> events;
    private final Map<String,Set<UUID>> names = new HashMap<>();
    private final Map<UUID,Long> reserved = new HashMap<>();
    private final Map<String,Integer> namespaceCount = new HashMap<>();
    private final Map<UUID,Integer> playerCount = new HashMap<>();
    private final NavigableSet<Hold> expiry = new TreeSet<>(Comparator.comparingLong(Hold::expires)
        .thenComparing(h -> h.key().toString()));
    private final Deque<Key> closed = new ArrayDeque<>();
    private final Map<String,Integer> rates = new HashMap<>();
    private long rateSecond;
    private boolean busy;
    int claimCount;

    Engine(State state, Path directory, Clock clock, BooleanSupplier onThread, Runnable dirty, Consumer<Result> events) {
        this.state = state;
        this.directory = directory;
        state.game.orders.values().forEach(x -> reserved.merge(x.requester(),x.escrow(),Math::addExact));
        this.clock = clock;
        this.onThread = onThread;
        this.dirty = dirty;
        this.events = events;
        settings = new SettingsService(this,directory);
        state.accounts.forEach((id,a) -> indexName(id,null,a.name()));
        state.holds.values().forEach(this::index);
        state.inbox.values().forEach(list -> claimCount += list.size());
    }

    void thread() {
        if (!onThread.getAsBoolean()) throw new IllegalStateException("Expected live server thread");
    }

    void require(Admin admin) {
        thread();
        check(admin != null && admin.allowed().getAsBoolean(), FORBIDDEN);
        text(admin.actor(),96);
    }

    @Override public OptionalLong balance(UUID id) {
        thread();
        Account a = state.accounts.get(id);
        return a == null ? OptionalLong.empty() : OptionalLong.of(a.balance());
    }

    @Override public Currency currency() { return settings.current().currency(); }

    @Override public Optional<Hold> find(Key key) { thread(); return Optional.ofNullable(state.holds.get(key)); }

    private static <T> List<T> pageOf(Deque<T> rows, Predicate<T> filter, int limit) {
        List<T> result = new ArrayList<>();
        Iterator<T> it = rows.descendingIterator();
        while (it.hasNext() && result.size() < page(limit)) {
            T row = it.next();
            if (filter.test(row)) result.add(row);
        }
        return List.copyOf(result);
    }

    @Override public List<Transaction> history(UUID player, long before, int limit) {
        thread();
        return pageOf(state.ledger, t -> (before == 0 || t.sequence() < before)
            && t.entries().stream().anyMatch(e -> e.player().equals(player)), limit);
    }

    List<Audit> audits(Admin admin, long before, int limit) {
        require(admin);
        return pageOf(state.audit, a -> before == 0 || a.sequence() < before, limit);
    }

    UUID resolve(String name) {
        thread();
        text(name,64);
        Set<UUID> matches = names.get(name.toLowerCase(Locale.ROOT));
        check(matches != null, NOT_FOUND);
        check(matches.size() == 1, AMBIGUOUS);
        return matches.iterator().next();
    }

    private void indexName(UUID id, Account old, String name) {
        if (old != null) {
            if (old.name().equals(name)) return;
            String previous = old.name().toLowerCase(Locale.ROOT);
            Set<UUID> ids = names.get(previous);
            ids.remove(id);
            if (ids.isEmpty()) names.remove(previous);
        }
        names.computeIfAbsent(name.toLowerCase(Locale.ROOT),unused -> new HashSet<>()).add(id);
    }

    Result join(UUID id, String name) {
        thread();
        if (exists(id)) {
            seen(id,name,0);
            return error(OK);
        }
        return run(UUID.randomUUID(), "open", null, () -> List.of(id,name), p -> {
            text(name,64);
            check(state.accounts.size() < 100000, LIMIT);
            p.accounts.put(id,new Account(0,p.now,name,p.now,p.now,0,0));
            p.mint = settings.current().startingBalance();
            p.post(id,p.mint,0,null,null);
        });
    }

    void seen(UUID id, String name, int ticks) {
        thread();
        check(!busy, BUSY);
        check(ticks >= 0, INVALID);
        Account old = state.accounts.get(id);
        if (old == null) return;
        if (!old.name().equals(name)) text(name,64);
        Account next = old.seen(name,clock.millis(),ticks);
        if (!old.equals(next)) {
            indexName(id,old,name);
            state.accounts.put(id,next);
            dirty.run();
        }
    }

    @Override public Result transfer(UUID request, UUID from, UUID to, long amount, String reason, Map<String,String> meta) {
        return run(request,"transfer","player/"+from,() -> {
            check(from != null && to != null, INVALID);
            text(reason,96);
            check(reason.matches("[a-z0-9_.-]{1,48}:[a-z0-9_./-]+"), INVALID);
            metadata(meta);
            return List.of(from,to,amount,reason,meta);
        }, p -> {
            check(!from.equals(to), SELF);
            check(amount > 0, AMOUNT);
            check(amount >= settings.current().minTransfer() && amount <= settings.current().maxTransfer(), RANGE);
            p.type = reason;
            p.meta = meta;
            p.post(from,-amount,0,to,null);
            p.post(to,amount,0,from,null);
        });
    }

    enum Edit { GIVE, TAKE, SET }

    Result edit(Admin admin, UUID request, Edit edit, UUID player, long value) {
        return adminRun(admin,request,"admin.balance",() -> List.of(edit,player,value),p -> {
            check(value >= 0 && (value > 0 || edit == Edit.SET), AMOUNT);
            long old = p.account(player).balance();
            long delta = switch (edit) {
                case GIVE -> value;
                case TAKE -> -value;
                case SET -> subtractExact(value,old);
            };
            p.type = "admin." + edit.name().toLowerCase(Locale.ROOT);
            p.post(player,delta,0,null,null);
            p.mint = max(delta,0);
            p.burn = max(-delta,0);
            p.audit(admin,player.toString(),Long.toString(old),Long.toString(p.account(player).balance()));
        });
    }

    @Override public Result hold(UUID request, String ns, UUID owner, long amount, String purpose,
                                 Map<String,String> meta, long expires) {
        return run(request,"hold",scope(ns),() -> {
            namespace(ns);
            metadata(meta);
            check(owner != null,INVALID);
            text(purpose,96);
            return List.of(ns,owner,amount,purpose,meta,expires);
        },p -> {
            check(amount > 0, AMOUNT);
            check(expiry.size() < 16384 && playerCount.getOrDefault(owner,0) < settings.current().playerHolds()
                && namespaceCount.getOrDefault(ns,0) < settings.current().namespaceHolds(), LIMIT);
            long end = addExact(p.now, settings.current().holdSeconds()*1000L);
            check(expires == 0 || expires > p.now && expires <= end, RANGE);
            Key key = new Key(ns,UUID.randomUUID());
            p.post(owner,-amount,amount,null,key);
            p.meta = meta;
            p.holds.put(key,new Hold(key,owner,purpose,meta,amount,0,0,Status.ACTIVE,p.now,
                expires == 0 ? end : expires,request,request));
        });
    }

    private String scope(String ns) { return ns != null && ns.length() <= 48 ? "mod/"+ns : "invalid"; }

    @Override public Result capture(UUID request, String ns, Key key, long amount, Map<UUID,Long> credits, long burn) {
        thread();
        if (credits == null || credits.size() > 32 || credits.entrySet().stream()
            .anyMatch(e -> e.getKey() == null || e.getValue() == null)) return error(INVALID);
        return settlement(request,ns,"capture",List.of(Leg.capture(key,amount,credits,burn)));
    }

    @Override public Result release(UUID request, String ns, Key key, long amount) {
        return settlement(request,ns,"release",List.of(Leg.release(key,amount)));
    }

    @Override public Result settle(UUID request, String ns, List<Leg> legs) {
        return settlement(request,ns,"batch",legs);
    }

    private Result settlement(UUID request, String ns, String type, List<Leg> legs) {
        return run(request,type,scope(ns),() -> {
            namespace(ns);
            check(legs != null && !legs.isEmpty() && legs.size() <= 16, LIMIT);
            int total = 0;
            for (Leg leg : legs) {
                check(leg != null,INVALID);
                key(leg.key());
                check(leg.credits().size() <= 32, LIMIT);
                total += leg.credits().size();
            }
            check(total <= 32, LIMIT);
            return List.of(ns,List.copyOf(legs));
        },p -> {
            for (Object instruction : (List<?>)p.parameters.get(1)) {
                Leg leg = (Leg)instruction;
                check(ns.equals(leg.key().namespace()), FORBIDDEN);
                p.apply(leg,null);
            }
        });
    }

    Result recover(Admin admin, UUID request, Key key) {
        return adminRun(admin,request,"admin.release",() -> { key(key); return List.of(key); },p -> {
            Hold h = p.active(key);
            p.apply(Leg.release(key,h.remaining()),Status.RECOVERED);
            p.audit(admin,key.toString(),Long.toString(h.remaining()),"0");
        });
    }

    Result inspect(Admin admin, UUID request, Key key, int offset) {
        return adminRun(admin,request,key == null ? "admin.list" : "admin.show",() -> {
            if (key != null) key(key);
            check(offset >= 0, INVALID);
            return List.of(String.valueOf(key),offset);
        },p -> {
            if (key == null) p.inspected = expiry.stream().skip(offset).limit(10).toList();
            else p.inspected = List.of(find(key).orElseThrow(() -> new Failure(NOT_FOUND)));
            p.audit(admin,key == null ? "offset/"+offset : key.toString(),"",Integer.toString(p.inspected.size()));
        });
    }

    void sweep() {
        thread();
        for (int i=0; i<settings.current().sweepSize() && !expiry.isEmpty(); i++) {
            Hold h = expiry.first();
            if (h.expires() > clock.millis()) break;
            Result result = run(UUID.randomUUID(),"expire",null,() -> List.of(h.key()),
                p -> p.apply(Leg.release(h.key(),h.remaining()),Status.EXPIRED));
            if (!result.ok()) {
                LOG.error("Expiry failed for {} with {}",h.key(),result.code());
                break;
            }
        }
    }

    private <T> void adjust(Map<T,Integer> counts, T key, int delta) {
        if (counts.merge(key,delta,Integer::sum) == 0) counts.remove(key);
    }

    private void index(Hold h) {
        if (h.status() == Status.ACTIVE) {
            expiry.add(h);
            reserved.merge(h.owner(),h.remaining(),Math::addExact);
            adjust(namespaceCount,h.key().namespace(),1);
            adjust(playerCount,h.owner(),1);
        } else closed.addLast(h.key());
    }

    private void replace(Hold h) {
        Hold old = state.holds.remove(h.key());
        if (old != null) {
            expiry.remove(old);
            reserved.merge(old.owner(),-old.remaining(),Math::addExact);
            adjust(namespaceCount,old.key().namespace(),-1);
            adjust(playerCount,old.owner(),-1);
        }
        state.holds.put(h.key(),h);
        index(h);
    }

    boolean canCredit(UUID player, long amount) {
        thread();
        return amount <= settings.current().maxBalance()-state.accounts.get(player).balance()-reserved.getOrDefault(player,0L)
            && amount <= Long.MAX_VALUE-state.minted;
    }

    void checkCapacity(SettingsService.Settings settings) {
        state.accounts.forEach((id,a) -> check(addExact(a.balance(), reserved.getOrDefault(id,0L))
            <= settings.maxBalance(),CAP));
        state.inbox.values().forEach(list -> check(list.size() <= settings.inboxSize(), FULL));
        playerCount.values().forEach(n -> check(n <= settings.playerHolds(), LIMIT));
        namespaceCount.values().forEach(n -> check(n <= settings.namespaceHolds(), LIMIT));
    }

    record Totals(BigInteger balances, BigInteger held, BigInteger requests, long escrowItems, long pendingItems, long minted, long burned, BigInteger discrepancy) {}

    Totals reconcile(Admin admin) {
        require(admin);
        return totals(state);
    }

    static Totals totals(State state) {
        BigInteger balances = state.accounts.values().stream().map(a -> BigInteger.valueOf(a.balance()))
            .reduce(BigInteger.ZERO,BigInteger::add);
        BigInteger held = state.holds.values().stream().map(h -> BigInteger.valueOf(h.remaining()))
            .reduce(BigInteger.ZERO,BigInteger::add);
        BigInteger requests = state.game.orders.values().stream().map(x -> BigInteger.valueOf(x.escrow()))
            .reduce(BigInteger.ZERO,BigInteger::add);
        long items = state.game.listings.values().stream().mapToLong(GameData.Listing::quantity).sum();
        long pending = state.game.listings.values().stream().filter(x -> x.status() == GameData.Life.PENDING)
            .mapToLong(GameData.Listing::quantity).sum();
        return new Totals(balances,held,requests,items,pending,state.minted,state.burned,balances.add(held).add(requests)
            .subtract(BigInteger.valueOf(state.minted)).add(BigInteger.valueOf(state.burned)));
    }

    static JsonElement sorted(JsonElement input) {
        if (input.isJsonObject()) {
            JsonObject object = new JsonObject();
            new TreeSet<>(input.getAsJsonObject().keySet()).forEach(k ->
                object.add(k,sorted(input.getAsJsonObject().get(k))));
            return object;
        }
        if (input.isJsonArray()) {
            JsonArray array = new JsonArray();
            input.getAsJsonArray().forEach(e -> array.add(sorted(e)));
            return array;
        }
        return input;
    }

    private static String signature(String action, String scope, List<?> args) {
        try {
            String canonical = sorted(JSON.toJsonTree(Arrays.asList(action,scope,args))).toString();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    void throttle(String actor) {
        thread();
        long second = clock.millis()/1000;
        if (second != rateSecond) { rates.clear(); rateSecond = second; }
        check(rates.containsKey(actor) || rates.size() < 16384,RATE);
        int used = rates.getOrDefault(actor,0);
        check(used < settings.current().requestsPerSecond(),RATE);
        rates.put(actor,used+1);
    }

    Result adminRun(Admin admin, UUID id, String action, Supplier<List<?>> args, Consumer<Plan> body) {
        try { require(admin); }
        catch (Failure f) { return error(f.code); }
        return run(id,action,"admin/"+admin.actor(),args,body);
    }

    Result run(UUID id, String action, String actor, Supplier<List<?>> args, Consumer<Plan> body) {
        thread();
        if (busy) return error(BUSY);
        busy = true;
        try {
            check(id != null && (id.getMostSignificantBits() | id.getLeastSignificantBits()) != 0,INVALID);
            List<?> parameters = args.get();
            String signature = signature(action,actor,parameters);
            long now = clock.millis();
            Cached previous = state.cache.get(id);
            if (previous != null && now - previous.time() < settings.current().cacheSeconds()*1000L) {
                check(previous.signature().equals(signature),CONFLICT);
                return previous.result();
            }
            check(previous == null && !state.committed.contains(id),CONFLICT);
            if (actor != null) {
                throttle(actor);
                check(state.committed.size() < State.MAX_REQUESTS,LIMIT);
            }
            Plan plan = new Plan(id,action,now,parameters);
            body.accept(plan);
            return plan.commit(signature,actor != null);
        } catch (Failure failure) {
            return error(failure.code);
        } catch (ArithmeticException failure) {
            return error(OVERFLOW);
        } finally {
            busy = false;
        }
    }

    // Stage changes only in this overlay. Validation and arithmetic finish before installation.
    final class Plan {
        final UUID request;
        final long now, sequence;
        final List<?> parameters;
        final Map<UUID,Account> accounts = new HashMap<>();
        final Map<UUID,Long> escrow = new HashMap<>();
        final Map<Key,Hold> holds = new LinkedHashMap<>();
        final List<Entry> entries = new ArrayList<>();
        final List<Leg> legs = new ArrayList<>();
        List<Hold> inspected = List.of();
        Map<String,String> meta = Map.of();
        String type;
        long mint, burn, revision = state.revision;
        SettingsService.Settings settings = Engine.this.settings.current();
        Audit audit;
        Items.Change items, delivery;
        final List<Runnable> writes = new ArrayList<>();
        final List<com.goshopping.api.GameplayEvent.Change> signals = new ArrayList<>();
        long fee, tax;

        void signal(Object id, Object detail) {
            signals.add(new com.goshopping.api.GameplayEvent.Change(type,id.toString(),detail.toString(),sequence));
            if (meta.isEmpty()) meta = Map.of("id",id.toString(),"detail",detail.toString());
        }

        void requestFunds(UUID owner, long spendable, long locked) {
            post(owner,spendable,locked,null,null);
            long next = escrow.get(owner);
            writes.add(() -> reserved.put(owner,next));
        }

        private void inboxSignal(Items.Change change) {
            if (change == null) return;
            int added = change.inbox().size()-state.inbox.getOrDefault(change.player(),List.of()).size();
            if (added > 0) signals.add(new com.goshopping.api.GameplayEvent.Change(
                "inbox.delivered",change.player().toString(),""+added,sequence));
        }

        Plan(UUID request, String type, long now, List<?> parameters) {
            this.request = request;
            this.type = type;
            this.now = now;
            this.parameters = parameters;
            sequence = incrementExact(state.sequence);
        }

        void audit(Admin admin, String target, String before, String after) {
            require(admin);
            check(target.length() <= 128 && before.length() <= 128 && after.length() <= 128,INVALID);
            audit = new Audit(sequence,now,admin.actor(),type,target,before,after);
        }

        Account account(UUID id) {
            Account a = accounts.getOrDefault(id,state.accounts.get(id));
            check(a != null,NOT_FOUND);
            return a;
        }

        void post(UUID id, long delta, long held, UUID other, Key key) {
            Account a = account(id);
            long next = addExact(a.balance(),delta);
            long locked = addExact(escrow.getOrDefault(id,reserved.getOrDefault(id,0L)),held);
            check(next >= 0 && locked >= 0,FUNDS);
            accounts.put(id,a.money(next));
            escrow.put(id,locked);
            entries.add(new Entry(id,delta,next,held,other,key));
        }

        Hold active(Key key) {
            Hold h = holds.getOrDefault(key,state.holds.get(key));
            check(h != null,NOT_FOUND);
            check(h.status() == Status.ACTIVE,CLOSED);
            return h;
        }

        void apply(Leg leg, Status special) {
            Hold h = active(leg.key());
            check(special != null || h.expires() > now,EXPIRED);
            long amount = leg.amount();
            check(amount > 0 && leg.burn() >= 0,AMOUNT);
            check(amount <= h.remaining(),FUNDS);
            long captured = h.captured(), released = h.released();
            if (leg.release()) {
                check(leg.credits().isEmpty() && leg.burn() == 0,UNBALANCED);
                released = addExact(released,amount);
                post(h.owner(),amount,-amount,null,h.key());
            } else {
                long sum = leg.burn();
                for (long credit : leg.credits().values()) {
                    check(credit > 0,AMOUNT);
                    sum = addExact(sum,credit);
                }
                check(sum == amount,UNBALANCED);
                captured = addExact(captured,amount);
                burn = addExact(burn,leg.burn());
                post(h.owner(),0,-amount,null,h.key());
                new TreeMap<>(leg.credits()).forEach((id,value) -> post(id,value,0,h.owner(),h.key()));
            }
            Status status = Status.ACTIVE;
            if (amount == h.remaining()) {
                status = special != null ? special : captured == 0 ? Status.RELEASED
                    : released == 0 ? Status.CAPTURED : Status.MIXED;
            }
            holds.put(h.key(),new Hold(h.key(),h.owner(),h.purpose(),h.metadata(),h.amount(),captured,
                released,status,h.created(),h.expires(),h.request(),request));
            legs.add(leg);
        }

        private Result commit(String signature, boolean remember) {
            long minted = addExact(state.minted,mint);
            long burned = addExact(state.burned,burn);
            accounts.forEach((id,a) -> check(addExact(a.balance(),escrow.get(id)) <= settings.maxBalance(),CAP));
            BigInteger net = BigInteger.ZERO;
            for (Entry e : entries) net = net.add(BigInteger.valueOf(e.delta())).add(BigInteger.valueOf(e.escrowDelta()));
            check(mint >= 0 && burn >= 0 && net.equals(BigInteger.valueOf(mint).subtract(BigInteger.valueOf(burn))),UNBALANCED);
            metadata(meta);
            long fees = addExact(state.game.fees,fee), taxes = addExact(state.game.taxes,tax);
            check(addExact(fee,tax) <= burn,UNBALANCED);
            Transaction tx = entries.isEmpty() && signals.isEmpty() ? null : new Transaction(sequence,UUID.randomUUID(),now,request,
                type,meta,entries,legs,mint,burn);
            Result result = new Result(OK,tx,holds.isEmpty() ? inspected : List.copyOf(holds.values()),
                audit == null ? "" : audit.before(),audit == null ? "" : audit.after(),items == null ? 0 : items.count());
            Cached cached = new Cached(signature,now,result);
            inboxSignal(items);
            inboxSignal(delivery);
            if (delivery != null) {
                check(items != null && !items.player().equals(delivery.player()),SELF);
                items.storage().pair(items,delivery);
                delivery.install(Engine.this);
            } else if (items != null) items.write();
            if (items != null) items.install(Engine.this);
            for (Runnable write : writes) write.run();
            state.game.fees = fees;
            state.game.taxes = taxes;
            state.minted = minted;
            state.burned = burned;
            state.sequence = sequence;
            accounts.forEach((id,a) -> indexName(id,state.accounts.put(id,a),a.name()));
            holds.values().forEach(Engine.this::replace);
            state.settings = settings;
            state.revision = revision;
            if (tx != null) state.ledger.addLast(tx);
            if (audit != null) state.audit.addLast(audit);
            if (remember) state.committed.add(request);
            state.cache.put(request,cached);
            while (state.ledger.size() > settings.ledgerSize()) state.ledger.removeFirst();
            while (state.audit.size() > settings.auditSize()) state.audit.removeFirst();
            while (closed.size() > settings.closedHolds()) state.holds.remove(closed.removeFirst());
            while (state.cache.size() > settings.cacheSize()
                || now - state.cache.firstEntry().getValue().time() >= settings.cacheSeconds()*1000L)
                state.cache.pollFirstEntry();
            dirty.run();
            if (tx != null && (signals.isEmpty() || !type.startsWith("report.") && !type.startsWith("moderate."))) {
                try { events.accept(result); }
                catch (RuntimeException | LinkageError ex) { LOG.error("Post-commit listener failed for {}",tx.id(),ex); }
            }
            for (var change : signals) {
                try { changes.accept(change); }
                catch (RuntimeException | LinkageError ex) { LOG.error("Gameplay listener failed for {}",type,ex); }
            }
            return result;
        }
    }
}
