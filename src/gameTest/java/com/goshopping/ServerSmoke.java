package com.goshopping;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import com.goshopping.api.Economy;

/** Exercises real registry codecs and the common entry point on NeoForge's test server. */
@GameTestHolder
@PrefixGameTestTemplate(false)
public final class ServerSmoke {
    @SuppressWarnings("removal") // 1.21.1 GameTestHelper creates an embedded server connection.
    @GameTest(template="bastion/blocks/air")
    public static void economy(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var api = Economy.of(server);
        var engine = GoShopping.engine(server);
        var dispatcher = server.getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("goshopping");
        helper.assertTrue(root != null && root.getChild("menu") != null && root.getChild("claim") != null,"Command tree");
        var stack = new ItemStack(net.minecraft.world.item.Items.APPLE,5);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal("Orchard"));
        var encoded = PlayerStorage.encode(stack,level.registryAccess());
        helper.assertTrue(ItemStack.isSameItemSameComponents(stack,
            PlayerStorage.decode(encoded.spec(),level.registryAccess())),"Component round trip");
        var categories=new PlayerStorage(server);
        for(var pair:Map.of("redstone","other","redstone_block","blocks","oak_log","blocks","apple","food",
                "bread","food","diamond_pickaxe","gear","iron_chestplate","gear","diamond","other").entrySet()) {
            var sample=PlayerStorage.decode(categories.resolve("minecraft:"+pair.getKey()),level.registryAccess());
            sample.set(DataComponents.CUSTOM_NAME,Component.literal("Renamed"));
            helper.assertTrue(categories.category(categories.label(PlayerStorage.encode(sample,level.registryAccess()).spec()))
                .equals(pair.getValue()),"Registry category "+pair.getKey());
        }
        // The test server reuses its world but assigns a fresh UUID to every mock login.
        for (var old : List.copyOf(engine.state.accounts.keySet())) {
            if (Set.of("Smoke","test-mock-player").contains(engine.state.accounts.get(old).name()))
                engine.seen(old,old.toString(),0);
        }
        var id = UUID.randomUUID();
        helper.assertTrue(engine.join(id,"Smoke").ok() && api.exists(id),"Account creation");
        var items = GoShopping.items(server);
        helper.assertTrue(items.deliver(UUID.randomUUID(),id,List.of(encoded),"test","apple").ok()
            && items.list(id,0,1).getFirst().stack().equals(encoded),"Offline inbox");
        var player = helper.makeMockServerPlayerInLevel();
        var online = player.getUUID();
        helper.assertTrue(api.exists(online),"Login event created account");
        try {
            var console = server.createCommandSourceStack().withPermission(2);
            var source = player.createCommandSourceStack().withPermission(0);
            helper.assertTrue(!root.getChild("admin").canUse(source),"Vanilla permission gate");
            helper.assertTrue(dispatcher.execute("goshopping admin give test-mock-player 123",console) == 1,
                "Operator give");
            helper.assertTrue(dispatcher.execute("goshopping pay Smoke 23",source) == 1
                && api.balance(online).orElseThrow() == 100,"Player payment");
            var hold = api.hold(UUID.randomUUID(),"fixture",online,45,"test",Map.of(),0);
            helper.assertTrue(hold.ok() && dispatcher.execute("goshopping admin holds release "
                + hold.holds().getFirst().key(),console) == 1 && api.balance(online).orElseThrow() == 100,"Recovery");
            var inv = player.getInventory();
            for (int i=0; i<36; i++) inv.items.set(i,stack.copyWithCount(64));
            helper.assertTrue(items.deliver(UUID.randomUUID(),online,List.of(encoded),"test","apple").ok()
                && items.inbox(online).size() == 1,"Full inventory");
            inv.items.set(1,ItemStack.EMPTY);
            helper.assertTrue(dispatcher.execute("goshopping claim",source) == 1 && items.inbox(online).isEmpty()
                && ItemStack.matches(stack,inv.items.get(1)),"Claim named stack");
            helper.assertTrue(items.remove(UUID.randomUUID(),online,encoded.spec(),65).ok()
                && items.count(online,encoded.spec()) == 35*64+5-65,"Real slot removal");
            var game = GoShopping.game(server);
            var editor=new Admin("fixture",()->true);
            String group="test:icons";
            helper.assertTrue(game.catalog.category(editor,UUID.randomUUID(),game.g.revision,Catalog.Operation.CREATE,
                group,"Orchard apples","果园苹果",encoded.spec(),true).ok(),"Category create");
            var copy=new GameData();
            GameCodec.load(GameCodec.save(game.g),copy);
            helper.assertTrue(ItemStack.isSameItemSameComponents(stack,PlayerStorage.decode(
                copy.categories.get(group).icon(),level.registryAccess())),"Stored category icon components");
            helper.assertTrue(game.catalog.category(editor,UUID.randomUUID(),game.g.revision,Catalog.Operation.DELETE,
                group,"","",null,false).ok(),"Unused category delete");
            var query = new Protocol.Request(Protocol.VERSION,UUID.randomUUID(),Protocol.Op.HOME,
                Protocol.ZERO,0,0,Protocol.Query.FIRST,Protocol.Intent.NONE);
            var response = game.gateway.handle(query,online,new Admin("mock",() -> source.hasPermission(2)));
            helper.assertTrue(response.code()==Economy.Code.OK &&
                !SettingsService.JSON.fromJson(response.body(),Protocol.Page.class).info().admin(),"Server UI projection");
            helper.assertTrue(dispatcher.execute("goshopping admin overview",console) == 1
                && dispatcher.execute("goshopping admin catalog list system 0",console) == 1,"Gameplay commands");
            String offer = "test:orchard";
            var def = new GameData.Definition(offer,GameData.Kind.BUYBACK,"Orchard","","test",0,true,
                7,0,Periods.DAY,List.of(encoded));
            String create = "goshopping admin catalog create "+game.g.revision+" "+offer+" "+SettingsService.JSON.toJson(def);
            helper.assertTrue(dispatcher.execute(create,console) == 1,"Live component offer");
            helper.assertTrue(game.catalog.trade(UUID.randomUUID(),online,GameData.Kind.BUYBACK,offer,1,game.g.revision).ok()
                && api.balance(online).orElseThrow() == 107,"Component buyback");
            helper.assertTrue(dispatcher.execute("goshopping admin catalog delete "+game.g.revision+" "+offer+" confirm",console) == 1,
                "Confirmed delete");
            helper.assertTrue(game.catalog.trade(UUID.randomUUID(),online,GameData.Kind.SYSTEM,"goshopping:bread",1,
                game.g.revision).ok() && api.balance(online).orElseThrow() == 102,"System purchase");
            helper.assertTrue(game.checkIn.claim(UUID.randomUUID(),online).ok(),"Daily reward");
            var shop = game.market.saveShop(UUID.randomUUID(),online,null,0,"Orchard","",encoded.spec(),true);
            helper.assertTrue(shop.ok(),"Shop creation");
            var shopId = UUID.fromString(shop.transaction().metadata().get("id"));
            var listing = game.market.list(UUID.randomUUID(),online,shopId,encoded.spec(),2,4);
            helper.assertTrue(listing.ok() && com.goshopping.api.MarketView.of(server).listings(online,0,10).size() == 1,
                "Public market");
            var listingId = UUID.fromString(listing.transaction().metadata().get("id"));
            helper.assertTrue(dispatcher.execute("goshopping admin moderate hide "+listingId+" "+
                listing.transaction().sequence()+" review",console) == 1
                && com.goshopping.api.MarketView.of(server).listings(online,0,10).isEmpty(),"Moderation lock");
            helper.assertTrue(dispatcher.execute("goshopping admin moderate remove "+listingId+" "+
                game.market.listing(listingId).revision()+" confirm reviewed",console) == 1,"Escrow return");
            var samples=Map.of("food","apple","gear","diamond_pickaxe","blocks","redstone_block","other","redstone");
            var lots=new HashMap<String,UUID>();
            var orders=new HashMap<String,UUID>();
            for(var pair:samples.entrySet()) {
                var item=PlayerStorage.decode(categories.resolve("minecraft:"+pair.getValue()),level.registryAccess());
                item.set(DataComponents.CUSTOM_NAME,Component.literal("Category test"));
                inv.items.set(0,item);
                var spec=PlayerStorage.encode(item,level.registryAccess()).spec();
                var lot=game.market.list(UUID.randomUUID(),online,shopId,spec,1,2);
                var order=game.market.request(UUID.randomUUID(),online,spec,1,2);
                helper.assertTrue(lot.ok() && order.ok(),"Category fixtures "+lot.code()+" "+order.code());
                lots.put(pair.getKey(),UUID.fromString(lot.transaction().metadata().get("id")));
                orders.put(pair.getKey(),UUID.fromString(order.transaction().metadata().get("id")));
            }
            try {
                for(String category:samples.keySet()) {
                    for(var op:List.of(Protocol.Op.MARKET,Protocol.Op.REQUESTS)) {
                        var ask=new Protocol.Request(Protocol.VERSION,UUID.randomUUID(),op,Protocol.ZERO,0,0,
                            new Protocol.Query(0,0,player.getGameProfile().getName(),category),Protocol.Intent.NONE);
                        var result=game.gateway.handle(ask,online,new Admin("mock",()->false));
                        helper.assertTrue(result.code()==Economy.Code.OK,"Category query "+op+" "+result.code());
                        var page=SettingsService.JSON.fromJson(result.body(),Protocol.Page.class);
                        helper.assertTrue(page.rows().size()==1 && !page.more(),"Category count "+op+" "+category);
                        boolean selected=op==Protocol.Op.MARKET
                            ? page.rowsAs(Market.Card.class).getFirst().listing().id().equals(lots.get(category))
                            : page.rowsAs(Protocol.Wanted.class).getFirst().offer().order().id().equals(orders.get(category));
                        helper.assertTrue(selected,"Category result "+op+" "+category);
                    }
                }
            } finally {
                // This one-tick fixture tears down eight escrows after exercising the normal player budget.
                var admin=new Admin("GameTest",()->true);
                String budget=Integer.toString(engine.settings.current().requestsPerSecond());
                helper.assertTrue(engine.settings.set(admin,UUID.randomUUID(),engine.state.revision,
                    "requestsPerSecond","64").ok(),"Test teardown budget");
                try {
                    for(UUID lot:lots.values()) helper.assertTrue(game.market.edit(UUID.randomUUID(),online,lot,
                        game.market.listing(lot).revision(),Market.Edit.REMOVE,0).ok(),"Recover lot");
                    for(UUID order:orders.values()) helper.assertTrue(game.market.cancel(UUID.randomUUID(),online,order,
                        game.g.orders.get(order).revision()).ok(),"Refund order");
                } finally {
                    helper.assertTrue(engine.settings.set(admin,UUID.randomUUID(),engine.state.revision,
                        "requestsPerSecond",budget).ok(),"Restore player rate limit");
                }
            }
            helper.assertTrue(dispatcher.execute("goshopping admin reconcile",console) == 1,"Reconciliation");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            helper.fail(ex.getMessage());
        }
        helper.succeed();
    }
}
