package com.goshopping;

import java.util.*;
import java.util.function.Consumer;
import com.goshopping.api.Economy.Result;
import com.goshopping.Items.Spec;
import com.goshopping.Items.Stack;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class Gameplay {
    final Engine e;
    final Items items;
    final GameData g;
    final Catalog catalog;
    final Market market;
    final Operations ops;
    final CheckIn checkIn;
    final Gateway gateway;

    Gameplay(Engine e, Items items) {
        this.e = e;
        this.items = items;
        g = e.state.game;
        catalog = new Catalog(this);
        market = new Market(this);
        ops = new Operations(this);
        checkIn = new CheckIn(this);
        gateway = new Gateway(this);
    }

    Policy policy() { return e.settings.current().policy(); }

    Result run(UUID request, UUID player, String action, Consumer<Engine.Plan> body, Object... args) {
        return e.run(request,action,"player/"+player,() -> {
            check(player != null,INVALID);
            for (Object arg : args) {
                check(arg != null,INVALID);
                if (arg instanceof String s) check(s.length() <= 2048,LONG_TEXT);
            }
            return List.of(args);
        },p -> {
            p.account(player);
            check(items.storage.online(player),OFFLINE);
            body.accept(p);
            if (p.entries.isEmpty() && !action.startsWith("report.")) p.post(player,0,0,null,null);
        });
    }

    static String search(String value) {
        check(value != null && value.length() <= 128,INVALID);
        return value.strip().toLowerCase(Locale.ROOT);
    }

    static boolean matches(String query, Object... fields) {
        if (query.isEmpty()) return true;
        for (Object field : fields)
            if (String.valueOf(field).toLowerCase(Locale.ROOT).contains(query)) return true;
        return false;
    }

    Items.Change take(UUID player, Spec item, int quantity) {
        check(items.count(player,item) >= quantity,MISSING_ITEMS);
        return items.take(player,item,quantity);
    }

    Items.Change give(Engine.Plan p, UUID player, Spec spec, int count, String source) {
        check(count > 0 && count <= 64*spec.max(),LIMIT);
        List<Stack> stacks = new ArrayList<>();
        for (int n = count; n > 0; n -= spec.max()) stacks.add(new Stack(spec,Math.min(n,spec.max())));
        return items.prepare(player,stacks,p.type,source,p.now);
    }

    void notice(Engine.Plan p, UUID player, String type, Map<String,String> params) {
        metadata(params);
        List<Notice> list = new ArrayList<>(g.notices.getOrDefault(player,List.of()));
        while (list.size() >= policy().notifications()) {
            Notice oldest = list.stream().filter(Notice::read).findFirst().orElse(list.getFirst());
            list.remove(oldest);
        }
        list.add(new Notice(UUID.randomUUID(),p.now,type,params,false));
        var next = List.copyOf(list);
        p.writes.add(() -> g.notices.put(player,next));
    }

    List<Notice> notices(UUID player, int offset, int limit) {
        e.thread();
        return g.notices.getOrDefault(player,List.of()).reversed().stream()
            .skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    long unread(UUID player) {
        e.thread();
        return g.notices.getOrDefault(player,List.of()).stream().filter(n -> !n.read()).count();
    }

    Result read(UUID request, UUID player, UUID one) {
        return run(request,player,"notice.read",p -> {
            var rows = g.notices.getOrDefault(player,List.of());
            check(one == null || rows.stream().anyMatch(x -> x.id().equals(one)),NOT_FOUND);
            var next = rows.stream().map(n -> one == null || n.id().equals(one)
                ? new Notice(n.id(),n.time(),n.type(),n.params(),true) : n).toList();
            p.writes.add(() -> g.notices.put(player,next));
            p.signal(player,one == null ? "all" : one);
        },String.valueOf(one));
    }
}
