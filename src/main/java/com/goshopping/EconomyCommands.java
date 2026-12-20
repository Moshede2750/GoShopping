package com.goshopping;

import com.goshopping.api.Economy.*;
import com.goshopping.api.Economy.Currency;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import java.util.*;
import java.util.function.*;
import static net.minecraft.commands.Commands.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class EconomyCommands {
    private static RequiredArgumentBuilder<CommandSourceStack,String> player() {
        return argument("player",StringArgumentType.word()).suggests((ctx,builder) -> {
            try {
                Engine e = GoShopping.engine(ctx.getSource().getServer());
                return SharedSuggestionProvider.suggest(e.state.accounts.values().stream().map(State.Account::name)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase()))
                    .distinct().limit(50),builder);
            } catch (Failure ex) { return builder.buildFuture(); }
        });
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("goshopping").executes(run(c -> c.say("help")));
        root.then(literal("menu").executes(c -> {
            Protocol.signal(c.getSource().getPlayerOrException(),Protocol.Op.OPEN);
            return 1;
        }));
        root.then(literal("balance").executes(run(c -> c.balance(c.self())))
            .then(player().requires(s -> s.hasPermission(2)).executes(run(c -> {
                c.e.require(c.admin);
                c.balance(c.target());
            }))));
        root.then(literal("pay").then(player().then(argument("amount",StringArgumentType.word())
            .executes(run(Call::pay)))));
        root.then(literal("claim").executes(run(Call::claim)));
        var admin = literal("admin").requires(s -> s.hasPermission(2));
        for (Engine.Edit edit : Engine.Edit.values()) {
            admin.then(literal(edit.name().toLowerCase(Locale.ROOT)).then(player()
                .then(argument("amount",StringArgumentType.word()).executes(run(c -> {
                    UUID id = c.target();
                    c.accept(c.e.edit(c.admin,c.request,edit,id,c.amount()));
                    c.balance(id);
                })))));
        }
        admin.then(literal("reconcile").executes(run(c -> {
            var t = c.e.reconcile(c.admin);
            c.say("totals",t.balances().toString(),t.held().toString(),t.minted(),t.burned(),t.discrepancy().toString());
            c.say("escrows",t.requests().toString(),t.escrowItems(),t.pendingItems());
        })));
        admin.then(literal("ledger").then(player().executes(run(c -> c.ledger(0)))
            .then(argument("before",LongArgumentType.longArg(1)).executes(run(c -> c.ledger(c.cursor()))))));
        admin.then(literal("audit").executes(run(c -> c.audit(0)))
            .then(argument("before",LongArgumentType.longArg(1)).executes(run(c -> c.audit(c.cursor())))));
        var holds = literal("holds").then(literal("list").executes(run(c -> c.inspect(null,0)))
            .then(argument("offset",IntegerArgumentType.integer(0,16384)).executes(run(c ->
                c.inspect(null,IntegerArgumentType.getInteger(c.ctx,"offset"))))));
        holds.then(literal("show").then(argument("id",StringArgumentType.greedyString())
            .executes(run(c -> c.inspect(c.key(),0)))));
        holds.then(literal("release").then(argument("id",StringArgumentType.greedyString())
            .executes(run(c -> {
                Result result = c.accept(c.e.recover(c.admin,c.request,c.key()));
                c.say("released",c.key().toString(),c.money(Long.parseLong(result.before())));
            }))));
        admin.then(holds);
        var settings = literal("settings");
        settings.then(literal("get").then(setting().executes(run(c ->
            c.say("get",c.str("key"),c.e.settings.get(c.admin,c.str("key")),c.e.state.revision)))));
        settings.then(literal("set").then(setting().then(argument("value",StringArgumentType.greedyString())
            .executes(run(c -> {
                Result r = c.accept(c.e.settings.set(c.admin,c.request,c.e.state.revision,c.str("key"),c.str("value")));
                c.say("set",c.str("key"),r.before(),r.after(),c.e.state.revision);
            })))));
        settings.then(literal("export").executes(run(c -> {
            c.accept(c.e.settings.exportFile(c.admin,c.request));
            c.say("export",c.e.state.revision);
        })));
        settings.then(literal("import").executes(run(c -> {
            Result r = c.accept(c.e.settings.importFile(c.admin,c.request));
            c.say("import",r.before(),r.after());
        })));
        for (String branch : List.of("catalog","shops","listings","requests","reports","moderate","review",
                "expire","pending","retry","purge","sweep","overview","reserves","trusted","spec","configure")) {
            admin.then(literal(branch).executes(run(c -> new OperatorCommands(c).execute(branch,"")))
                .then(argument("input",StringArgumentType.greedyString())
                    .executes(run(c -> new OperatorCommands(c).execute(branch,c.str("input"))))));
        }
        dispatcher.register(root.then(admin.then(settings)));
    }

    private static RequiredArgumentBuilder<CommandSourceStack,String> setting() {
        return argument("key",StringArgumentType.word()).suggests((ctx,builder) -> {
            try {
                return SharedSuggestionProvider.suggest(GoShopping.engine(ctx.getSource().getServer()).settings.keys(),builder);
            } catch (Failure ex) { return builder.buildFuture(); }
        });
    }

    private static Command<CommandSourceStack> run(Consumer<Call> action) {
        return ctx -> {
            try {
                action.accept(new Call(ctx));
                return 1;
            } catch (Failure ex) {
                ctx.getSource().sendFailure(Component.translatable("goshopping.error."+ex.code.name().toLowerCase(Locale.ROOT)));
                return 0;
            }
        };
    }

    static final class Call {
        final CommandContext<CommandSourceStack> ctx;
        final CommandSourceStack source;
        final Engine e;
        final Admin admin;
        final UUID request = UUID.randomUUID();

        Call(CommandContext<CommandSourceStack> ctx) {
            this.ctx = ctx;
            source = ctx.getSource();
            e = GoShopping.engine(source.getServer());
            String actor = source.getEntity() == null ? source.getTextName() : source.getEntity().getUUID().toString();
            admin = new Admin(actor,() -> source.hasPermission(2));
            e.throttle("command/"+actor);
        }

        void say(String key, Object... args) {
            source.sendSuccess(() -> Component.translatable("goshopping."+key,args),false);
        }

        String str(String arg) { return StringArgumentType.getString(ctx,arg); }
        long cursor() { return LongArgumentType.getLong(ctx,"before"); }

        UUID self() {
            check(source.getPlayer() != null,FORBIDDEN);
            return source.getPlayer().getUUID();
        }

        UUID target() { return e.resolve(str("player")); }

        Result accept(Result result) {
            check(result.ok(),result.code());
            return result;
        }

        long amount() {
            String value = str("amount");
            check(value.length() <= 19 && value.matches("[0-9]+"), AMOUNT);
            try { return Long.parseLong(value); }
            catch (NumberFormatException ex) { throw new Failure(AMOUNT); }
        }

        Key key() {
            String[] parts = str("id").split(":",-1);
            check(parts.length == 2 && parts[1].length() == 36,INVALID);
            try { return new Key(parts[0],UUID.fromString(parts[1])); }
            catch (IllegalArgumentException ex) { throw new Failure(INVALID); }
        }

        Component money(long amount) {
            Currency currency = e.currency();
            return Component.translatable("goshopping.currency",currency.number(amount),currency.symbol(),
                currency.name(amount,false),currency.name(amount,true));
        }

        void balance(UUID id) {
            long value = e.balance(id).orElseThrow(() -> new Failure(NOT_FOUND));
            say("balance",e.state.accounts.get(id).name(),money(value));
        }

        void pay() {
            UUID from = self(), to = target();
            long amount = amount();
            accept(e.transfer(request,from,to,amount,"goshopping:pay",Map.of()));
            say("paid",e.state.accounts.get(to).name(),money(amount));
        }

        void claim() {
            Items items = GoShopping.items(source.getServer());
            Result r = accept(items.claim(request,self(),null));
            say("claimed",r.count(),items.inbox(self()).size());
        }

        void inspect(Key key, int offset) {
            Result r = accept(e.inspect(admin,request,key,offset));
            if (r.holds().isEmpty()) say("empty");
            for (Hold h : r.holds()) say("hold",h.key().toString(),h.owner().toString(),h.purpose(),
                money(h.remaining()),money(h.captured()),money(h.released()),h.expires(),
                Component.translatable("goshopping.status."+h.status().name().toLowerCase(Locale.ROOT)));
        }

        void ledger(long cursor) {
            e.require(admin);
            UUID id = target();
            var rows = e.history(id,cursor,10);
            if (rows.isEmpty()) say("empty");
            for (Transaction tx : rows) {
                long delta = 0, held = 0;
                for (Entry entry : tx.entries()) if (id.equals(entry.player())) {
                    delta = Math.addExact(delta,entry.delta());
                    held = Math.addExact(held,entry.escrowDelta());
                }
                say("ledger",tx.sequence(),tx.time(),tx.type(),money(delta),money(held),tx.id().toString());
            }
        }

        void audit(long cursor) {
            var rows = e.audits(admin,cursor,10);
            if (rows.isEmpty()) say("empty");
            for (var a : rows) say("audit",a.sequence(),a.time(),a.actor(),a.action(),a.target(),a.before(),a.after());
        }
    }
}
