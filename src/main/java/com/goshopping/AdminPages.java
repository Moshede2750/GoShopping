package com.goshopping;

import com.fenestra.ui.api.engine.Node;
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

import static com.goshopping.Storefront.*;

final class AdminPages {
    private final Storefront s;
    private final Ui u;
    private final Page page;
    private final Op op;

    AdminPages(Storefront s,Ui u) { this.s=s; this.u=u; op=s.route.op(); page=s.page; }
    private Desktop.Group group(String label,int start,int end) {
        return new Desktop.Group(t(label),ADMIN.subList(start,end).stream().map(x->new Ui.Option(x==OVERVIEW?t("overview"):title(x),switch(x){case OVERVIEW,STORES->"grid";case HOLDS->"lock";case OFFERS->"star";case RECYCLING->"retry";case REWARDS->"calendar";case REPORTS->"warning";case SETTINGS->"edit";default->"list";},true)).toList());
    }
    Node build(Node main) {
        List<Desktop.Group> groups=List.of(group("operations",0,2),group("content",2,6),
            group("moderation",6,9),group("safety",9,12),group("log",12,13));
        Value<Integer> selected=new Value<>(ADMIN.indexOf(op));
        Node rail=new Desktop(u).sidebar(groups,selected,false);
        for(Node node:rail.children()) if(node.id().startsWith("navigation-")) node.size(-1,20);
        selected.watch(u.life(),v->s.load(new Route(ADMIN.get(v))));
        Node grid=grid(u,switch(op){case AUDIT,SETTINGS -> 1; case TRUSTED,BLOCKED -> 3; default -> 2;});
        switch(op) {
            case OVERVIEW -> overview(main);
            case CATEGORIES -> {
                main.add(row(u,primary(u,"newCategory",()->editCategory(null)),u.label(t("categoryHint"))));
                var entries=page.rowsAs(CategoryRow.class);
                for(int j=0;j<entries.size();j++) grid.add(categoryCard(entries.get(j),
                    j>0 || s.route.query().page()>0,j+1<entries.size() || page.more()));
            }
            case OFFERS, RECYCLING, REWARDS -> {
                main.add(row(u,primary(u,"create",()->definition(null)),button(u,"CATEGORIES",()->s.go(CATEGORIES))));
                if(op==REWARDS) main.add(copy(u,t("cycle",page.detailAs(Integer.class))));
                for(var v:page.rowsAs(Catalog.View.class)) grid.add(offer(v));
            }
            case SETTINGS -> settings(main,grid);
            case BLOCKED, TRUSTED -> {
                boolean trust=op==TRUSTED;
                main.add(row(u,button(u,"add",()->member(trust,null))));
                for(String x:page.rowsAs(String.class))
                    grid.add(card(u,footer(u,trust?s.identity(u,x):u.label(plain(x)),button(u,"REMOVE",()->member(trust,x)))));
            }
            case REPORTS -> {
                filter(main,List.of("","OPEN","DISMISSED","RESOLVED","ACTION_TAKEN"));
                List<ReviewRow> reports=page.rowsAs(ReviewRow.class);
                if(!reports.isEmpty()) {
                    Node queue=card(u,u.heading(t("queue")));
                    Node detail=u.column(report(reports.getFirst()));
                    var reviewIndex=new Value<>(0);
                    for(int index=0;index<reports.size();index++) {
                        ReviewRow row=reports.get(index);
                        int position=index;
                        queue.add(u.button(t("pair",reasonName(row.report().category()),plain(row.reporter())),()->reviewIndex.set(position))
                            .variant(GHOST).tab(()->reviewIndex.get()==position).build());
                    }
                    reviewIndex.watch(u.life(),index->detail.clear().add(report(reports.get(index))));
                    main.add(u.row(queue.percent(.34,-1),detail.flex(1,1).percent(.64,-1)).align(START,STRETCH).percent(1,-1));
                }
            }
            case STORES -> {
                for(var x:page.rowsAs(Shop.class)) {
                    Node box=card(u,u.row(icon(u,()->stack(x.icon()),false),u.label(plain(x.name())).flex(1,1),
                        u.label(t("ownerLabel")),s.identity(u,x.owner())),description(u,x.description()),
                        u.badge(t(x.locked()?"locked":x.open()?"open":"closed"),Ui.Tone.INFO));
                    grid.add(dock(u,box,actions(u,moderate(x.open()?"CLOSE":"REOPEN",x.id(),x.revision()),
                        moderate("UNLOCK",x.id(),x.revision()),inspect(LOTS,x.id()))));
                }
            }
            case LOTS -> {
                for(var x:page.rowsAs(Listing.class)) {
                    Node box=card(u,u.row(icon(u,()->stack(x.item()),false),
                        u.label(t("units",stack(x.item()).getHoverName(),x.quantity())).flex(1,1),u.label(s.money(x.price()))),
                        u.row(s.identity(u,x.shop()).flex(1,1),s.identity(u,x.seller())),
                        u.badge(t(x.locked()?"locked":x.status()!=Life.ACTIVE?x.status().name():x.listed()?"listed":"unlisted"),Ui.Tone.INFO));
                    boolean active=x.status()==Life.ACTIVE;
                    grid.add(dock(u,box,actions(u,
                        moderate(x.locked()?"CLEAR":"HIDE",x.id(),x.revision(),active),
                        moderate("REMOVE",x.id(),x.revision(),active),inspect(STORES,x.shop()))));
                }
            }
            case HOLDS -> {
                for(var h:page.rowsAs(Economy.Hold.class)) {
                    Node box=card(u,u.tip(u.heading(plain(h.key().namespace())),()->plain(h.key().toString())),
                        copy(u,t("hold",s.display(h.owner()),s.display(h.purpose()),s.money(h.amount()),s.money(h.remaining()),
                            s.money(h.captured()),s.money(h.released()),date(h.expires()))),
                        u.label(Text.key("goshopping.status."+h.status().name().toLowerCase(Locale.ROOT))));
                    h.metadata().forEach((k,v)->box.add(copy(u,t("pair",s.display(k),s.display(v)))));
                    Node release=u.button(t("RELEASE"),()->
                        Sheet.confirm(s,RELEASE,"RELEASE",t("refund",s.money(h.remaining())),
                            new Intent(h.key().id().toString(),0,0,0,false,h.key().namespace(),h.lastRequest().toString(),"")))
                        .size(Ui.Size.SMALL).available(()->h.status()==Economy.Status.ACTIVE,
                            ()->Text.key("goshopping.status."+h.status().name().toLowerCase(Locale.ROOT))).build();
                    grid.add(dock(u,box,footer(u,u.space(0,0),release)));
                }
            }
            case AUDIT -> {
                for(var x:page.rowsAs(State.Audit.class)) grid.add(card(u,u.heading(auditAction(x.action())),
                    copy(u,t("audit",x.sequence(),date(x.time()),s.display(x.actor()),s.display(x.target()),s.display(x.before()),s.display(x.after())))));
            }
            default -> throw new IllegalStateException(op.name());
        }
        if(!grid.children().isEmpty()) main.add(grid);
        return rail;
    }
    private Component auditAction(String key) {
        String code="goshopping.ui.event."+key;
        if(net.minecraft.client.resources.language.I18n.exists(code)) return Text.key(code);
        String[] pair=key.split("\\.",2);
        if(pair.length==2) {
            String action=pair[1].toUpperCase(Locale.ROOT);
            if(pair[0].equals("catalog")) {
                if(action.equals("UPDATE")) return t("edit");
                if(action.equals("CREATE")) return t("create");
                if(Set.of("SET","ADD","REMOVE","UNLIMITED").contains(action)) return t("stock."+action);
            }
            if(net.minecraft.client.resources.language.I18n.exists("goshopping.ui."+action)) return t(action);
            if(net.minecraft.client.resources.language.I18n.exists("goshopping.ui."+key)) return t(key);
        }
        return t("transaction");
    }
    private void filter(Node main,List<String> options) {
        var q=s.route.query();
        var selected=new Value<>(Math.max(0,options.indexOf(q.filter())));
        main.add(new Controls(u).group(Controls.Group.TABS,options.stream().map(x->
            new Ui.Option(t(x.isEmpty()?"all":x.equals("eligibility")?"eligibilityGroup":x))).toList(),selected,false));
        selected.watch(u.life(),v->s.filter(q.search(),options.get(v),0));
    }

