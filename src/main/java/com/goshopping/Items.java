package com.goshopping;

import java.util.*;
import com.goshopping.State.Claim;
import com.goshopping.api.Economy.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.Rules.*;

final class Items {
    record Spec(String encoded, int max) {
        Spec {
            check(encoded != null && !encoded.isBlank() && encoded.length() <= 8192 && max >= 1 && max <= 99,ITEM);
        }
    }
    record Stack(Spec spec, int count) {
        Stack { check(spec != null && count > 0 && count <= spec.max(),ITEM); }
    }

    interface Storage {
        // Zero slots means offline. Null identifies a free slot.
        Stack[] read(UUID player);
        void validate(Spec spec);
        default String label(Spec spec) { validate(spec); return spec.encoded(); }
        default String category(String label) { return "other"; }
        default Spec resolve(String id) { return new Spec(id,64); }
        default boolean online(UUID player) { return read(player).length > 0; }
        default void pair(Change first, Change second) {
            first.write();
            try { second.write(); }
            catch (RuntimeException ex) {
                replace(first.player,first.after,first.before);
                throw ex;
            }
        }
        boolean same(Spec left, Spec right);
        void replace(UUID player, Stack[] expected, Stack[] next);
    }

    record Change(Storage storage, UUID player, Stack[] before, Stack[] after, List<Claim> inbox, int count) {
        void write() {
            if (!Arrays.equals(before,after)) storage.replace(player,before,after);
        }
        void install(Engine engine) {
            int old = engine.state.inbox.getOrDefault(player,List.of()).size();
            engine.claimCount += inbox.size() - old;
            if (inbox.isEmpty()) engine.state.inbox.remove(player);
            else engine.state.inbox.put(player,inbox);
        }
    }

    private final Engine engine;
    final Storage storage;

    Items(Engine engine, Storage storage) { this.engine = engine; this.storage = storage; }

    List<Claim> inbox(UUID player) {
        check(engine.exists(player),NOT_FOUND);
        return engine.state.inbox.getOrDefault(player,List.of());
    }

    List<Claim> list(UUID player, int offset, int limit) {
        return inbox(player).stream().skip(Math.max(0,offset)).limit(page(limit)).toList();
    }

    int count(UUID player, Spec spec) {
        check(engine.exists(player),NOT_FOUND);
        storage.validate(spec);
        return Arrays.stream(storage.read(player)).filter(s -> s != null && storage.same(spec,s.spec()))
            .mapToInt(Stack::count).sum();
    }

    boolean canRemove(UUID player, Spec spec, int quantity) {
        engine.thread();
        return quantity > 0 && count(player,spec) >= quantity;
    }

    Result remove(UUID request, UUID player, Spec spec, int quantity) {
        return engine.run(request,"items.remove","items/"+player,() -> List.of(player,spec,quantity),p -> {
            p.items = take(player,spec,quantity);
        });
    }

    Change take(UUID player, Spec spec, int quantity) {
        check(quantity > 0,AMOUNT);
        List<Claim> claims = inbox(player);
        storage.validate(spec);
        Stack[] before = storage.read(player), next = before.clone();
        check(next.length > 0,OFFLINE);
        int left = quantity;
        for (int i=0; i<next.length && left>0; i++) {
            Stack s = next[i];
            if (s == null || !storage.same(spec,s.spec())) continue;
            int taken = Math.min(s.count(),left);
            next[i] = taken == s.count() ? null : new Stack(s.spec(),s.count()-taken);
            left -= taken;
        }
        check(left == 0,ITEM);
        return new Change(storage,player,before,next,claims,quantity);
    }

    private int insert(Stack[] slots, Stack stack) {
        storage.validate(stack.spec());
        int left = stack.count();
        for (int i=0; i<slots.length && left>0; i++) {
            Stack old = slots[i];
            if (old == null || !storage.same(old.spec(),stack.spec())) continue;
            int add = Math.min(old.spec().max()-old.count(),left);
            slots[i] = new Stack(old.spec(),old.count()+add);
            left -= add;
        }
        for (int i=0; i<slots.length && left>0; i++) {
            if (slots[i] == null) {
                slots[i] = new Stack(stack.spec(),left);
                left = 0;
            }
        }
        return left;
    }

    private void bounds(List<Stack> stacks) {
        check(stacks != null && !stacks.isEmpty() && stacks.size() <= 64 && stacks.stream().allMatch(Objects::nonNull),ITEM);
    }

    Code simulate(UUID player, List<Stack> stacks) {
        engine.thread();
        try {
            prepare(player,stacks,"simulation","capacity",engine.clock.millis());
            return OK;
        } catch (Failure ex) { return ex.code; }
    }

    Change prepare(UUID player, List<Stack> stacks, String source, String description, long now) {
        bounds(stacks);
        text(source,48);
        text(description,96);
        List<Claim> old = inbox(player);
        List<Claim> claims = new ArrayList<>(old);
        Stack[] before = storage.read(player), next = before.clone();
        int count = 0;
        for (Stack stack : stacks) {
            count += stack.count();
            int left = insert(next,stack);
            if (left == 0) continue;
            check(claims.size() < engine.settings.current().inboxSize()
                && engine.claimCount + claims.size() - old.size() < 16384,FULL);
            claims.add(new Claim(UUID.randomUUID(),player,now,source,description,new Stack(stack.spec(),left)));
        }
        return new Change(storage,player,before,next,List.copyOf(claims),count);
    }

    Result deliver(UUID request, UUID player, List<Stack> stacks, String source, String description) {
        return engine.run(request,"items.deliver","items/"+player,() -> {
            bounds(stacks);
            text(source,48);
            text(description,96);
            return List.of(player,stacks,source,description);
        }, p -> p.items = prepare(player,stacks,source,description,p.now));
    }

    Result claim(UUID request, UUID player, UUID one) {
        return engine.run(request,"items.claim","items/"+player,() -> List.of(player,String.valueOf(one)),p -> {
            List<Claim> old = inbox(player);
            List<Claim> kept = new ArrayList<>();
            Stack[] before = storage.read(player), next = before.clone();
            check(next.length > 0,OFFLINE);
            int count = 0;
            for (Claim claim : old) {
                if (one == null || one.equals(claim.id())) {
                    Stack[] trial = next.clone();
                    try {
                        if (insert(trial,claim.stack()) == 0) {
                            next = trial;
                            count++;
                            continue;
                        }
                    } catch (Failure ex) {
                        if (one != null || ex.code != ITEM) throw ex;
                        Engine.LOG.warn("Keeping unreadable claim {}",claim.id());
                    }
                    check(one == null,FULL);
                }
                kept.add(claim);
            }
            check(one == null || count == 1,NOT_FOUND);
            p.items = new Change(storage,player,before,next,List.copyOf(kept),count);
        });
    }
}
