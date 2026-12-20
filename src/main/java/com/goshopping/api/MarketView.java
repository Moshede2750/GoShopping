package com.goshopping.api;

import com.goshopping.GoShopping;
import java.util.*;
import net.minecraft.server.MinecraftServer;

/** Public market discovery on the live logical server thread. No hidden records or reports. */
public interface MarketView {
    /** An offer to sell or buy exact items. Prices exclude fees. */
    record Offer(UUID id, UUID owner, String itemLabel, String encodedItem, int stackLimit,
                 long unitPrice, int remaining, long expires, long revision) {}

    /** Get the current public read service. */
    static MarketView of(MinecraftServer server) { return GoShopping.market(server); }

    /** Find visible listings of one seller, up to 50 at a time. */
    List<Offer> listings(UUID seller, int offset, int limit);

    /** Find active requests matching a name or item, with at most 128 query characters. */
    List<Offer> requests(String search, int offset, int limit);
}
