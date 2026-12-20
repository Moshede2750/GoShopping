package com.goshopping;

import com.google.gson.JsonElement;
import com.goshopping.api.Economy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.Rules.*;

/** Version two. No client types, arbitrary NBT, or client-supplied account identity. */
final class Protocol {
    static final int VERSION = 2, RESPONSE_BYTES = 950_000;
    static final UUID ZERO = new UUID(0,0);
    enum Op {
        HOME, SYSTEM, BUYBACK, MARKET, SHOPS, SHOP, MINE, MANAGE, SALES, REQUESTS, OWN,
        DAILY, INBOX, HISTORY, NOTICES, PLAYERS, INVENTORY,
        OVERVIEW(true,false), OFFERS(true,false), RECYCLING(true,false), REWARDS(true,false),
        REPORTS(true,false), STORES(true,false), LOTS(true,false), SETTINGS(true,false),
        TRUSTED(true,false), BLOCKED(true,false), HOLDS(true,false), AUDIT(true,false),
        VALIDATE(true,false),
        BUY(false,true), SELL(false,true), PURCHASE(false,true), SAVE_SHOP(false,true),
        VISIBILITY(false,true), DELETE_SHOP(false,true), LIST(false,true), EDIT(false,true),
        REQUEST(false,true), CANCEL(false,true), FULFILL(false,true), CHECK_IN(false,true),
        CLAIM(false,true), READ(false,true), PAY(false,true), REPORT(false,true),
        CATALOG(true,true), SET(true,true), TRUST(true,true), MODERATE(true,true),
        REVIEW(true,true), RELEASE(true,true), EXCHANGE(true,true),
        OPEN, INVALIDATE, MALFORMED, REVOKED, CATEGORIES(true,false), CATEGORY(true,true);
        final boolean admin, write;
        // The server owns capacity. Keep the wire shape independent of viewport and client preferences.
        int pageSize() {
            return switch(this) {
                case DAILY -> 31;
                case INVENTORY -> 36;
                case PLAYERS, TRUSTED, BLOCKED -> 42;
                case SETTINGS, HISTORY, NOTICES, AUDIT -> 18;
                case REPORTS -> 20;
                case SYSTEM, BUYBACK, MARKET, SHOPS, SHOP, MINE, MANAGE, REQUESTS, OWN,
                    INBOX, SALES, STORES, LOTS, HOLDS -> 12;
                case OFFERS, RECYCLING, CATEGORIES -> 8;
                // A single reward can include sixteen component-bearing stacks.
                case REWARDS -> 6;
                default -> 6;
            };
        }
        Op() { this(false,false); }
        Op(boolean admin, boolean write) { this.admin=admin; this.write=write; }
    }

    record ServerEconomyInfo(Economy.Currency currency, String zone, long now, long settings, long catalog,
            long sequence, UUID ticket, boolean admin, long balance, long unread, long minTransfer,
            long maxTransfer, long cap, int buyer, int seller, int fulfill, long fee, long min, long max,
            int shops, int listings, int perShop, int requests, int quantity, int units, int listingSeconds,
            int requestSeconds, boolean checkIn, int name, int description, int comment, List<String> reasons) {}
    record CategoryRow(GameData.Category category,int uses) {}
    record Selection(String source, int count) {}
    record Draft(String id, GameData.Kind kind, String name, String description, String category,
                 int order, boolean enabled, long price, int limit, Periods period, List<Selection> stacks) {}
    record Slot(String source, Items.Stack stack) {}
    record Front(CheckIn.View daily, GameData.Shop featured, List<Items.Spec> previews, int claims) {}
    record Person(UUID id, String name) {}
    record Summary(GameData.Shop shop, String owner, long count) {}
    record Wanted(Market.Wanted offer, int owned) {}
    record History(String type, long time, Economy.Entry entry, String other) {}
    record CalendarDay(long day, String reward) {}
    record Setting(String key,String value,String initial) {}
    record ReviewRow(GameData.Report report,String owner,String reporter) {}
    record Receipt(long delta, int delivered, Map<String,String> details) {}

    record Query(int page, int sort, String search, String filter) {
        static final Query FIRST = new Query(0,0,"","");
        int offset(Op op) { return Math.multiplyExact(page,op.pageSize()); }
    }
    record Intent(String target, long revision, int quantity, long amount, boolean flag,
                  String action, String text, String value) {
        static final Intent NONE = new Intent("",0,0,0,false,"","","");
        UUID uuid() {
            UUID id=UUID.fromString(target);
            check(id.toString().equalsIgnoreCase(target) && !id.equals(ZERO),INVALID);
            return id;
        }
        UUID optional() { return target.isEmpty()? null : uuid(); }
    }

