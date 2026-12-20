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
import net.minecraft.core.registries.BuiltInRegistries;

/** A guarded editor with a persistent action row and an optional nested picker. */
final class Sheet {
    private final Storefront screen;
    private boolean dirty, discard, submitting, stale;
    private Component feedback=Component.empty();
    private int generation;
    private Ui u;
    private Node body;
    private Supplier<Intent> build;
    private final Op op;
    private final String label;

    Sheet(Storefront screen,Op op,String label) {
        this.screen=screen;
        this.op=op;
        this.label=label;
    }

    static void confirm(Storefront s,Op op,String label,Component note,Intent intent) {
        new Sheet(s,op,label).show(true,f -> {
            f.note(note);
            return () -> intent;
        });
    }

    void show(boolean danger,Function<Sheet,Supplier<Intent>> form) {
        int height=switch(op) {
            case CATEGORY -> danger?194:286;
            case CATALOG, SAVE_SHOP, REQUEST, LIST -> 340;
            case PURCHASE, BUY, SELL, FULFILL, EDIT -> 280;
            default -> 224;
        };
        var dialog=new PanelScreen.Dialog(354,height,true,false,this::canLeave);
        Function<Ui,Node> formBody=ui -> {
            u=ui;
            screen.dialog(ui);
            body=u.column().flex(0,0);
            build=form.apply(this);
            return body;
        };
        Function<Ui,Node> actions=ui -> u.column(u.label(()->feedback,2,START,false),
            row(u,u.button(()->t(discard?"discard":"cancel"),screen::dismiss).variant(GHOST).build(),
                u.button(()->t(stale?"reload":"confirm"),this::submit)
                    .variant(danger?DANGER:PRIMARY).loading(()->submitting).build(),
                u.label(()->dirty?t("dirty"):Component.empty(),1,END,false))).gap(3);
        if(op==REPORT || op==PURCHASE || op==BUY || op==SELL || op==FULFILL) screen.inspector(t(label),dialog,formBody,actions);
        else if(danger) screen.modal(t(label),dialog,formBody,actions);
        else screen.sheet(t(label),dialog,formBody,actions);
    }

    private boolean canLeave() {
        if(screen.forceDismiss) return true;
        if(submitting) return false;
        if(!dirty || discard) return true;
        discard=true;
        feedback=t("unsaved");
        return false;
    }

    private void submit() {
        if(submitting || screen.busy()) return;
        if(stale) { discard=true; screen.dismiss(); screen.load(screen.route); return; }
        try {
            Intent intent=build.get();
            submitting=true;
            Runnable save=()->screen.send(op,Query.FIRST,intent,data -> {
                dirty=false;
                submitting=false;
                screen.dismiss();
                screen.committed(data,op);
            },this::failed);
            if(op==SET) screen.send(VALIDATE,Query.FIRST,intent,data->save.run(),this::failed);
            else save.run();
        } catch (Rules.Failure ex) { feedback=error(ex.code); }
        catch (ArithmeticException ex) { feedback=error(Code.OVERFLOW); }
        catch (IllegalArgumentException ex) { feedback=error(Code.INVALID); }
        catch (RuntimeException ex) {
            Engine.LOG.error("Editor failure for {}",op,ex);
            submitting=false;
            feedback=error(Code.UNAVAILABLE);
        }
    }
    private void failed(Component msg) {
        submitting=false;
        stale=screen.state.phase==Phase.STALE;
        feedback=stale?t("conflict"):msg;
    }
    Ui ui() { return u; }
    void add(Node node) { body.add(node.flex(0,0)); }
    void note(Component text) { add(copy(u,text)); }
    void preview(Supplier<Component> value) {
        add(u.label(new Supplier<>() {
            int version=-1;
            Component cached;
            public Component get() {
                if(version!=generation) {
                    try { cached=value.get(); }
                    catch (ArithmeticException ex) { cached=error(Code.OVERFLOW); }
                    catch (Rules.Failure ex) { cached=error(ex.code); }
                    version=generation;
                }
                return cached;
            }
        },6,START,false));
    }
    void changed() { generation++; dirty=true; discard=false; if(!stale) feedback=Component.empty(); }
    Supplier<String> field(String key,String initial,int limit) {
        Editor editor=new Editor(initial,Math.max(limit,initial.length()),false,cp->true);
        add(new Field(u,t(key),editor,1).validate(x->x.length()>limit?error(Code.LONG_TEXT):null)
            .change(x->changed()).build());
        return ()->{ Rules.check(editor.text().length()<=limit,Code.LONG_TEXT); return editor.text(); };
    }
    LongSupplier integer(String key,long initial,long min,long max) {
        var value=new Value<>(OptionalLong.of(Math.clamp(initial,min,max)));
        add(new Controls(u).integer(t(key),initial,min,max,1,max<=6336,v->{value.set(v);changed();}));
        return ()->value.get().orElseThrow(()->new Rules.Failure(Code.RANGE));
    }
    Supplier<Boolean> toggle(String key,boolean initial) {
        var selected=new Value<>(initial);
        selected.watch(u.life(),x->changed());
        add(new Controls(u).toggle(t(key),selected,false,()->true));
        return selected;
    }
    <T> Supplier<T> select(String key,List<T> list,T initial,Function<T,Component> name) {
        var selected=new Value<>(Math.max(0,list.indexOf(initial)));
        selected.watch(u.life(),x->changed());
        add(new Controls(u).select(t(key),list.stream().map(x->new Ui.Option(name.apply(x))).toList(),selected));
        return ()->list.get(selected.get());
    }
    Supplier<String> category(String id,boolean create) {
        var choices=screen.page.registry().stream().filter(c->c.enabled() || !create && c.id().equals(id)).toList();
        Category initial=screen.category(id);
        if(initial==null || create && !initial.enabled())
            initial=choices.stream().filter(Category::enabled).findFirst().orElse(null);
        Value<Optional<Category>> selection=new Value<>(Optional.ofNullable(initial));
        selection.watch(u.life(),x->changed());
        Node anchor=u.row().gap(4);
        var select=u.button(()->categoryName(selection.get().orElse(null)),()->{
            screen.popup(anchor,256,Math.min(232,22+choices.size()*26),menu->{
                screen.dialog(menu);
                Node list=menu.column().gap(2).flex(0,0);
                for(Category c:choices) {
                    ItemStack item=emblem(c);
                    list.add(menu.row(Storefront.preview(menu,()->item,false,16,false),
                        menu.button(categoryName(c),()->{
                            selection.set(Optional.of(c));
                            screen.dismiss();
                        }).variant(GHOST).selected(()->selection.get().orElse(null)==c)
                          .available(c::enabled,()->t("disabled")).build().flex(1,1)).gap(3));
                }
                return menu.scroll(list,false,true);
            });
        }).icons("","down").available(()->!choices.isEmpty(),()->t("unknownCategory")).build().flex(1,1);
        add(titleRow(u,u.label(t("category")),button(u,"CATEGORIES",()->{
            if(screen.dismiss()) screen.go(CATEGORIES);
        })));
        add(anchor.add(icon(u,()->emblem(selection.get().orElse(null)),false)).add(select));
        return ()->selection.get().orElseThrow(()->new Rules.Failure(Code.CONTENT)).id();
    }

