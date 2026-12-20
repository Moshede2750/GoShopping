package com.goshopping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static com.goshopping.SettingsService.JSON;

/** Catalog IDs are independent of registry-derived market filters and moderation reasons. */
final class Categories {
    static final int MAX=1030; // Six seeds plus one distinct legacy value per offer.
    static final Comparator<Category> ORDER=Comparator.comparingInt(Category::order).thenComparing(Category::id);
    private static final List<Category> DEFAULTS=defaults();
    private static List<Category> defaults() {
        try {
            return List.of(ContentFile.parse(ContentFile.read(Categories.class.getResourceAsStream(
                "/goshopping-categories.json")),Category[].class));
        } catch(IOException ex) { throw new Failure(IO); }
    }

    static Map<String,Category> seed() {
        Map<String,Category> result=new LinkedHashMap<>();
        DEFAULTS.forEach(c->result.put(c.id(),c));
        return result;
    }

    static void validate(Map<String,Category> categories) {
        check(categories.size()<=MAX,LIMIT);
        Map<String,String> names=new HashMap<>();
        categories.forEach((id,c)->{
            Catalog.identifier(id);
            check(id.length()<=48 && c.id().equals(id) && c.order()>=0 && c.icon()!=null,CONTENT);
            for(String label:List.of(c.en(),c.zh())) {
                String key=Policy.fold(label);
                check(!key.isBlank() && Policy.defaults().plain(label,48,true,false).equals(label),CONTENT);
                String owner=names.putIfAbsent(key,id);
                check(owner==null || owner.equals(id),DUPLICATE);
            }
        });
        check(bytes(categories)<640000,LIMIT);
    }
    static int bytes(Map<String,Category> categories) {
        return JSON.toJson(categories.values()).getBytes(StandardCharsets.UTF_8).length;
    }
    static String alias(Map<String,Category> all,String name) {
        if(all.containsKey(name)) return name;
        String key=Policy.fold(name);
        for(Category c:DEFAULTS) if(all.containsKey(c.id()) && c.id().equals("goshopping:"+key)) return c.id();
        for(Category c:all.values()) if(Policy.fold(c.zh()).equals(key) || Policy.fold(c.en()).equals(key)) return c.id();
        return name;
    }
    // Only the v1 exchange/command and old world reader may intern a new free-form value.
    static Definition migrate(Map<String,Category> all,Definition d) {
        String name=d.category();
        String id=alias(all,name);
        if(!all.containsKey(id)) {
            id="legacy:"+UUID.nameUUIDFromBytes(Policy.fold(name).getBytes(StandardCharsets.UTF_8));
            check(!all.containsKey(id),DUPLICATE);
            all.put(id,new Category(id,name,name,new Items.Spec("minecraft:name_tag",64),all.size(),true));
        }
        return new Definition(d.id(),d.kind(),d.name(),d.description(),id,d.order(),d.enabled(),
            d.price(),d.limit(),d.period(),d.stacks());
    }

    static void upgrade(GameData g) {
        g.categories.putAll(seed());
        g.definitions.replaceAll((id,d)->migrate(g.categories,d));
        g.migrated=true;
    }
}