    private Node inspect(Op next,UUID id) {
        return button(u,next.name(),()->{
            s.path.push(s.route);
            if(s.path.size()>16) s.path.removeLast();
            s.load(new Route(next).filter(id.toString(),"",0));
        });
    }
    private Node moderate(String action,UUID id,long revision) {
        return moderate(action,id,revision,true);
    }
    private Node moderate(String action,UUID id,long revision,boolean enabled) {
        return u.button(t(action),()->decision(MODERATE,action,id,revision)).size(Ui.Size.SMALL)
            .available(()->enabled,()->t("returning")).build();
    }
    private void decision(Op action,String key,UUID id,long revision) {
        new Sheet(s,action,key).show(true,f->{
            f.note(s.display(id));
            if(key.equals("REMOVE")) f.note(t("return"));
            var note=f.field("reason","",96);
            return ()->new Intent(id.toString(),revision,0,0,false,key,note.get(),"");
        });
    }
    private Node report(ReviewRow x) {
        var r=x.report();
        Node card=card(u,titleRow(u,u.heading(t("snapshot")),u.badge(t(r.status().name()),Ui.Tone.INFO)),copy(u,s.display(r.snapshot().replaceFirst(" / [a-z0-9_.-]+:[a-z0-9_./-]+ "," / "))),
            copy(u,t("report",reasonName(r.category()),plain(r.comment()),plain(x.owner()),plain(x.reporter()),date(r.time()))),
            s.identity(u,r.target()),inspect(r.listing()?LOTS:STORES,r.target()));
        if(r.status()==Review.OPEN) {
            dock(u,card,actions(u,review("DISMISSED",r),review("RESOLVED",r),review("ACTION_TAKEN",r)));
        } else card.add(copy(u,t("pair",s.display(r.reviewer()),plain(r.reason()))));
        return card;
    }

