package com.goshopping;

import java.util.*;
import java.io.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.HolderLookup;
import com.goshopping.Items.Spec;
import com.goshopping.Items.Stack;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class PlayerStorage implements Items.Storage {
    private final MinecraftServer server;

    PlayerStorage(MinecraftServer server) { this.server = server; }

    static Stack encode(ItemStack item, HolderLookup.Provider registries) {
        try {
            check(!item.isEmpty(),ITEM);
            var ops = registries.createSerializationContext(NbtOps.INSTANCE);
            Tag tag = ItemStack.STRICT_SINGLE_ITEM_CODEC.encodeStart(ops,item.copyWithCount(1)).getOrThrow();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeUnnamedTag(tag,new DataOutputStream(bytes));
            check(bytes.size() <= 6144,ITEM);
            Spec spec = new Spec(Base64.getEncoder().encodeToString(bytes.toByteArray()),item.getMaxStackSize());
            check(ItemStack.isSameItemSameComponents(item,decode(spec,registries)),ITEM);
            return new Stack(spec,item.getCount());
        } catch (IOException | RuntimeException | StackOverflowError ex) { throw new Failure(ITEM); }
    }

    static ItemStack decode(Spec spec, HolderLookup.Provider registries) {
        try {
            byte[] data = Base64.getDecoder().decode(spec.encoded());
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(data));
            var tag = NbtIo.read(input,NbtAccounter.create(262144));
            var ops = registries.createSerializationContext(NbtOps.INSTANCE);
            var item = ItemStack.STRICT_SINGLE_ITEM_CODEC.parse(ops,tag).getOrThrow();
            check(input.available() == 0 && !item.isEmpty() && item.getMaxStackSize() == spec.max()
                && tag.equals(ItemStack.STRICT_SINGLE_ITEM_CODEC.encodeStart(ops,item).getOrThrow()),ITEM);
            return item;
        } catch (IOException | RuntimeException | StackOverflowError ex) { throw new Failure(ITEM); }
    }

    @Override public boolean online(UUID id) {
        var p = server.getPlayerList().getPlayer(id);
        return p != null && p.isAlive() && !p.isRemoved();
    }

    @Override public Spec resolve(String id) {
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
            net.minecraft.resources.ResourceLocation.parse(id)).orElseThrow(() -> new Failure(ITEM));
        return encode(new ItemStack(item),server.registryAccess()).spec();
    }

    @Override public String label(Spec spec) {
        var stack = decode(spec,server.registryAccess());
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String name = stack.getHoverName().getString(128).replaceAll("[\\p{Cc}\\p{Cf}§]","").strip();
        return id+" "+name;
    }

    @Override public void validate(Spec spec) { decode(spec,server.registryAccess()); }

    @Override public String category(String label) {
        int space=label.indexOf(' ');
        var id=net.minecraft.resources.ResourceLocation.tryParse(space<0?label:label.substring(0,space));
        if(id==null) return "other";
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if(item==null) return "other";
        var holder=item.builtInRegistryHolder();
        if(holder.is(net.neoforged.neoforge.common.Tags.Items.FOODS)) return "food";
        if(holder.is(net.neoforged.neoforge.common.Tags.Items.TOOLS)
            || holder.is(net.neoforged.neoforge.common.Tags.Items.ARMORS)) return "gear";
        if(holder.is(net.neoforged.neoforge.common.Tags.Items.DUSTS)) return "other";
        // A placeable item (redstone dust, seeds, etc.) need not have a matching block registry entry.
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(id)
            .filter(block -> block.asItem()==item).isPresent()?"blocks":"other";
    }

    @Override public boolean same(Spec a, Spec b) {
        return a.equals(b) || ItemStack.isSameItemSameComponents(decode(a,server.registryAccess()),
            decode(b,server.registryAccess()));
    }

    @Override public Stack[] read(UUID id) {
        var player = server.getPlayerList().getPlayer(id);
        if (player == null || !player.isAlive() || player.isRemoved()) return new Stack[0];
        var slots = player.getInventory().items;
        Stack[] image = new Stack[slots.size()];
        for (int i=0; i<image.length; i++) {
            var stack = slots.get(i);
            if (!stack.isEmpty()) image[i] = encode(stack,server.registryAccess());
        }
        return image;
    }

    @Override public void replace(UUID id, Stack[] expected, Stack[] next) {
        prepare(id,expected,next).run();
    }

    @Override public void pair(Items.Change first, Items.Change second) {
        Runnable debit = prepare(first.player(),first.before(),first.after());
        if (Arrays.equals(second.before(),second.after())) { debit.run(); return; }
        Runnable delivery = prepare(second.player(),second.before(),second.after());
        debit.run();
        delivery.run();
    }

    private Runnable prepare(UUID id, Stack[] expected, Stack[] next) {
        var player = server.getPlayerList().getPlayer(id);
        check(player != null && player.isAlive() && !player.isRemoved(),OFFLINE);
        var inv = player.getInventory();
        ItemStack[] writes = new ItemStack[next.length];
        for (int i=0; i<next.length; i++) {
            if (Objects.equals(expected[i],next[i])) continue;
            writes[i] = next[i] == null ? ItemStack.EMPTY :
                decode(next[i].spec(),server.registryAccess()).copyWithCount(next[i].count());
        }
        check(Arrays.equals(expected,read(id)),CONFLICT);
        // All codecs and comparisons ran before the first slot write.
        return () -> {
            for (int i=0; i<writes.length; i++) if (writes[i] != null) inv.items.set(i,writes[i]);
            inv.setChanged();
        };
    }
}
