package com.goshopping;

import java.util.*;
import com.goshopping.api.Economy.Result;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.SettingsService.JSON;

final class OperatorCommands {
    private final EconomyCommands.Call c;
    private final Gameplay game;
    private final Admin admin;
    private final UUID request;
    private String input;

    OperatorCommands(EconomyCommands.Call c) {
        this.c = c;
        admin = c.admin;
        request = c.request;
        c.e.require(admin);
        game = GoShopping.game(c.source.getServer());
    }

    private String word() {
        check(!input.isBlank(),INVALID);
        int space = input.indexOf(' ');
        String token = space < 0 ? input : input.substring(0,space);
        input = space < 0 ? "" : input.substring(space+1).stripLeading();
        return token;
    }

    private long number() { return Long.parseLong(word()); }
    private int offset() { return input.isEmpty() ? 0 : Integer.parseInt(word()); }
    private UUID uuid() { return UUID.fromString(word()); }

    private net.minecraft.network.chat.Component flag(boolean value) {
        return net.minecraft.network.chat.Component.translatable(value ? "gui.yes" : "gui.no");
    }

    private void rows(List<?> list) {
        if (list.isEmpty()) c.say("empty");
        for (Object row : list) {
            if (row instanceof Report r) {
                c.say("report",r.id().toString(),r.revision(),r.target().toString(),r.owner().toString(),r.reporter().toString(),
                    r.time(),r.category(),r.snapshot(),r.comment(),r.status().name(),r.reviewer(),r.reason(),r.reviewed());
                continue;
            }
            if (row instanceof Listing x) {
                c.say("listing",x.id().toString(),x.revision(),x.shop().toString(),x.seller().toString(),x.label(),
                    x.quantity(),x.price(),x.status().name(),flag(x.listed()),flag(x.locked()),x.expires());
                continue;
            }
            if (row instanceof Shop x) {
                c.say("shop",x.id().toString(),x.revision(),x.owner().toString(),x.name(),x.description(),flag(x.open()),flag(x.locked()));
                continue;
            }
            if (row instanceof Order x) {
                c.say("order",x.id().toString(),x.revision(),x.requester().toString(),x.label(),x.quantity(),
                    x.price(),x.escrow(),x.status().name(),x.expires());
                continue;
            }
            if (row instanceof Operations.Reserve x) {
                c.say("reserve",x.group().namespace(),x.group().status().name(),x.count(),x.amount());
                continue;
            }
            String json = JSON.toJson(row);
            if (json.length() > 2048) {
                var data = JSON.toJsonTree(row).getAsJsonObject();
                if (data.has("icon")) data.remove("icon");
                if (data.has("definition")) data.getAsJsonObject("definition").remove("stacks");
                json = data.toString();
            }
            c.say("record",json);
        }
    }

    private void done(Result r) {
        c.accept(r);
        c.say("committed",c.e.state.sequence,game.g.revision,c.e.state.revision);
    }