    private Node review(String key,Report r) {
        return button(u,key,()->decision(REVIEW,key,r.id(),r.revision()));
    }
    private Node metric(String key,long amount) {
        return card(u,u.label(t(key)),u.display(s.money(amount),1.5f)).padding(12).gap(9);
    }
    private void overview(Node main) {
        var o=page.detailAs(Operations.Overview.class);
        var totals=o.totals();
        main.add(grid(u,3).add(metric("supply",o.supply())).add(metric("minted",totals.minted())).add(metric("burned",totals.burned())));
        Node money=card(u,u.heading(t("distribution")),
            u.badge(t("discrepancy",totals.discrepancy().toString()),totals.discrepancy().signum()==0?Ui.Tone.SUCCESS:Ui.Tone.DANGER));
        Node activity=card(u,u.heading(t("activity")));
        for(var section:List.of(JSON.toJsonTree(totals).getAsJsonObject(),JSON.toJsonTree(o).getAsJsonObject())) {
            for(var field:section.entrySet()) {
                String key=field.getKey();
                if(Set.of("totals","supply","minted","burned","discrepancy").contains(key)) continue;
                boolean funds=Set.of("balances","held","requests","fees","taxes","pendingFunds").contains(key);
                Component value=funds?s.money(field.getValue().getAsLong()):plain(field.getValue().getAsString());
                (funds?money:activity).add(u.row(u.label(t("metric."+key)).flex(1,1),u.label(value)));
            }
        }
        dock(u,money,footer(u,u.space(0,0),button(u,"HOLDS",()->s.go(HOLDS))));
        dock(u,activity,footer(u,u.space(0,0),button(u,"REPORTS",()->s.go(REPORTS))));
        main.add(grid(u,2).add(money.padding(10).gap(5)).add(activity.padding(10).gap(5)));
        Node files=row(u);
        for(String key:List.of("settings.export","settings.import","catalog.export","catalog.import","replace"))
            files.add(button(u,key,()->Sheet.confirm(s,EXCHANGE,key,t("exchange"),
                new Intent("",0,0,0,key.equals("replace"),key.equals("replace")?"catalog.import":key,"",""))));
        main.add(u.heading(t("files"))).add(files);
    }

