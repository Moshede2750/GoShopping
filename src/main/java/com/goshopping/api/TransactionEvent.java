package com.goshopping.api;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;

/** Non-cancellable server bus notification, dispatched once after a successful money commit. */
public final class TransactionEvent extends Event {
    private final MinecraftServer server;
    private final Economy.Result result;

    /** Created by Go Shopping after committing the ledger group. */
    public TransactionEvent(MinecraftServer server, Economy.Result result) {
        this.server = server;
        this.result = result;
    }

    /** Server owning the transaction. */
    public MinecraftServer server() { return server; }
    /** Immutable committed changes. */
    public Economy.Result result() { return result; }
}
