package com.goshopping;

import com.fenestra.ui.api.engine.Node;
import com.fenestra.ui.api.engine.Input;
import com.fenestra.ui.api.engine.Surface;
import com.fenestra.ui.api.layout.Rect;
import net.minecraft.resources.ResourceLocation;
import com.fenestra.ui.api.state.*;
import com.fenestra.ui.api.widget.*;
import com.goshopping.api.Economy;
import com.goshopping.api.Economy.Code;
import java.time.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import static com.goshopping.GameData.*;
import static com.goshopping.Protocol.*;
import static com.goshopping.Protocol.Op.*;
import static com.goshopping.Presentation.*;
import static com.goshopping.SettingsService.JSON;
import static com.fenestra.ui.api.engine.Node.Align.*;
import static com.fenestra.ui.api.widget.Ui.Variant.*;

import net.neoforged.neoforge.network.PacketDistributor;
import java.time.format.*;

/** Retained desktop host. A single foreground request owns each page generation. */
final class Storefront extends PanelScreen {
    // Keep the logical slot fixed across live GUI scale and window changes.
    private Node brandMark(Ui u) {
        Surface.Region[] marks=java.util.stream.IntStream.of(16,32,48,64,128).mapToObj(px ->
                new Surface.Region(ResourceLocation.fromNamespaceAndPath("goshopping","textures/gui/brand_"+px+".png"),
                        new Rect(0,0,px,px),px,px)).toArray(Surface.Region[]::new);
        return u.space(16,16).paint((node,surface)->{
            int density=(int)Math.round(minecraft.getWindow().getGuiScale()*canvasScale());
            surface.image(marks[Math.clamp(density,1,marks.length)-1],node.bounds(),-1);
        });
    }

    private static final List<String> THEMES=List.of(ThemeRegistry.LIGHT,ThemeRegistry.DARK,ThemeRegistry.GLASS,ThemeRegistry.HIGH);
    private static int preferred;
    final Value<Integer> themeSelection=new Value<>(preferred);
    final Presentation state=new Presentation();
    final Deque<Route> path=new ArrayDeque<>();
    Route route=new Route(HOME);
    Protocol.Page page;
    ServerEconomyInfo info;
    private Consumer<Protocol.Page> continuation;
    private Consumer<Component> failed;
    private Component problem;
    Node scroll, rail, window, bar, header, region, pager;
    private Node navigation, spinner, adminTitle, homeButton, brand;
    private Ui shell, content;
    private final Map<Op,Node> tabs=new EnumMap<>(Op.class);
    private Op active=HOME;
    private int railTop;
    private boolean refresh, disposed, focusSearch;
    private long nextEligibility, receiptUntil;
    private Component confirmation=Component.empty();
    boolean showingReceipt() { return net.minecraft.Util.getMillis()<receiptUntil; }
    private final Object world=Minecraft.getInstance().level;
    private String language;
    private int dialogs;
    private Debounce<String> search=new Debounce<>(320,this::searched);

