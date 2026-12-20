package com.goshopping;

import java.nio.file.*;
import java.time.Clock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import com.goshopping.api.*;
import static com.goshopping.api.Economy.Code.UNAVAILABLE;

/** Common entry point. One live service per logical server. */
@Mod("goshopping")
public final class GoShopping {
    private static final String DATA = "goshopping";
    private static volatile Session live;
    private record Session(MinecraftServer server, Engine engine, Items items, Gameplay game) {}

    /** Register logical server listeners on both distributions. */
    public GoShopping(net.neoforged.bus.api.IEventBus modBus) {
        modBus.addListener(Protocol::register);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((RegisterCommandsEvent e) -> EconomyCommands.register(e.getDispatcher()));
        bus.addListener(this::start);
        bus.addListener(this::login);
        bus.addListener(this::logout);
        bus.addListener(this::tick);
        bus.addListener((ServerStoppingEvent e) -> {
            if (live != null && e.getServer() == live.server()) live = null;
        });
    }

    /** Server-thread lookup for the public API. */
    public static Economy economy(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Expected server thread");
        Session s = live;
        if (s == null || s.server() != server) throw new IllegalStateException("Economy unavailable");
        return s.engine();
    }

    static Engine engine(MinecraftServer server) {
        Rules.check(live != null && live.server() == server,UNAVAILABLE);
        return (Engine)economy(server);
    }

    static Items items(MinecraftServer server) {
        engine(server);
        return live.items();
    }

    static Gameplay game(MinecraftServer server) {
        engine(server);
        return live.game();
    }

    /** Immutable public offers, filtered by current server visibility. */
    public static MarketView market(MinecraftServer server) {
        Gameplay game = game(server);
        return new MarketView() {
            public java.util.List<Offer> listings(java.util.UUID seller, int offset, int limit) {
                game.e.thread();
                long now = game.e.clock.millis();
                return game.g.listings.values().stream().filter(x -> x.seller().equals(seller) && game.market.visible(x,now))
                    .skip(Math.max(0,offset)).limit(Rules.page(limit)).map(x -> new Offer(x.id(),x.seller(),x.label(),
                        x.item().encoded(),x.item().max(),x.price(),x.quantity(),x.expires(),x.revision())).toList();
            }
            public java.util.List<Offer> requests(String search, int offset, int limit) {
                return game.market.orders(null,false,search,Market.Sort.NEWEST,offset,limit).stream()
                    .map(row -> row.order()).map(x -> new Offer(x.id(),x.requester(),x.label(),x.item().encoded(),
                        x.item().max(),x.price(),x.quantity(),x.expires(),x.revision())).toList();
            }
        };
    }

    private void start(ServerStartingEvent event) {
        var server = event.getServer();
        var root = server.getWorldPath(LevelResource.ROOT);
        Path file = root.resolve("data").resolve(DATA+".dat");
        var factory = new SavedData.Factory<WorldData>(() ->
            new WorldData(Files.notExists(file) ? new State() : null),WorldData::load);
        WorldData world = server.overworld().getDataStorage().computeIfAbsent(factory,DATA);
        if (world.state == null) {
            Engine.LOG.error("Economy unavailable. Check and restore {} from backup",file);
            return;
        }
        Engine engine = new Engine(world.state,root,Clock.systemUTC(),
            () -> server.isSameThread() && live != null && live.server() == server,
            world::setDirty, result -> NeoForge.EVENT_BUS.post(new TransactionEvent(server,result)));
        try {
            engine.checkCapacity(world.state.settings);
            Items items = new Items(engine,new PlayerStorage(server));
            boolean migrate = !world.state.game.initialized;
            Gameplay game = new Gameplay(engine,items);
            engine.changes = change -> NeoForge.EVENT_BUS.post(new GameplayEvent(server,change));
            live = new Session(server,engine,items,game);
            if (migrate) world.setDirty();
            Engine.LOG.info("Go Shopping ready with {} accounts and {} retained holds",
                world.state.accounts.size(),world.state.holds.size());
        } catch (RuntimeException ex) {
            Engine.LOG.error("Cannot initialize world economy. Retaining original file",ex);
        }
    }

    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && live != null) {
            var result = engine(player.server).join(player.getUUID(),player.getGameProfile().getName());
            if (result.ok()) live.game().market.login(player.getUUID());
            if (!result.ok()) Engine.LOG.warn("Account opening failed for {} with {}",player.getUUID(),result.code());
        }
    }

    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && live != null) {
            live.game.gateway.logout(player.getUUID());
            engine(player.server).seen(player.getUUID(),player.getGameProfile().getName(),0);
        }
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (live == null || server != live.server()) return;
        Engine engine = live.engine();
        if (live.game.gateway.changed())
            server.getPlayerList().getPlayers().forEach(p -> Protocol.signal(p,Protocol.Op.INVALIDATE));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if(server.getTickCount()%20==0) {
                var change=live.game.gateway.permissionChange(p.getUUID(),p.hasPermissions(2));
                if(change!=null) Protocol.signal(p,change);
            }
            engine.seen(p.getUUID(),p.getGameProfile().getName(),1);
        }
        if (server.getTickCount() % 20 == 0) engine.sweep();
        if (server.getTickCount() % live.game().policy().sweepTicks() == 0) live.game().market.sweep();
    }
}
