package com.goshopping;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;
import com.goshopping.Items.Stack;
import com.goshopping.api.Economy.Result;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.SettingsService.JSON;
import static java.lang.Math.*;

final class Catalog {
    enum Edit { CREATE, UPDATE, DUPLICATE, ENABLE, DISABLE, REORDER, DELETE, SET, ADD, REMOVE, UNLIMITED, RESET }
    enum Sort { ORDER, NAME, PRICE }
    record View(Definition definition, Long stock, long remaining, int owned, boolean available, long revision) {}
    private final Gameplay game;
    private final Engine e;
    private final GameData g;
    private final Path file;

    Catalog(Gameplay game) {
        this.game = game;
        e = game.e;
        g = game.g;
        file = e.directory.resolve("goshopping-content.json");
        if (!g.initialized) {
            try {
                String seed = ContentFile.read(Catalog.class.getResourceAsStream("/goshopping-defaults.json"));
                candidate(seed,true).install(g);
                g.initialized = true;
            } catch (IOException ex) { throw new Failure(IO); }
        } else if(g.migrated) g.categories.replaceAll((id,c)->resolve(c));
    }

    private Category resolve(Category c) {
        var icon=c.icon();
        if(icon.encoded().contains(":")) {
            identifier(icon.encoded());
            icon=game.items.storage.resolve(icon.encoded());
        }
        game.items.storage.validate(icon);
        return new Category(c.id(),c.en(),c.zh(),icon,c.order(),c.enabled());
    }

    static void identifier(String id) {
        text(id,80);
        check(id.matches("[a-z0-9_.-]{1,32}:[a-z0-9_./-]+"),CONTENT);
    }

    static void shape(Definition d) {
        identifier(d.id());
        check(d.kind() != null && d.period() != null && d.order() >= 0 && d.limit() >= 0
            && d.price() >= 0 && d.stacks().size() <= 16,CONTENT);
        Policy plain = Policy.defaults();
        check(plain.plain(d.name(),96,false,false).equals(d.name())
            && plain.plain(d.description(),512,false,false).equals(d.description())
            && plain.plain(d.category(),48,true,false).equals(d.category()),CONTENT);
        if (d.kind() == Kind.REWARD) check(d.limit() == 0 && (d.price() > 0 || !d.stacks().isEmpty()),SCHEDULE);
        else check(d.price() > 0 && d.stacks().size() == 1,CONTENT);
    }

    private Definition validate(Definition d) {
        shape(d);
        if (g.initialized) check(d.price() <= e.state.settings.maxBalance(),CAP);
        List<Stack> stacks = new ArrayList<>();
        for (Stack s : d.stacks()) {
            var spec = s.spec();
            if (spec.encoded().contains(":")) {
                identifier(spec.encoded());
                spec = game.items.storage.resolve(spec.encoded());
                check(spec.max() == s.spec().max(),ITEM);
            }
            game.items.storage.validate(spec);
            stacks.add(new Stack(spec,s.count()));
        }
        return new Definition(d.id(),d.kind(),d.name(),d.description(),d.category(),d.order(),d.enabled(),
            d.price(),d.limit(),d.period(),stacks);
    }