    record Request(int version, UUID id, Op op, UUID ticket, long settings, long catalog,
                   Query query, Intent intent) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("goshopping","request_v2"));
        static final StreamCodec<FriendlyByteBuf,Request> CODEC = StreamCodec.of(Protocol::write,Protocol::read);
        @Override public Type<Request> type() { return TYPE; }
    }
    private static void write(FriendlyByteBuf b,Request r) {
        Query q=r.query;
        Intent i=r.intent;
        b.writeUUID(r.id).writeInt(r.version);
        b.writeEnum(r.op).writeUUID(r.ticket).writeLong(r.settings).writeLong(r.catalog);
        b.writeInt(q.page).writeInt(q.sort);
        b.writeUtf(q.search,128).writeUtf(q.filter,48).writeUtf(i.target,96);
        b.writeLong(i.revision).writeInt(i.quantity).writeLong(i.amount).writeBoolean(i.flag);
        b.writeUtf(i.action,160).writeUtf(i.text,512).writeUtf(i.value,8192);
    }
    private static Request read(FriendlyByteBuf b) {
        UUID id=ZERO;
        try {
            id=b.readUUID();
            Request r=new Request(b.readInt(),id,b.readEnum(Op.class),b.readUUID(),b.readLong(),b.readLong(),
                new Query(b.readInt(),b.readInt(),b.readUtf(128),b.readUtf(48)),
                new Intent(b.readUtf(96),b.readLong(),b.readInt(),b.readLong(),b.readBoolean(),
                    b.readUtf(160),b.readUtf(512),b.readUtf(8192)));
            check(!b.isReadable(),INVALID);
            return r;
        } catch (RuntimeException ex) {
            b.skipBytes(b.readableBytes());
            return new Request(VERSION,id,Op.MALFORMED,ZERO,0,0,Query.FIRST,Intent.NONE);
        }
    }

    record Page(ServerEconomyInfo info, JsonElement detail, List<JsonElement> rows, boolean more,
                List<String> categories, int pages, Map<String,String> names,List<GameData.Category> registry) {
        void validate(Op op) {
            check(info!=null && info.ticket()!=null && info.currency()!=null && info.zone()!=null &&
                info.reasons()!=null && info.reasons().size()<=16 && info.settings()>=0 && info.catalog()>=0 &&
                rows!=null && rows.size()<=op.pageSize() && rows.stream().noneMatch(JsonElement::isJsonNull) &&
                categories!=null && categories.size()<=Categories.MAX && registry!=null && registry.size()<=Categories.MAX
                && names!=null && names.size()<=512 && pages>=1 && pages<=100001,INVALID);
            text(info.currency().singular(),32);
            text(info.currency().plural(),32);
            text(info.currency().chinese(),32);
            text(info.currency().symbol(),8);
            text(info.zone(),64);
            java.time.ZoneId.of(info.zone());
            check(info.balance()>=0 && info.cap()>=info.balance() && info.unread()>=0 &&
                info.minTransfer()>0 && info.maxTransfer()>=info.minTransfer() &&
                info.name()>0 && info.name()<=96 && info.description()>0 && info.description()<=512 &&
                info.comment()>0 && info.comment()<=512 && info.units()>0 && info.units()<=6336 &&
                info.quantity()>0 && info.quantity()<=6336,INVALID);
            info.reasons().forEach(reason->text(reason,24));
            categories.forEach(category->text(category,48));
            for (var entry : registry) {
                text(entry.id(),48);
                text(entry.en(),96);
                text(entry.zh(),96);
                check(entry.icon()!=null,INVALID);
            }
        }
        <T> T detailAs(Class<T> type) { return JSON.fromJson(detail,type); }
        <T> List<T> rowsAs(Class<T> type) { return rows.stream().map(x -> JSON.fromJson(x,type)).toList(); }
    }
    record Response(int version, UUID id, Op op, Economy.Code code, String body) implements CustomPacketPayload {
        @Override public Type<Response> type() { return TYPE; }
        static final Type<Response> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("goshopping","response_v2"));
        static final StreamCodec<FriendlyByteBuf,Response> CODEC = StreamCodec.of((b,r) -> {
            b.writeUUID(r.id).writeInt(r.version);
            b.writeEnum(r.op).writeEnum(r.code).writeUtf(r.body,RESPONSE_BYTES);
        },b -> {
            UUID id=ZERO;
            try {
                id=b.readUUID();
                var result=new Response(b.readInt(),id,b.readEnum(Op.class),b.readEnum(Economy.Code.class),b.readUtf(RESPONSE_BYTES));
                check(!b.isReadable() && result.body.getBytes(StandardCharsets.UTF_8).length<=RESPONSE_BYTES,INVALID);
                return result;
            } catch (RuntimeException ex) {
                b.skipBytes(b.readableBytes());
                return new Response(0,id,Op.MALFORMED,INVALID,"");
            }
        });
        static Response signal(Op op) { return new Response(VERSION,ZERO,op,OK,""); }
        static Response result(Request request, Economy.Code code, Page page) {
            String data=page==null?"":JSON.toJson(page);
            check(data.getBytes(StandardCharsets.UTF_8).length<=RESPONSE_BYTES,LIMIT);
            return new Response(request.version==VERSION?VERSION:0,request.id,request.op,code,data);
        }
    }

    static Consumer<Response> client;
    static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar(Integer.toString(VERSION)).optional();
        channel.playToServer(Request.TYPE,Request.CODEC,(request,context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer p) || !p.connection.hasChannel(Response.TYPE)) return;
            Response reply;
            try {
                var game=GoShopping.game(p.server);
                reply=game.gateway.handle(request,p.getUUID(),new Admin(p.getUUID().toString(),() -> p.hasPermissions(2)));
            } catch (Failure failure) { reply=Response.result(request,failure.code,null); }
            context.reply(reply);
        }));
        channel.playToClient(Response.TYPE,Response.CODEC,(reply,context) -> context.enqueueWork(() -> {
            if (client!=null) client.accept(reply);
        }));
    }
    static void signal(ServerPlayer p, Op op) {
        if (p.connection.hasChannel(Response.TYPE)) PacketDistributor.sendToPlayer(p,Response.signal(op));
        else if (op==Op.OPEN) p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("goshopping.ui.incompatible"));
    }
}