    Storefront() { super(t("title")); minimumCanvas(780,400); theme(THEMES.get(preferred)); }
    static Component t(String key,Object... args) { return Text.key("goshopping.ui."+key,args); }
    static Component title(Op op) { return t(op.name()); }
    static Component error(Code code) {
        return code==Code.OK?t("ready"):Text.key("goshopping.error."+code.name().toLowerCase(Locale.ROOT));
    }
    static Component plain(String s) {
        return Component.literal(s.replaceAll("[\\p{Cc}\\p{Cf}§]",""));
    }
    static Component date(long millis) {
        return millis==Long.MAX_VALUE?t("forever"):plain(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(Text.locale()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis)));
    }
    Component money(long amount) {
        var c=info.currency();
        return t("money",plain(c.symbol().equals("¤")?"":c.symbol()),java.text.NumberFormat.getIntegerInstance(Text.locale()).format(amount),
            plain(c.name(amount,Text.locale().getLanguage().equals("zh"))));
    }
    static ItemStack stack(Items.Spec spec) {
        try { return PlayerStorage.decode(spec,Minecraft.getInstance().level.registryAccess()); }
        catch(RuntimeException ex) { return ItemStack.EMPTY; }
    }
    static Node copy(Ui u,Component value) { return u.label(()->value,6,START,false); }
    static Node row(Ui u,Node... nodes) { return u.row(nodes).wrap(true).gap(4); }
    static Node button(Ui u,String label,Runnable click) {
        return u.button(t(label),click).size(Ui.Size.SMALL).build();
    }
    static Node primary(Ui u,String label,Runnable click) {
        return u.button(t(label),click).variant(PRIMARY).size(Ui.Size.SMALL).build();
    }
    static Node card(Ui u,Node... nodes) {
        return u.card(true,true,false,nodes).gap(4).padding(7);
    }
    // Grids stretch each card to its row. Only the space before the action area grows.
    static Node dock(Ui u,Node card,Node footer) {
        return card.add(u.space(0,0).flex(1,0)).add(footer.percent(1,-1).flex(0,0));
    }
    static Node actions(Ui u,Node... buttons) {
        Node row=u.row().gap(4).size(-1,20);
        for(Node button:buttons) row.add(button.size(0,20).flex(1,1));
        return row;
    }
    static Node footer(Ui u,Node detail,Node action) {
        return u.row(detail.flex(1,1),action.size(96,20).flex(0,0)).gap(4).size(-1,20);
    }
    static Node fixed(Ui u,Component text,int lines) {
        return u.label(()->text,lines,START,true).size(-1,lines*u.tokens().line()).flex(0,0);
    }
    static Node description(Ui u,String value) {
        Component text=plain(value.isBlank()?"—":value);
        Node label=fixed(u,text,2);
        if(value.isBlank()) return label.focusable(false);
        // Fenestra's automatic hint shows up to eight lines. Let readers expand it for long entries.
        return label.on((node,event,scene)->{
            if(u.screen().description(node,true)==null || scene.scoped()) return false;
            if(event.kind()==Input.Kind.DOWN && event.code()==0) return true;
            boolean click=event.kind()==Input.Kind.UP && event.code()==0 && node.pressed()
                && node.clipped().contains(event.x(),event.y());
            boolean key=event.kind()==Input.Kind.KEY && !event.repeat() &&
                (event.code()==257 || event.code()==335 || event.code()==32);
            if(!click && !key) return false;
            u.screen().popup(node,360,204,view->{
                ((Storefront)u.screen()).dialog(view);
                return view.scroll(view.label(()->text,64,START,true).flex(0,0),false,true);
            });
            return true;
        });
    }
    static Node grid(Ui u,int tracks) {
        return u.column().grid(tracks,0).gap(8).percent(1,-1).flex(0,0);
    }
    static Node titleRow(Ui u,Node left,Node right) {
        return u.row(left.flex(1,1),right.flex(0,0)).gap(4).percent(1,-1);
    }
    static Component reasonName(String key) {
        return Set.of("spam","abuse","other").contains(key)?t("reason."+key):plain(key);
    }
    static Component categoryName(Category c) {
        if(c==null) return t("unknownCategory");
        return plain(Text.locale().getLanguage().equals("zh")?c.zh():c.en());
    }
    Category category(String id) {
        return page.registry().stream().filter(c->c.id().equals(id)).findFirst().orElse(null);
    }
    static ItemStack emblem(Category c) {
        var item=c==null?ItemStack.EMPTY:stack(c.icon());
        return item.isEmpty()?net.minecraft.world.item.Items.BARRIER.getDefaultInstance():item;
    }
    static Node categoryLabel(Ui u,Category c) {
        var icon=emblem(c);
        Component label=c!=null && !c.enabled()?t("pair",categoryName(c),t("disabled")):categoryName(c);
        return u.row(preview(u,()->icon,false,13,false),
            u.label(()->label,1,START,true).size(0,16).flex(1,1)).gap(3).size(-1,20);
    }
    static Component itemType(String key) {
        return switch(key) {
            case "farm","daily","food","gear","blocks","other" -> t("item."+key);
            default -> plain(key);
        };
    }
    static final java.util.regex.Pattern ID=java.util.regex.Pattern.compile("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}|[a-z][a-z0-9_.-]*:[a-z0-9_./-]+");
    Component display(Object raw) {
        String key=raw.toString();
        String known=page.names().getOrDefault(key,key);
        if(known.isBlank() && !key.isBlank()) return t(key.contains(":")?"entry":"unknown");
        return plain(ID.matcher(known).replaceAll(m->java.util.regex.Matcher.quoteReplacement(page.names().getOrDefault(m.group(),t("unknown").getString()))));
    }
    Node identity(Ui u,Object id) {
        return u.tip(u.label(display(id)),()->plain(id.toString()));
    }
    // Suppress vanilla depth-writing models underneath a sheet without changing layout or focus.
    static Node icon(Ui u,Supplier<ItemStack> value,boolean count) {
        return preview(u,value,count,16,true);
    }
    static Node preview(Ui u,Supplier<ItemStack> value,boolean count,int side,boolean well) {
        Storefront screen=(Storefront)u.screen();
        Node model=u.item(value,count,true,true,side,well);
        return model.update(()->model.opacity(screen.covered(model)?0:1));
    }
    static Node tile(Ui u,Items.Spec spec,int count) {
        ItemStack item=stack(spec);
        Component name=item.isEmpty()?error(Code.ITEM):plain(item.getHoverName().getString(128));
        return u.column(preview(u,()->item,false,32,true).size(-1,44),
            u.label(()->count>1?t("units",name,count):name,2,CENTER,true)).gap(4);
    }
    static Intent target(Object id,long rev) { return new Intent(id==null?"":id.toString(),rev,0,0,false,"","",""); }

    @Override protected Node home(Ui u) {
        disposed=false;
        shell=u;
        language=minecraft.getLanguageManager().getSelected();
        refresh=true;
        u.guard(this::leave);
        banners(END,CENTER,2100);
        Desktop desktop=new Desktop(u);
        var player=minecraft.player;
        var theme=themeSelection;
        theme.watch(u.life(),v -> { preferred=v; theme(THEMES.get(v)); });
        Node choose=new Controls(u).select(t("theme"),THEMES.stream().map(x->new Ui.Option(Themes.name(x))).toList(),theme)
            .size(137,-1);
        Node close=desktop.control("close",t("close"),Ui.Tone.DANGER,()->{path.clear();back();});
        Node avatar=u.avatar(player::getGameProfile,plain(player.getGameProfile().getName().substring(0,1)),22);
        homeButton=button(u,"HOME",()->open(HOME)).visible(false);
        brand=u.label(t("title"),Typography.Role.TITLE);
        adminTitle=u.label(t("admin"),Typography.Role.TITLE).visible(false);
        spinner=u.spinner().visible(false);
        Node coin=preview(u,()->net.minecraft.world.item.Items.GOLD_INGOT.getDefaultInstance(),false,16,false);
        Node balance=u.label(()->info==null?Component.empty():money(info.balance()),1,END,false).limits(0,0,150,18);
        Node notices=u.button(()->t("bell",info==null?0:info.unread()),()->go(NOTICES)).size(Ui.Size.SMALL).build().size(86,-1);
        Node status=u.label(()->showingReceipt()?Text.accent(confirmation,u.tokens().success()):Component.empty(),
            2,CENTER,false).size(0,24).flex(1,1);
        header=u.row(brandMark(u),brand,adminTitle,homeButton,status,spinner,coin,
            balance,button(u,"PAY",()->go(PLAYERS)),notices,avatar,
            u.label(plain(player.getGameProfile().getName())).limits(0,0,92,18),choose,close).gap(5).size(-1,28).percent(1,-1);
        bar=u.row().gap(2).align(BETWEEN,CENTER).size(-1,24).percent(1,-1).flex(0,0);
        bar.on((group,event,scene)->event.kind()==Input.Kind.KEY &&
            (event.code()==262 || event.code()==263) && scene.traverse(group,event.code()==263));
        for(Op entry:sections(true)) {
            Node tab=u.button(t("tab."+entry),()->open(entry)).variant(GHOST).size(Ui.Size.SMALL)
                .tab(()->active==entry).build().flex(1,1);
            tabs.put(entry,tab);
            bar.add(tab);
        }
        tabs.get(OVERVIEW).visible(false);
        navigation=u.column(bar,u.divider(false)).gap(2).flex(0,0);
        region=u.column(u.skeleton(Ui.Skeleton.BLOCK)).size(-1,0).percent(1,-1).flex(1,1);
        window=desktop.window(header,u.column(navigation,region).gap(4)).limits(0,0,1120,680);
        return u.column(window).align(CENTER,CENTER).percent(1,1);
    }

    private void open(Op next) {
        path.clear();
        load(new Route(next));
    }

    @Override public void removed() {
        disposed=true;
        cancel();
        super.removed();
    }
    void cancel() {
        state.cancel();
        search.cancel();
        continuation=null;
        failed=null;
    }
    boolean busy() { return state.pending!=null; }
    @Override public void tick() {
        if(disposed) return;
        if (minecraft.level!=world || minecraft.player==null || minecraft.getConnection()==null) {
            minecraft.setScreen(null);
            return;
        }
        search.tick(now());
        if(state.expired(net.minecraft.Util.getMillis())) fail(t("timeout"));
        if(dialogs!=0 || busy() || scene()==null || scene().scoped()) return;
        if(nextEligibility!=0 && now()>=nextEligibility) { refresh=true; nextEligibility=0; }
        if(refresh) { load(route); return; }
        String lang=minecraft.getLanguageManager().getSelected();
        if(page!=null && !lang.equals(language)) {
            language=lang;
            renderPage();
        }
    }
    void send(Op op,Query query,Intent intent,Consumer<Protocol.Page> done,Consumer<Component> failure) {
        var r=new Request(VERSION,UUID.randomUUID(),op,info==null?ZERO:info.ticket(),
            info==null?0:info.settings(),info==null?0:info.catalog(),query,intent);
        if(!state.begin(r,net.minecraft.Util.getMillis())) return;
        continuation=done;
        failed=failure;
        try { PacketDistributor.sendToServer(r); }
        catch(RuntimeException ex) { Engine.LOG.warn("Cannot send {}",op,ex); fail(error(Code.UNAVAILABLE)); }
    }
    private void fail(Component message) {
        var handler=failed;
        cancel();
        if(handler!=null) handler.accept(message);
    }
    void receive(Response response) {
        if(disposed) return;
        if(response.op()==REVOKED) {
            revoked();
            return;
        }
        if(response.op()==INVALIDATE) {
            refresh=true;
            if(dialogs>0) toast(Ui.Tone.WARNING,t("changed"));
            return;
        }
        if(!state.accept(response)) return;
        if(response.code()!=Code.OK) {
            if(response.code()==Code.FORBIDDEN && response.op().admin) {
                revoked();
                return;
            }
            if(response.op().write) refresh=true;
            if(response.op()==CATEGORY && response.code()==Code.DUPLICATE) fail(t("duplicateCategory"));
            else if(response.op()==CATEGORY && response.code()==Code.LOCKED) fail(t("usedCategory"));
            else fail(error(response.code()));
            return;
        }
        try {
            var data=JSON.fromJson(response.body(),Protocol.Page.class);
            data.validate(response.op());
            var done=continuation;
            continuation=null;
            done.accept(data);
        } catch (RuntimeException | StackOverflowError ex) {
            Engine.LOG.error("Invalid UI response for {}",response.op(),ex);
            fail(error(Code.CONTENT));
        }
    }
    boolean forceDismiss;
    private void revoked() {
        receiptUntil=0;
        info=null; page=null; path.clear(); route=new Route(HOME);
        forceDismiss=true;
        try { while(dismiss()) { } }
        finally { forceDismiss=false; }
        toast(Ui.Tone.DANGER,error(Code.FORBIDDEN));
        cancel(); refresh=true;
        if(content!=null) content.life().close();
        region.clear();
        tabs.get(OVERVIEW).visible(false);
    }
    void dialog(Ui u) {
        dialogs++;
        u.life().defer(()->dialogs--);
    }
    void committed(Protocol.Page data,Op op) {
        info=data.info();
        Receipt receipt=data.detailAs(Receipt.class);
        confirmation=op==CLAIM?t("collected",receipt.delivered()):
            t(op==CHECK_IN?"rewarded":"saved",money(info.balance()),money(receipt.delta()));
        receiptUntil=net.minecraft.Util.getMillis()+2100;
        minecraft.getNarrator().say(confirmation);
        if(op!=CLAIM || receipt.delivered()>0) sound(Sound.SUCCESS);
        if(op==REQUEST) route=new Route(OWN);
        if(op==DELETE_SHOP) { path.clear(); route=new Route(MINE); }
        refresh=true;
    }
    private void searched(String term) {
        if(dialogs==0 && !term.equals(route.query().search())) {
            focusSearch=true;
            filter(term,route.query().filter(),route.query().sort());
        }
    }
    void filter(String text,String filter,int sort) { load(route.filter(text,filter,sort)); }
    void go(Op op) { go(op,""); }
    void go(Op op,Object id) {
        if(path.size()>=16) path.removeLast();
        path.push(new Route(route.op(),route.target(),route.query(),scroll==null?0:scroll.scrollTop()));
        load(new Route(op,id.toString(),Query.FIRST,0));
    }
    private boolean leave() {
        if(path.isEmpty()) return true;
        Route old=path.pop();
        route=old;
        refresh=true;
        cancel();
        return false;
    }
    void load(Route next) {
        if(dialogs!=0 || disposed || state.pending!=null && state.pending.op().write) return;
        cancel();
        refresh=false;
        problem=null;
        if(rail!=null && route.op().admin) railTop=rail.scrollTop();
        if(!next.op().admin) railTop=0;
        route=next;
        nextEligibility=0;
        spinner.visible(true);
        region.enabled(false);
        send(next.op(),next.query(),target(next.target(),0),data -> {
            if(next.op()!=DAILY && next.query().page()>=data.pages()) {
                load(next.page(data.pages()-1));
                return;
            }
            if((next.op()==SYSTEM || next.op()==BUYBACK) && !next.query().filter().isEmpty()
                    && !data.categories().contains(next.query().filter())) {
                load(next.filter(next.query().search(),"",next.query().sort()));
                return;
            }
            info=data.info();
            page=data;
            if (data.rows().isEmpty()) state.phase=Phase.EMPTY;
            if (next.op()==DAILY) {
                var check=data.detailAs(CheckIn.View.class);
                long remaining=Math.max(check.eligibility().playLeft(),check.eligibility().ageLeft());
                nextEligibility=now()+Math.max(1500,Math.min(check.reset()-info.now(),remaining>0?remaining*1000+1000:Long.MAX_VALUE));
            }
            renderPage();
        },msg -> {
            problem=msg;
            page=null;
            renderPage();
        });
    }

    private void renderPage() {
        spinner.visible(false);
        region.enabled(true).clear();
        if(content!=null) content.life().close();
        content=shell.fragment();
        Ui u=content;
        Op op=route.op();
        boolean admin=op.admin && info!=null && info.admin();
        brand.visible(!admin);
        homeButton.visible(admin);
        adminTitle.visible(admin);
        navigation.visible(!admin);
        tabs.get(OVERVIEW).visible(info!=null && info.admin());
        active=admin?OVERVIEW:switch(op) {
            case MANAGE, SALES -> MINE;
            case SHOP, SHOPS -> MARKET;
            case OWN -> REQUESTS;
            case PLAYERS, NOTICES -> HOME;
            default -> op;
        };
        scroll=rail=pager=null;
        if(problem!=null) {
            region.add(u.notice(true,title(op),problem,primary(u,"retry",()->load(route)))).add(row(u,button(u,"back",this::back)));
            return;
        }
        Node main=u.column().padding(7).gap(7).percent(1,-1).flex(0,0);
        Node tools=u.row().gap(5).percent(1,-1).flex(0,0);
        if(!path.isEmpty()) tools.add(u.iconButton("left",t("back"),this::back));
        tools.add(u.display(op==OVERVIEW?t("overview"):title(op),1.35f).flex(1,1));
        Query q=route.query();
        if(!Set.of(HOME,DAILY,OVERVIEW,NOTICES,SALES,INBOX,HISTORY).contains(op)) {
            search=new Debounce<>(320,this::searched);
            var model=new Editor(ID.matcher(q.search()).matches()?"":q.search(),128,false,cp->true);
            model.edge(true,true,false);
            var field=new Field(u,t("search"),model,1).inline().hint(t("search"))
                .change(value->search.offer(value,now())).enter(this::searched).build().size(202,-1);
            tools.add(field);
            if(focusSearch) u.delay(1).thenRun(()->{
                if(!u.life().closed()) scene().focus(field.children().get(1).children().getFirst());
            });
        }
        tools.add(button(u,"refresh",()->load(route)));
        if(op!=HOME) main.add(tools);
        rail=admin?new AdminPages(this,u).build(main):new PlayerPages(this,u).build(main);
        if(page.rows().isEmpty() && !Set.of(HOME,DAILY,OVERVIEW).contains(op))
            main.add(u.notice(false,t("empty"),t(op==INBOX?"emptyInbox":"guide"),button(u,"refresh",()->load(route))));
        scroll=u.scroll(main,false,true).size(-1,0).percent(1,-1).flex(1,1);
        Node pane=u.column(scroll).gap(0).size(0,-1).percent(-1,1).flex(1,1);
        if(page.pages()>1 && op!=DAILY) {
            pager=u.row(
                u.button(t("prev"),()->load(route.page(q.page()-1))).size(Ui.Size.SMALL)
                    .available(()->q.page()>0,()->null).build().size(88,20),
                u.label(()->t("page",q.page()+1,page.pages()),1,CENTER,false).size(124,-1),
                u.button(t("next"),()->load(route.page(q.page()+1))).size(Ui.Size.SMALL)
                    .available(page::more,()->null).build().size(88,20))
                .gap(6).align(CENTER,CENTER).size(-1,32).percent(1,-1).flex(0,0);
            pane.add(pager);
        }
        Node body=u.row().align(START,STRETCH).percent(1,1).flex(1,1);
        if(rail!=null) body.add(rail.percent(-1,1).flex(0,0));
        region.add(body.add(pane));
        scene().layoutNow();
        scroll.scroll(0,route.scroll());
        if(admin) {
            rail.scroll(0,railTop);
            scene().layoutNow();
            rail.children().stream().filter(n->n.id().startsWith("navigation-")).skip(ADMIN.indexOf(op))
                .findFirst().ifPresent(scene()::focus);
        } else if(!focusSearch && scene().focus()!=null && scene().focus().parent()==bar) scene().focus(tabs.get(active));
        focusSearch=false;
    }
}