    void execute(String branch, String arguments) {
        check(arguments.length() <= 32767,LIMIT);
        input = arguments.strip();
        var ops = game.ops;
        if (Set.of("reports","shops","listings","requests","pending","reserves").contains(branch)
                || branch.equals("trusted") && input.equals("list")) {
            c.accept(c.e.adminRun(admin,request,"admin.inspect",() -> List.of(branch,input),
                p -> p.audit(admin,branch,"","inspect")));
        }
        try {
            switch (branch) {
                case "overview" -> {
                    var v = ops.overview(admin);
                    var t = v.totals();
                    c.say("totals",t.balances().toString(),t.held().toString(),t.minted(),t.burned(),t.discrepancy().toString());
                    c.say("escrows",t.requests().toString(),t.escrowItems(),t.pendingItems());
                    c.say("supply",v.supply(),v.fees(),v.taxes(),v.pendingFunds(),v.accounts(),v.claims(),v.unclaimedItems());
                    c.say("activity",v.shops(),v.listed(),v.unlisted(),v.moderated(),v.activeRequests(),v.expiredRequests(),
                        v.pendingReturns(),v.reports(),v.openReports(),c.e.state.sequence);
                }
                case "spec" -> {
                    var player = c.source.getPlayer();
                    check(player != null,FORBIDDEN);
                    c.say("record",JSON.toJson(PlayerStorage.encode(player.getMainHandItem(),player.registryAccess())));
                }
                case "reserves" -> rows(ops.reserves(admin,offset(),10));
                case "shops" -> {
                    int pos = offset();
                    rows(ops.shops(admin,input,pos,10));
                }
                case "listings" -> {
                    int pos = offset();
                    rows(ops.listings(admin,input,pos,10));
                }
                case "pending" -> rows(ops.pending(admin,offset(),10));
                case "requests" -> {
                    int pos = offset();
                    rows(ops.orders(admin,input,pos,10));
                }
                case "reports" -> {
                    int pos = offset();
                    String state = input.isEmpty() ? "all" : word();
                    rows(ops.reports(admin,state.equals("all") ? null : Review.valueOf(state.toUpperCase(Locale.ROOT)),input,pos,10));
                }
                case "moderate" -> {
                    var action = Operations.Action.valueOf(word().toUpperCase(Locale.ROOT));
                    UUID target = uuid();
                    long rev = number();
                    if (action == Operations.Action.REMOVE) check(word().equals("confirm"),INVALID);
                    done(ops.moderate(admin,request,action,target,rev,input));
                }
                case "review" -> {
                    Review status = Review.valueOf(word().toUpperCase(Locale.ROOT));
                    done(ops.review(admin,request,uuid(),number(),status,input));
                }
                case "trusted" -> {
                    String op = word();
                    if (op.equals("list")) {
                        c.say("get","trusted",game.policy().trusted(),c.e.state.revision);
                    } else {
                        check(op.equals("add") || op.equals("remove"),INVALID);
                        done(c.e.settings.trust(admin,request,number(),uuid(),op.equals("add")));
                    }
                }
                case "configure" -> done(c.e.settings.set(admin,request,number(),word(),input));
                case "catalog" -> catalog();
                case "expire", "retry" -> {
                    String kind = branch.equals("retry") ? "listing" : word();
                    check(kind.equals("listing") || kind.equals("request"),INVALID);
                    UUID id = uuid();
                    long revision = number();
                    if (branch.equals("retry")) check(game.market.listing(id).status() == Life.PENDING,CLOSED);
                    else check(word().equals("confirm"),INVALID);
                    done(game.market.maintenance(admin,request,id,kind.equals("request"),revision,input));
                }
                case "purge" -> done(game.market.purge(admin,request,number(),input.equals("confirm")));
                case "sweep" -> {
                    done(c.e.adminRun(admin,request,"market.sweep",List::of,p -> p.audit(admin,"due","","run")));
                    c.say("swept",game.market.sweep());
                }
                default -> throw new Failure(INVALID);
            }
        } catch (IllegalArgumentException ex) { throw new Failure(INVALID); }
    }

    private void catalog() {
        var catalog = game.catalog;
        String op = word();
        switch (op) {
            case "list" -> {
                c.say("get","catalog",game.g.definitions.size(),game.g.revision);
                String kind = input.isEmpty() ? "all" : word();
                int pos = offset();
                rows(catalog.admin(admin,kind.equals("all") ? null : Kind.valueOf(kind.toUpperCase(Locale.ROOT)),input,pos,10));
            }
            case "get" -> rows(List.of(catalog.get(admin,word())));
            case "categories" -> rows(catalog.ordered().stream().skip(Math.max(0,offset())).limit(10).toList());
            case "pack" -> {
                String namespace=word();
                long revision=number();
                check(input.equals("confirm"),INVALID);
                Rules.namespace(namespace);
                var path=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(namespace,"goshopping/categories.json");
                var resource=c.source.getServer().getResourceManager().getResource(path).orElseThrow(()->new Failure(NOT_FOUND));
                try {
                    done(catalog.installPack(admin,request,revision,namespace,ContentFile.read(resource.open())));
                } catch(java.io.IOException ex) { throw new Failure(IO); }
            }
            case "export" -> done(catalog.exportFile(admin,request));
            case "import","reload" -> {
                String mode = word();
                check(mode.equals("merge") || mode.equals("replace"),INVALID);
                done(catalog.importFile(admin,request,number(),mode.equals("replace"),input.equals("confirm")));
            }
            default -> {
                var edit = Catalog.Edit.valueOf(op.toUpperCase(Locale.ROOT));
                long revision = number();
                String id = word();
                if (edit == Catalog.Edit.RESET || edit == Catalog.Edit.UNLIMITED) check(word().equals("confirm"),INVALID);
                done(catalog.edit(admin,request,revision,edit,id,input));
            }
        }
    }
}