    record Pick(String key,ItemStack stack,int available) {
        Pick(String key,ItemStack stack) { this(key,stack,0); }
    }
    Supplier<Pick> item(boolean inventoryOnly,Pick initial) {
        var picked=new Value<>(initial);
        Node buttons=row(u,button(u,"inventory",()->picker(false,picked::set)));
        if(!inventoryOnly) buttons.add(button(u,"registry",()->picker(true,picked::set)));
        picked.watch(u.life(),x->changed());
        add(u.row(icon(u,()->picked.get()==null?ItemStack.EMPTY:picked.get().stack(),true),
            u.label(()->picked.get()==null?t("choose"):picked.get().stack().getHoverName(),2,START,true).flex(1,1)));
        add(buttons);
        return () -> {
            Rules.check(picked.get()!=null,Code.ITEM);
            return picked.get();
        };
    }

    void picker(boolean registry,Consumer<Pick> accept) {
        if(screen.busy()) return;
        if(registry) openPicker(null,accept);
        else screen.send(INVENTORY,Query.FIRST,Intent.NONE,data->{
            if(!u.life().closed()) openPicker(data.rowsAs(Slot.class),accept);
        },this::failed);
    }
    private void openPicker(List<Slot> slots,Consumer<Pick> accept) {
        screen.sheet(t("choose"),new PanelScreen.Dialog(420,358),view->{
            screen.dialog(view);
            List<Pick> options=new ArrayList<>();
            if(slots==null) {
                for (var item:BuiltInRegistries.ITEM) {
                    var stack=new ItemStack(item);
                    if(!stack.isEmpty()) options.add(new Pick(BuiltInRegistries.ITEM.getKey(item).toString(),stack));
                    if(options.size()==100000) break;
                }
            } else for(Slot slot:slots) {
                var stack=stack(slot.stack().spec()).copyWithCount(slot.stack().count());
                if(!stack.isEmpty()) {
                    int available=slots.stream().filter(x->x.stack().spec().equals(slot.stack().spec()))
                        .mapToInt(x->x.stack().count()).sum();
                    options.add(new Pick(slot.source(),stack,available));
                }
            }
            ItemPicker picker=new ItemPicker(view,pick->{
                screen.dismiss();
                accept.accept(options.get(pick.index()));
            });
            picker.data(options.stream().map(x->new ItemPicker.Entry(x.stack(),null,true)).toList());
            return picker.build(260,true).flex(0,0);
        },view->button(view,"cancel",screen::dismiss));
    }
}