    private void member(boolean trust,String old) {
        new Sheet(s,trust?TRUST:SET,old==null?"add":"REMOVE").show(old!=null,f->{
            if(old!=null) f.note(trust?s.display(old):plain(old));
            Supplier<String> value=old==null?f.field(trust?"uuid":"term","",trust?36:48):()->old;
            return ()->{
                if(trust) return new Intent(UUID.fromString(value.get()).toString(),0,0,0,old==null,"","","");
                Rules.text(value.get(),48);
                Rules.check(!value.get().contains(","),Code.SETTING);
                return new Intent("blocked",0,0,0,old==null,"member","",value.get());
            };
        });
    }

    private void settings(Node main,Node grid) {
        var tabs=new ArrayList<>(GROUPS);
        tabs.addFirst("");
        filter(main,tabs);
        main.add(copy(u,t("rules")));
        var sections=new LinkedHashMap<String,Node>();
        for(Setting x:page.rowsAs(Setting.class)) {
            String k=x.key(), section=Presentation.group(k);
            Node group=sections.computeIfAbsent(section,groupKey->{
                Node rows=grid(u,2).gap(6);
                grid.add(card(u,u.heading(t(groupKey.equals("eligibility")?"eligibilityGroup":groupKey)),
                    u.divider(false),rows).padding(9).gap(6));
                return rows;
            });
            boolean members=k.equals("trusted") || k.equals("blocked");
            Component value=members?plain(""+Policy.csv(x.value(),128).size()):
                x.value().equals("true")?t("yes"):x.value().equals("false")?t("no"):s.display(x.value());
            Node line=u.row(u.label(t("key."+k)).flex(1,1),u.label(value).limits(0,0,104,20)).gap(5);
            if(members) line.add(button(u,"manage",()->s.go(k.equals("trusted")?TRUSTED:BLOCKED)).flex(0,0));
            group.add(line.add(button(u,"edit",()->setting(x)).size(46,20).flex(0,0)));
        }
    }
    private void setting(Setting x) {
        String k=x.key();
        new Sheet(s,SET,"key."+k).show(true,f->{
            f.note(t("initial",plain(x.initial()),t("bounds."+k)));
            Supplier<String> input;
            if(k.equals("trusted")) {
                var list=Policy.csv(x.value(),128);
                List<String> players=new ArrayList<>();
                for(int j=0;j<list.size();j++) {
                    String name=page.names().getOrDefault(list.get(j),"");
                    players.add(name.isBlank() || ID.matcher(name).matches()?"#"+j:name);
                }
                f.note(t("trustedNames"));
                input=f.field("value",String.join(",",players),5000);
            } else if(x.initial().equals("true") || x.initial().equals("false")) {
                var flag=f.toggle("enabled",Boolean.parseBoolean(x.value()));
                input=()->flag.get().toString();
            } else if(x.initial().matches("[0-9]+")) {
                var number=f.integer("amount",number(x.value(),0,Long.MAX_VALUE),0,Long.MAX_VALUE);
                input=()->Long.toString(number.getAsLong());
            } else input=f.field("value",x.value(),5000);
            return ()->new Intent(k,0,0,0,false,k.equals("trusted")?"players":"","",input.get());
        });
    }

    private Node categoryCard(CategoryRow entry,boolean up,boolean down) {
        Category c=entry.category();
        var item=emblem(c);
        boolean filtered=!s.route.query().search().isBlank();
        String toggle=c.enabled()?"DISABLE":"ENABLE";
        var info=u.column(u.heading(categoryName(c)),u.label(plain(Text.locale().getLanguage().equals("zh")?c.en():c.zh())));
        Node box=card(u,u.row(preview(u,()->item,false,28,true),info.flex(1,1),
            u.badge(t(c.enabled()?"enabled":"disabled"),Ui.Tone.INFO)),
            titleRow(u,u.label(t("uses",entry.uses())),u.label(c.id().startsWith("legacy:")?t("imported"):Component.empty())));
        return dock(u,box,u.column(actions(u,
            u.button(t("up"),()->categoryChange(c,"UP","up")).size(Ui.Size.SMALL).available(()->!filtered && up,()->null).build(),
            u.button(t("down"),()->categoryChange(c,"DOWN","down")).size(Ui.Size.SMALL).available(()->!filtered && down,()->null).build(),
            button(u,toggle,()->categoryChange(c,toggle,toggle))),
            actions(u,button(u,"deleteCategory",()->categoryChange(c,"DELETE","deleteCategory")),
                primary(u,"edit",()->editCategory(c)))).gap(4));
    }
    private void categoryChange(Category c,String action,String label) {
        Sheet.confirm(s,CATEGORY,label,t("pair",categoryName(c),t(action.equals("DELETE")?"deleteRule":"categoryHint")),
            new Intent(c.id(),0,0,0,false,action,"",""));
    }
    private void editCategory(Category old) {
        boolean create=old==null;
        new Sheet(s,CATEGORY,create?"newCategory":"editCategory").show(false,f->{
            var zh=f.field("categoryZh",create?"":old.zh(),48);
            var en=f.field("categoryEn",create?"":old.en(),48);
            f.note(t("categoryIcon"));
            var icon=f.item(false,create?null:new Sheet.Pick("#",emblem(old)));
            var enabled=f.toggle("enabled",create || old.enabled());
            return ()->new Intent(create?"":old.id(),0,0,0,enabled.get(),create?"CREATE":"UPDATE",
                icon.get().key(),JSON.toJson(List.of(en.get(),zh.get())));
        });
    }

