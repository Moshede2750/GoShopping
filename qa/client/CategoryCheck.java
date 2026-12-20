package com.goshopping;

import java.util.*;
import com.fenestra.ui.api.engine.*;
import net.minecraft.client.Minecraft;
import static com.goshopping.ClientCheck.*;
import static com.goshopping.Protocol.Op.*;

final class CategoryCheck {
    static Node top(Storefront s) {
        var layers=s.currentScene().root().children();
        return layers.get(layers.size()-2);
    }
    static List<Node> nodes(Node n,String prefix) {
        List<Node> list=new ArrayList<>();
        if(n.id().startsWith(prefix)) list.add(n);
        for(var child:n.children()) list.addAll(nodes(child,prefix));
        return list;
    }
    static void enter(Storefront s,Node node) {
        var scene=s.currentScene();
        check(node!=null && scene.focus(node),"Focus "+action);
        scene.key(true,257,0,0); scene.key(false,257,0,0);
    }
    static void text(Storefront s,int i,String value) {
        var scene=s.currentScene();
        check(scene.focus(nodes(top(s),"input-").get(i)),"Field");
        scene.key(true,269,0,0); scene.key(false,269,0,0);
        for(int k=0;k<12;k++) { scene.key(true,259,0,0); scene.key(false,259,0,0); }
        scene.text(Input.Kind.TEXT,value,0);
    }
    static void selectIcon(Storefront s) {
        var scene=s.currentScene();
        Node grid=nodes(top(s),"canvas-").getFirst().parent();
        check(scene.focus(grid),"Picker");
        scene.key(true,268,0,0); scene.key(false,268,0,0);
        enter(s,grid);
    }
    static void shot(Minecraft mc,String name) throws Exception { snap(mc,"categories/"+name); }
    static void verifyIcon(Storefront s,String name,String icon) {
        var first=s.page.rowsAs(Catalog.View.class).getFirst().definition();
        var c=s.category(first.category());
        check(c.zh().equals(name) && net.minecraft.core.registries.BuiltInRegistries.ITEM
            .getKey(Storefront.emblem(c).getItem()).getPath().equals(icon),"Assignment "+c);
    }
    static void exercise(int n,Storefront s,Minecraft mc) throws Exception {
        var scene=s.currentScene();
        log("Category step "+n+" "+s.state.phase);
        switch(n) {
            case 50,51,52,53 -> {
                shot(mc,"daily-"+s.themeSelection.get());
                if(n==53) { s.themeSelection.set(0); load(s,OFFERS); }
                else s.themeSelection.set(n-49);
            }
            case 54,57,60 -> press(s,"edit");
            case 55,58,61 -> press(s,n==55?"item.food":n==58?"item.farm":"item.daily");
            case 56,59,62 -> {
                check(nodes(top(s),"action-").size()>=6,"Menu options");
                shot(mc,"menu-"+s.route.op());
                s.dismiss(); s.dismiss();
                load(s,n==56?RECYCLING:n==59?REWARDS:CATEGORIES);
            }
            case 63 -> press(s,"newCategory");
            case 64 -> { text(s,0,"珍宝"); text(s,1,"Gems"); press(s,"registry"); }
            case 65 -> { text(s,0,"minecraft:amethyst_shard"); ready=net.minecraft.Util.getMillis()+450; }
            case 66 -> { shot(mc,"picker"); selectIcon(s); }
            case 67 -> { shot(mc,"create"); press(s,"confirm"); }
            case 68 -> { check(!scene.scoped(),"Create"); load(s,OFFERS); }
            case 69 -> press(s,"edit");
            case 70 -> press(s,"item.food");
            case 71 -> { shot(mc,"custom-menu"); enter(s,find(s,top(s),"珍宝")); }
            case 72 -> press(s,"confirm");
            case 73 -> { check(!scene.scoped(),"Assign"); load(s,SYSTEM); }
            case 74 -> {
                verifyIcon(s,"珍宝","amethyst_shard");
                shot(mc,"original");
                load(s,CATEGORIES);
            }
            case 75 -> {
                s.scroll.scroll(0,s.scroll.maxTop()); scene.layoutNow();
                action=89;
            }
            case 89 -> {
                action=76; shot(mc,"created");
                var actions=nodes(top(s),"action-").stream().filter(node->{
                    var label=s.description(node,false);
                    return label!=null && label.getString().equals(Storefront.t("edit").getString());
                }).toList();
                enter(s,actions.getLast());
            }
            case 76 -> { check(scene.scoped(),"Edit category"); text(s,0,"食物"); press(s,"confirm"); }
            case 77 -> {
                check(scene.scoped() && s.state.phase==Presentation.Phase.ERROR,"Duplicate accepted");
                shot(mc,"duplicate");
                text(s,0,"精选好物"); text(s,1,"Special picks"); press(s,"registry");
            }
            case 78 -> { text(s,0,"minecraft:nether_star"); ready=net.minecraft.Util.getMillis()+450; }
            case 79 -> selectIcon(s);
            case 80 -> { shot(mc,"rename"); press(s,"confirm"); }
            case 81 -> {
                check(!scene.scoped(),"Rename");
                liveDelete(s);
            }
            case 82 -> press(s,"confirm");
            case 83 -> {
                check(scene.scoped() && s.state.phase==Presentation.Phase.ERROR,"Deleted in-use");
                shot(mc,"in-use"); s.dismiss(); load(s,SYSTEM);
            }
            case 84 -> {
                verifyIcon(s,"精选好物","nether_star");
                shot(mc,"renamed"); enter(s,find(s,top(s),"精选好物"));
            }
            case 85 -> {
                check(s.page.rows().size()==1,"ID filter"); shot(mc,"filtered");
                size(mc,1600,920,3); stable=null; load(s,DAILY);
            }
            case 86 -> {
                shot(mc,"daily-1600");
                var server=mc.getSingleplayerServer();
                server.execute(()->{
                    var e=GoShopping.engine(server);
                    check(e.settings.set(new Admin("test",()->true),UUID.randomUUID(),e.state.revision,"checkIn","false").ok(),"Disable");
                });
                ready=net.minecraft.Util.getMillis()+900;
            }
            case 87 -> {
                check(!s.info.checkIn(),"No settings invalidation");
                shot(mc,"disabled");
                var server=mc.getSingleplayerServer();
                server.execute(()->{
                    var e=GoShopping.engine(server);
                    check(e.settings.set(new Admin("test",()->true),UUID.randomUUID(),e.state.revision,"checkIn","true").ok(),"Enable");
                });
                ready=net.minecraft.Util.getMillis()+900;
            }
            case 88 -> { step=views.size()+1; startSize(mc,s); }
            case 90 -> load(s,SYSTEM);
            case 91 -> {
                verifyIcon(s,"精选好物","nether_star"); shot(mc,"restart");
                log("RESTART PASS "+java.nio.file.Files.readString(folder.resolve("categories/world.txt")));
                step=999; mc.stop();
            }
            default -> throw new AssertionError("Unexpected action "+n);
        }
    }
    static void liveDelete(Storefront s) {
        var actions=nodes(top(s),"action-").stream().filter(node->{
            var label=s.description(node,false);
            return label!=null && label.getString().equals(Storefront.t("deleteCategory").getString());
        }).toList();
        enter(s,actions.getLast());
    }
}
