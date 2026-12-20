package com.goshopping.api;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;

/** Non-cancellable committed gameplay change. Report changes omit submitter and private text. */
public final class GameplayEvent extends Event {
    private final MinecraftServer server;
    private final Change change;

    /** Stable operation, affected record, related target or status and ledger sequence. */
    public record Change(String action, String id, String detail, long sequence) {}

    /** Constructed by the logical server after commit. */
    public GameplayEvent(MinecraftServer server, Change change) {
        this.server = server;
        this.change = change;
    }

    /** Owning server. */
    public MinecraftServer server() { return server; }
    /** Detached, bounded identifiers. */
    public Change change() { return change; }
}