    private Node offer(Catalog.View v) {
        var d=v.definition();
        Node header=u.row();
        if(!d.stacks().isEmpty()) {
            var item=d.stacks().getFirst();
            header.add(icon(u,()->stack(item.spec()),false));
        } else header.add(u.space(16,16));
        header.add(u.label(()->definitionName(d),1,START,true).flex(1,1))
            .add(u.badge(t(d.enabled()?"enabled":"disabled"),Ui.Tone.INFO));
        Node box=card(u,header,description(u,d.description()),
            titleRow(u,u.heading(s.money(d.price())),categoryLabel(u,s.category(d.category())).size(124,20)));
        if(d.kind()!=Kind.REWARD) box.add(fixed(u,d.limit()==0?t("noQuota"):t("quota",t(d.period().name()),d.limit()),1));
        boolean unfiltered=s.route.query().search().isEmpty();
        var entries=page.rowsAs(Catalog.View.class);
        boolean up=!unfiltered || s.route.query().page()>0 || !entries.getFirst().equals(v);
        boolean down=!unfiltered || page.more() || !entries.getLast().equals(v);
        Node controls=u.column().gap(4);
        if(d.kind()==Kind.SYSTEM) {
            box.add(fixed(u,t("currentStock",v.stock()==null?t("unlimited"):plain(v.stock().toString())),1));
            controls.add(actions(u,button(u,"stock.SET",()->catalog(d,"SET")),button(u,"stock.ADD",()->catalog(d,"ADD"))));
            controls.add(actions(u,button(u,"stock.REMOVE",()->catalog(d,"REMOVE")),
                button(u,"stock.UNLIMITED",()->catalog(d,"UNLIMITED"))));
        }
        if(d.kind()!=Kind.REWARD)
            controls.add(actions(u,button(u,"RESET",()->catalog(d,"RESET")),button(u,"DUPLICATE",()->catalog(d,"DUPLICATE"))));
        String toggle=d.enabled()?"DISABLE":"ENABLE";
        controls.add(actions(u,move(d,"up",up),move(d,"down",down),button(u,toggle,()->catalog(d,toggle))));
        Node bottom=actions(u,button(u,"DELETE",()->catalog(d,"DELETE")));
        if(d.kind()==Kind.REWARD) bottom.add(button(u,"DUPLICATE",()->catalog(d,"DUPLICATE")).size(0,20).flex(1,1));
        bottom.add(primary(u,"edit",()->definition(d)).size(0,20).flex(1,1));
        return dock(u,box,controls.add(bottom));
    }

    private Node move(Definition d,String key,boolean enabled) {
        return u.button(t(key),()->catalog(d,key)).size(Ui.Size.SMALL).available(()->enabled,()->null).build();
    }