    private void capacity(Map<String,Definition> all,Map<String,Category> categories) {
        check(all.size() <= 1024 && all.values().stream().filter(x -> x.kind() == Kind.REWARD).count() <= 366,LIMIT);
        Categories.validate(categories);
        check(all.values().stream().allMatch(d->categories.containsKey(d.category())),CONTENT);
        check(JSON.toJson(all.values()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length
            + Categories.bytes(categories) < 8_388_480,LIMIT);
    }

    private record Candidate(Map<String,Definition> entries,Map<String,Category> categories) {
        void install(GameData g) {
            g.definitions.clear();
            g.definitions.putAll(entries);
            g.categories.clear();
            g.categories.putAll(categories);
        }
    }

    private Candidate candidate(String value, boolean replace) {
        ContentFile data = ContentFile.parse(value,ContentFile.class);
        boolean legacy=data.version()==1;
        check(data.entries()!=null && (legacy?data.categories()==null:data.version()==2 && data.categories()!=null),CONTENT);
        check(data.revision() == g.revision,CONFLICT);
        Map<String,Definition> next = new LinkedHashMap<>();
        if (!replace) next.putAll(g.definitions);
        Map<String,Category> categories=new LinkedHashMap<>();
        if(legacy && !g.initialized) categories.putAll(Categories.seed());
        else if(legacy || !replace) categories.putAll(g.categories);
        Set<String> seen = new HashSet<>();
        if(!legacy) for(Category c:data.categories()) {
            check(seen.add(c.id()),DUPLICATE);
            categories.put(c.id(),resolve(c));
        }
        seen.clear();
        for (Definition d : data.entries()) {
            check(seen.add(d.id()),DUPLICATE);
            Definition old = g.definitions.get(d.id());
            check(old == null || old.kind() == d.kind(),CONTENT);
            Definition entry=validate(d);
            if(legacy) entry=Categories.migrate(categories,entry);
            else {
                var category=categories.get(entry.category());
                check(category!=null && (category.enabled() || old!=null && old.category().equals(entry.category())),CONTENT);
            }
            next.put(d.id(),entry);
        }
        if(legacy) categories.replaceAll((id,c)->resolve(c));
        capacity(next,categories);
        return new Candidate(next,categories);
    }

    private record CategoryPack(int version,List<Category> categories) {}

    Result installPack(Admin a,UUID request,long revision,String namespace,String json) {
        return e.adminRun(a,request,"category.install",()->List.of(revision,namespace,json),p->{
            check(g.revision==revision,CONFLICT);
            Rules.namespace(namespace);
            check(!namespace.equals("goshopping") && namespace.length()<=32,INVALID);
            var pack=ContentFile.parse(json,CategoryPack.class);
            check(pack.version()==1 && pack.categories()!=null && !pack.categories().isEmpty(),CONTENT);
            var next=new LinkedHashMap<>(g.categories);
            for(Category category:pack.categories()) {
                check(category.id().startsWith(namespace+":"),CONTENT);
                check(!next.containsKey(category.id()),DUPLICATE);
                next.put(category.id(),resolve(category));
            }
            capacity(g.definitions,next);
            p.writes.add(()->g.categories.putAll(next));
            changed(a,p,namespace,""+g.categories.size(),""+next.size());
        });
    }

    Result exportFile(Admin a, UUID request) {
        return e.adminRun(a,request,"catalog.export",List::of,p -> {
            p.audit(a,"catalog","",Long.toString(g.revision));
            new ContentFile(2,g.revision,List.copyOf(g.definitions.values()),ordered()).write(file);
        });
    }

    Result importFile(Admin a, UUID request, long revision, boolean replace, boolean confirm) {
        return e.adminRun(a,request,"catalog.import",() -> List.of(revision,replace,confirm,ContentFile.read(file)),p -> {
            check(confirm,INVALID);
            check(revision == g.revision,CONFLICT);
            var next = candidate((String)p.parameters.getLast(),replace);
            p.writes.add(() -> next.install(g));
            changed(a,p,replace ? "replace" : "merge",""+g.definitions.size(),""+next.entries.size());
        });
    }

    private void changed(Admin a, Engine.Plan p, String target, String before, String after) {
        p.audit(a,target,g.revision+"/"+before,p.sequence+"/"+after);
        p.signal(target,p.sequence);
        p.writes.add(() -> g.revision = p.sequence);
    }

    List<Category> ordered() {
        return g.categories.values().stream().sorted(Categories.ORDER).toList();
    }

    enum Operation { CREATE, UPDATE, ENABLE, DISABLE, UP, DOWN, DELETE }
    Result category(Admin a,UUID request,long revision,Operation op,String id,String en,String zh,Items.Spec icon,boolean enabled) {
        return e.adminRun(a,request,"category."+op.name().toLowerCase(Locale.ROOT),
            ()->Arrays.asList(revision,id,en,zh,icon,enabled),p->{
            check(g.revision==revision,CONFLICT);
            identifier(id);
            var old=g.categories.get(id);
            if(op==Operation.CREATE) check(old==null,DUPLICATE);
            else check(old!=null,NOT_FOUND);
            var next=new LinkedHashMap<>(g.categories);
            switch(op) {
                case CREATE,UPDATE -> {
                    int order=old==null?incrementExact(ordered().stream().mapToInt(Category::order).max().orElse(-1)):old.order();
                    check(icon!=null,ITEM);
                    next.put(id,resolve(new Category(id,game.policy().plain(en,48,true,false),
                        game.policy().plain(zh,48,true,false),icon,order,enabled)));
                }
                case ENABLE,DISABLE -> next.put(id,new Category(id,old.en(),old.zh(),old.icon(),old.order(),op==Operation.ENABLE));
                case DELETE -> {
                    check(g.definitions.values().stream().noneMatch(d->d.category().equals(id)),LOCKED);
                    next.remove(id);
                }
                case UP,DOWN -> {
                    var sorted=new ArrayList<>(ordered());
                    int from=sorted.indexOf(old), to=from+(op==Operation.UP?-1:1);
                    check(to>=0 && to<sorted.size(),RANGE);
                    Collections.swap(sorted,from,to);
                    for(int n=0;n<sorted.size();n++) next.put(sorted.get(n).id(),sorted.get(n).position(n));
                }
            }
            capacity(g.definitions,next);
            p.writes.add(()->{ g.categories.clear(); g.categories.putAll(next); });
            changed(a,p,id,summary(old),summary(next.get(id)));
        });
    }
    private static String summary(Category c) {
        return c==null?"":c.zh()+"/"+c.order()+"/"+(c.enabled()?1:0)+"/"+Integer.toHexString(c.hashCode());
    }

    int nextOrder(Kind kind) {
        return incrementExact(g.definitions.values().stream().filter(x->x.kind()==kind)
            .mapToInt(Definition::order).max().orElse(-1));
    }

    Result move(Admin a,UUID request,long revision,String id,int step) {
        return e.adminRun(a,request,"catalog.reorder",()->List.of(revision,id,step),p->{
            check(revision==g.revision,CONFLICT);
            var current=definition(id);
            var list=new ArrayList<>(sorted(current.kind(),"","",Sort.ORDER,true).toList());
            int at=list.indexOf(current);
            check((step==1 || step==-1) && at+step>=0 && at+step<list.size(),RANGE);
            Collections.swap(list,at,at+step);
            Map<String,Definition> next=new LinkedHashMap<>(g.definitions);
            for(int k=0;k<list.size();k++) {
                var d=list.get(k);
                next.put(d.id(),d.copy(d.id(),d.enabled(),k));
            }
            capacity(next,g.categories);
            p.writes.add(()->g.definitions.putAll(next));
            changed(a,p,id,""+at,""+(at+step));
        });
    }

    Result edit(Admin a, UUID request, long revision, Edit edit, String id, String arg) {
        return e.adminRun(a,request,"catalog."+String.valueOf(edit).toLowerCase(Locale.ROOT),() -> {
            identifier(id);
            check(edit != null && arg != null && arg.length() <= 150000,INVALID);
            return List.of(revision,id,arg);
        },p -> {
            check(revision == g.revision,CONFLICT);
            Definition old = g.definitions.get(id);
            if (edit == Edit.CREATE) check(old == null,DUPLICATE);
            else check(old != null,NOT_FOUND);
            Definition next;
            switch (edit) {
                case CREATE, UPDATE -> {
                    next = validate(ContentFile.parse(arg,Definition.class));
                    check(next.id().equals(id) && (old == null || old.kind() == next.kind()),CONTENT);
                }
                case DUPLICATE -> {
                    identifier(arg);
                    check(!g.definitions.containsKey(arg),DUPLICATE);
                    next = validate(old.copy(arg,false,old.order()));
                }
                case ENABLE -> next = validate(old.copy(id,true,old.order()));
                case DISABLE -> next = old.copy(id,false,old.order());
                case REORDER -> next = old.copy(id,old.enabled(),toIntExact(number(arg)));
                case DELETE -> {
                    check(arg.equals("confirm"),INVALID);
                    p.writes.add(() -> g.definitions.remove(id));
                    changed(a,p,id,old.kind().name(),"deleted");
                    return;
                }
                case RESET -> {
                    text(arg,64);
                    p.writes.add(() -> g.counters.keySet().removeIf(k -> k.startsWith(id+"|")));
                    changed(a,p,id,"counters",arg);
                    return;
                }
                default -> {
                    check(old.kind() == Kind.SYSTEM,CONTENT);
                    String[] parts = edit == Edit.UNLIMITED ? new String[]{"0",arg} : arg.split(" ",2);
                    check(parts.length == 2,INVALID);
                    text(parts[1],64);
                    Long value = g.stock.get(id);
                    long n = number(parts[0]);
                    check(value != null || edit == Edit.SET || edit == Edit.UNLIMITED,STOCK);
                    long updated = switch (edit) {
                        case ADD -> addExact(value,n);
                        case REMOVE -> subtractExact(value,n);
                        default -> n;
                    };
                    check(updated >= 0,STOCK);
                    check(edit == Edit.UNLIMITED || value != null || g.stock.size() < 4096,LIMIT);
                    p.writes.add(() -> {
                        if (edit == Edit.UNLIMITED) g.stock.remove(id);
                        else g.stock.put(id,updated);
                    });
                    changed(a,p,id,String.valueOf(value),(edit == Edit.UNLIMITED ? "inf" : updated)+"/"+parts[1]);
                    return;
                }
            }
            var all = new LinkedHashMap<>(g.definitions);
            Map<String,Category> categories=new LinkedHashMap<>(g.categories);
            Definition entry=Categories.migrate(categories,next);
            Category cat=categories.get(entry.category());
            if(edit==Edit.CREATE || edit==Edit.UPDATE)
                check(cat.enabled() || old!=null && old.category().equals(cat.id()),DISABLED);
            if(!g.categories.containsKey(cat.id())) categories.put(cat.id(),resolve(cat));
            all.put(entry.id(),entry);
            capacity(all,categories);
            p.writes.add(() -> {
                g.categories.putAll(categories);
                g.definitions.put(entry.id(),entry);
            });
            changed(a,p,next.id(),old == null ? "" : ""+old.price(),""+next.price());
        });
    }

    private long number(String input) {
        try { check(input.matches("[0-9]{1,19}"),RANGE); return Long.parseLong(input); }
        catch (NumberFormatException ex) { throw new Failure(OVERFLOW); }
    }

    Stream<Definition> sorted(Kind kind, String search, String category, Sort sort, boolean admin) {
        e.thread();
        String q = Gameplay.search(search);
        check(category != null && category.length() <= 48 && sort != null,INVALID);
        String filter=Categories.alias(g.categories,category);
        Comparator<Definition> by = switch (sort) {
            case ORDER -> Comparator.comparingInt(Definition::order);
            case PRICE -> Comparator.comparingLong(Definition::price);
            case NAME -> Comparator.comparing(x -> x.name().isEmpty() ? x.id() : x.name());
        };
        return g.definitions.values().stream().filter(x -> (admin || x.enabled()) && (kind == null || x.kind() == kind)
            && (category.isEmpty() || filter.equals(x.category()))
            && Gameplay.matches(q,x.id(),x.name(),x.description(),x.category())).sorted(by.thenComparing(Definition::id));
    }

    List<Definition> cycle() { return sorted(Kind.REWARD,"","",Sort.ORDER,false).toList(); }

    List<View> admin(Admin a, Kind kind, String search, int offset, int limit) {
        e.require(a);
        return sorted(kind,search,"",Sort.ORDER,true).skip(max(0,offset)).limit(page(limit))
            .map(d -> view(null,d)).toList();
    }

    View get(Admin a, String id) {
        e.require(a);
        return view(null,definition(id));
    }

    private Definition definition(String id) {
        Definition d = g.definitions.get(id);
        check(d != null,NOT_FOUND);
        return d;
    }

    List<View> browse(UUID player, Kind kind, String search, String category, Sort sort, int offset, int limit) {
        check(e.exists(player) && kind != null,NOT_FOUND);
        return sorted(kind,search,category,sort,false).skip(max(0,offset)).limit(page(limit))
            .map(d -> view(player,d)).toList();
    }

    private String counter(UUID player, Definition d) { return d.id()+"|"+player+"|"+d.period(); }

    private long used(UUID player, Definition d, String window) {
        Usage old = g.counters.get(counter(player,d));
        if (old == null) return 0;
        if (old.key().equals(window)) return old.used();
        // A backwards clock or zone shift cannot reopen a spent quota window.
        if (old.key().startsWith(d.period().name()+"/") && old.key().compareTo(window)>0) return d.limit();
        return 0;
    }

    View current(UUID player, Kind kind, String id) {
        check(e.exists(player),NOT_FOUND);
        Definition d = definition(id);
        check(d.kind() == kind && d.enabled(),DISABLED);
        return view(player,d);
    }

    View view(UUID player, Definition d) {
        Long stock = d.kind() == Kind.SYSTEM ? g.stock.get(d.id()) : null;
        long remaining = d.limit() == 0 ? Long.MAX_VALUE : max(0,d.limit()-used(player,d,e.settings.window(d.period()).key()));
        int owned = 0;
        boolean available = d.enabled() && remaining > 0 && (stock == null || stock > 0);
        if (player != null) {
            try {
                for (Stack stack : d.stacks()) game.items.storage.validate(stack.spec());
                if (d.kind() == Kind.BUYBACK) {
                    Stack stack = d.stacks().getFirst();
                    owned = game.items.count(player,stack.spec());
                    available &= owned >= stack.count() && e.canCredit(player,d.price());
                } else if (d.kind() == Kind.SYSTEM)
                    available &= e.balance(player).orElseThrow() >= d.price() && game.items.simulate(player,d.stacks()) == OK;
            } catch (Failure ex) { available = false; }
        }
        return new View(d,stock,remaining,owned,available,g.revision);
    }

    Result trade(UUID request, UUID player, Kind kind, String id, int units, long expected) {
        return game.run(request,player,kind == Kind.SYSTEM ? "system.buy" : "buyback.sell",p -> {
            check(kind == Kind.SYSTEM || kind == Kind.BUYBACK,INVALID);
            Definition d = definition(id);
            check(d.kind() == kind,NOT_FOUND);
            check(d.enabled(),DISABLED);
            check(expected == g.revision,CONFLICT);
            check(units > 0 && units <= game.policy().tradeUnits(),AMOUNT);
            Stack stack = d.stacks().getFirst();
            int count = multiplyExact(units,stack.count());
            long total = multiplyExact(d.price(),units);
            String window = e.settings.window(d.period()).key();
            long used = addExact(used(player,d,window),units);
            check(d.limit() == 0 || used <= d.limit(),QUOTA);
            String key = counter(player,d);
            check(g.counters.containsKey(key) || g.counters.size() < 100000,LIMIT);
            p.writes.add(() -> g.counters.put(key,new Usage(window,used)));
            Long stock = kind == Kind.SYSTEM ? g.stock.get(id) : null;
            if (kind == Kind.SYSTEM) {
                if (stock != null) {
                    check(stock >= units,STOCK);
                    p.writes.add(() -> { g.stock.put(id,stock-units); g.revision = p.sequence; });
                }
                p.post(player,-total,0,null,null);
                p.burn = total;
                p.items = game.give(p,player,stack.spec(),count,id);
            } else {
                p.items = game.take(player,stack.spec(),count);
                p.mint = total;
                p.post(player,total,0,null,null);
            }
            p.meta = Map.of("id",id,"units",""+units,kind == Kind.SYSTEM ? "stock" : "owned",
                kind == Kind.BUYBACK ? ""+(game.items.count(player,stack.spec())-count) : stock == null ? "inf" : ""+(stock-units),
                "remaining",d.limit() == 0 ? "inf" : ""+(d.limit()-used),
                "revision",""+(stock == null ? g.revision : p.sequence),"price",""+d.price());
            p.signal(id,units);
        },kind,id,units,expected);
    }
}
