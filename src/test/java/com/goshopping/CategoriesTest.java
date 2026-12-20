package com.goshopping;

import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.goshopping.GameData.*;
import static com.goshopping.Catalog.Operation.*;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class CategoriesTest extends GameFixture {
    final String bread="goshopping:bread",food="goshopping:food",custom="orchard:harvest";
    Definition assigned(String id,String category) {
        var d=g.definitions.get(id);
        return new Definition(id,d.kind(),d.name(),d.description(),category,d.order(),d.enabled(),
            d.price(),d.limit(),d.period(),d.stacks());
    }
    @Test void defaultIconsNamesAndCrossLocaleCollisions() {
        assertEquals(6,g.categories.size());
        assertEquals("minecraft:apple",g.categories.get(food).icon().encoded());
        assertEquals(6,c.ordered().stream().map(Category::icon).distinct().count());
        for(String name:List.of(" food ","ＦＯＯＤ","Fo oD","食 物","装备")) {
            code(DUPLICATE,c.category(OP,id(),g.revision,CREATE,custom,name,"精选",named,true));
        }
        code(EMPTY_TEXT,c.category(OP,id(),g.revision,CREATE,custom," ","精选",named,true));
        code(CONTENT,c.category(OP,id(),g.revision,CREATE,"BAD","Food2","精选",named,true));
        code(ITEM,c.category(OP,id(),g.revision,CREATE,custom,"Fruit","水果",new Items.Spec("missing",64),true));
        assertEquals(6,g.categories.size());
    }
    @Test void catalogRevisionAuditsAndSafeRetirement() {
        long stale=g.revision;
        UUID key=id();
        code(FORBIDDEN,c.category(USER,key,stale,CREATE,custom,"Harvest","丰收",named,true));
        var result=ok(c.category(OP,key,stale,CREATE,custom,"Harvest","丰收",named,true));
        assertEquals(result,c.category(OP,key,stale,CREATE,custom,"Harvest","丰收",named,true));
        assertTrue(game.gateway.changed());
        assertFalse(game.gateway.changed());
        code(CONFLICT,c.category(OP,id(),stale,UPDATE,custom,"Special","精选",apple,true));
        for(String entry:List.of(bread,"goshopping:wheat","goshopping:first"))
            ok(catalog(Catalog.Edit.UPDATE,entry,JSON.toJson(assigned(entry,custom))));
        ok(c.category(OP,id(),g.revision,UP,custom,"","",null,false));
        assertEquals(custom,c.ordered().get(5).id());
        ok(c.category(OP,id(),g.revision,DOWN,custom,"","",null,false));
        assertEquals(custom,c.ordered().getLast().id());
        ok(c.category(OP,id(),g.revision,UPDATE,custom,"Special","精选",apple,true));
        ok(c.category(OP,id(),g.revision,DISABLE,custom,"","",null,false));
        code(DISABLED,catalog(Catalog.Edit.UPDATE,"goshopping:second",JSON.toJson(assigned("goshopping:second",custom))));
        code(LOCKED,c.category(OP,id(),g.revision,DELETE,custom,"","",null,false));
        reboot();
        assertEquals(apple,g.categories.get(custom).icon());
        assertEquals("精选",g.categories.get(custom).zh());
        assertFalse(g.categories.get(custom).enabled());
        assertEquals(3,g.definitions.values().stream().filter(d->custom.equals(d.category())).count());
        ok(c.category(OP,id(),g.revision,ENABLE,custom,"","",null,true));
        for(Kind kind:Kind.values()) {
            assertEquals(1,c.browse(A,kind,"",custom,Catalog.Sort.NAME,0,20).size());
        }
        for(String entry:List.of(bread,"goshopping:wheat","goshopping:first"))
            ok(catalog(Catalog.Edit.UPDATE,entry,JSON.toJson(assigned(entry,food))));
        ok(c.category(OP,id(),g.revision,DELETE,custom,"","",null,false));
        assertEquals("category.delete",e.audits(OP,0,1).getFirst().action());
        reboot();
        assertFalse(g.categories.containsKey(custom));
    }
    @Test void previousManifestUpgradesOnceAndRetainsLegacyNames() {
        g.categories.clear();
        g.definitions.put(bread,assigned(bread,"食物"));
        g.definitions.put("goshopping:wheat",assigned("goshopping:wheat","food"));
        g.definitions.put("goshopping:first",assigned("goshopping:first","本周推荐"));
        g.definitions.put("goshopping:second",assigned("goshopping:second","本周 推荐"));
        var tag=new WorldData(e.state).save(new CompoundTag(),null);
        var rows=(ListTag)tag.get("gameplay");
        var header=JsonParser.parseString(new String(((ByteArrayTag)rows.get(0)).getAsByteArray(),UTF_8)).getAsJsonObject();
        header.addProperty("version",1);
        header.getAsJsonArray("sizes").remove(10);
        rows.set(0,new ByteArrayTag(header.toString().getBytes(UTF_8)));
        var data=WorldData.load(tag,null);
        assertNotNull(data.state);
        assertTrue(data.isDirty());
        e=open(data.state);
        connect();
        assertEquals(food,g.definitions.get(bread).category());
        assertEquals(food,g.definitions.get("goshopping:wheat").category());
        var id=g.definitions.get("goshopping:first").category();
        assertEquals(id,g.definitions.get("goshopping:second").category());
        assertEquals("本周推荐",g.categories.get(id).zh());
        reboot();
        assertEquals(id,g.definitions.get("goshopping:first").category());
        assertEquals(7,g.categories.size());
        assertFalse(g.migrated);
    }
    @Test void addonPackIsNamespaceScopedAndAtomic() {
        var category=new Category(custom,"Harvest","丰收",named,3,true);
        String data=JSON.toJson(Map.of("version",1,"categories",List.of(category)));
        code(FORBIDDEN,c.installPack(USER,id(),g.revision,"orchard",data));
        code(CONTENT,c.installPack(OP,id(),g.revision,"another",data));
        long rev=g.revision;
        ok(c.installPack(OP,id(),rev,"orchard",data));
        code(CONFLICT,c.installPack(OP,id(),rev,"orchard",data));
        code(DUPLICATE,c.installPack(OP,id(),g.revision,"orchard",data));
        reboot();
        assertEquals(category,g.categories.get(custom));
    }

    @Test void exchangeValidatesTheEntireGraphAndKeepsComponentIcons() throws Exception {
        var file=dir.resolve("goshopping-content.json");
        var category=new Category(custom,"Harvest","丰收",named,3,true);
        Files.writeString(file,JSON.toJson(new ContentFile(2,g.revision,List.of(assigned(bread,custom)),List.of(category))));
        ok(c.importFile(OP,id(),g.revision,false,true));
        reboot();
        Files.move(file,dir.resolve("import.json"));
        ok(c.exportFile(OP,id()));
        var contents=ContentFile.parse(Files.readString(file),ContentFile.class);
        assertTrue(contents.categories().contains(category));
        Files.writeString(file,JSON.toJson(new ContentFile(2,g.revision,contents.entries(),List.of())));
        code(CONTENT,c.importFile(OP,id(),g.revision,true,true));
        assertEquals(named,g.categories.get(custom).icon());
        Files.writeString(file,JSON.toJson(new ContentFile(2,g.revision,List.of(),List.of(category,category))));
        code(DUPLICATE,c.importFile(OP,id(),g.revision,false,true));
        Files.writeString(file,JSON.toJson(new ContentFile(1,g.revision,List.of(assigned(bread,"食物")),null)));
        ok(c.importFile(OP,id(),g.revision,true,true));
        assertEquals(food,g.definitions.get(bread).category());
        assertEquals(named,g.categories.get(custom).icon());
    }
}