    private Component definitionName(Definition d) {
        if(!d.name().isBlank()) return plain(d.name());
        if(d.stacks().isEmpty()) return t("rewardAmount");
        var item=d.stacks().getFirst();
        return t("units",stack(item.spec()).getHoverName(),item.count());
    }
    private void catalog(Definition d,String action) {
        boolean stock=Set.of("SET","ADD","REMOVE","UNLIMITED").contains(action);
        new Sheet(s,CATALOG,stock?"stock."+action:action).show(true,f->{
            f.note(definitionName(d));
            Supplier<String> arg;
            if(stock || action.equals("RESET")) {
                if(action.equals("RESET")) f.note(t("resetWarning"));
                var reason=f.field("reason","",64);
                if(!stock || action.equals("UNLIMITED")) arg=reason;
                else {
                    var n=f.integer("amount",0,0,Long.MAX_VALUE);
                    arg=()->n.getAsLong()+" "+reason.get();
                }
            } else arg=()->action.equals("DELETE")?"confirm":"";
            return ()->new Intent(d.id(),0,0,0,false,action,"",arg.get());
        });
    }

    private void definition(Definition old) {
        boolean create=old==null;
        Kind kind=op==OFFERS?Kind.SYSTEM:op==RECYCLING?Kind.BUYBACK:Kind.REWARD;
        boolean reward=kind==Kind.REWARD;
        new Sheet(s,CATALOG,create?"create":"edit").show(false,f->{
            String id=create?"":old.id();
            List<Selection> selections=new ArrayList<>();
            Map<String,ItemStack> images=new HashMap<>();
            if(!create) for(var item:old.stacks()) {
                String key="#"+selections.size();
                selections.add(new Selection(key,item.count()));
                images.put(key,stack(item.spec()));
            }
            var group=f.category(create?(reward?"goshopping:daily":"goshopping:other"):old.category(),create);
            stacks(f,selections,images,reward);
            var name=f.field("name",create?"":old.name(),96);
            var description=f.field("description",create?"":old.description(),512);
            var price=f.integer(reward?"rewardAmount":"price",create?(reward?0:1):old.price(),reward?0:1,s.info.cap());
            LongSupplier limit=reward?()->0:f.integer("limit",create?0:old.limit(),0,Integer.MAX_VALUE);
            Supplier<Periods> period=reward?()->Periods.DAY:f.select("period",List.of(Periods.values()),
                create?Periods.DAY:old.period(),p->t(p.name()));
            var enabled=f.toggle("enabled",!create && old.enabled());
            return ()->{
                String category=group.get();
                Rules.check(!category.isBlank() && (reward?price.getAsLong()>0 || !selections.isEmpty():selections.size()==1),Code.CONTENT);
                Draft draft=new Draft(id,kind,name.get(),description.get(),category,create?0:old.order(),
                    enabled.get(),price.getAsLong(),(int)limit.getAsLong(),period.get(),List.copyOf(selections));
                return new Intent(id,0,0,0,false,create?"CREATE":"UPDATE","",JSON.toJson(draft));
            };
        });
    }
    private void stacks(Sheet f,List<Selection> items,Map<String,ItemStack> images,boolean reward) {
        Ui view=f.ui();
        Node list=view.column();
        f.add(list);
        class Stacks {
            void redraw() {
                list.clear();
                for(int j=0;j<items.size();j++) {
                    int index=j;
                    Selection choice=items.get(index);
                    ItemStack item=images.get(choice.source());
                    var count=new Controls(view).integer(t("quantity"),choice.count(),1,item.getMaxStackSize(),1,true,n->{
                        items.set(index,new Selection(choice.source(),(int)n.orElse(0)));
                        f.changed();
                    });
                    list.add(view.card(false,true,false,view.row(icon(view,()->item,false),
                        view.label(item.getHoverName()).flex(1,1),button(view,"REMOVE",()->{
                            items.remove(index); f.changed(); redraw();
                        })),count));
                }
            }
            void pick(boolean registry) {
                f.picker(registry,p->{
                    if(!reward) items.clear();
                    if(items.size()>=16) { s.toast(Ui.Tone.WARNING,error(Code.LIMIT)); return; }
                    images.keySet().removeIf(key->items.stream().noneMatch(x->x.source().equals(key)));
                    images.put(p.key(),p.stack());
                    items.add(new Selection(p.key(),1));
                    f.changed();
                    redraw();
                });
            }
        }
        Stacks editor=new Stacks();
        editor.redraw();
        f.add(row(view,button(view,"inventory",()->editor.pick(false)),button(view,"registry",()->editor.pick(true))));
    }
}
