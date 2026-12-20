package com.goshopping;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import static com.goshopping.Protocol.*;

/** Physical client entry point. The common registrar only retains a stateless receiver. */
@Mod(value="goshopping",dist=Dist.CLIENT)
public final class ShoppingClient {
    private final KeyMapping key=new KeyMapping("key.goshopping.menu",org.lwjgl.glfw.GLFW.GLFW_KEY_K,"key.categories.goshopping");

    /** Registers the in-world shortcut and client-side response sink. */
    public ShoppingClient(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent event) -> event.register(key));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            while (key.consumeClick()) open();
        });
        Protocol.client=ShoppingClient::receive;
    }

    private static void open() {
        var mc=Minecraft.getInstance();
        if(mc.screen!=null || mc.player==null || mc.level==null || mc.getConnection()==null) return;
        if(!mc.getConnection().hasChannel(Request.TYPE) || !mc.getConnection().hasChannel(Response.TYPE)) {
            mc.player.displayClientMessage(Component.translatable("goshopping.ui.incompatible"),false);
            return;
        }
        mc.setScreen(new Storefront());
    }

    private static void receive(Response r) {
        var mc=Minecraft.getInstance();
        if (r.version()!=VERSION) {
            if(mc.screen instanceof Storefront) mc.setScreen(null);
            if(mc.player!=null) mc.player.displayClientMessage(Component.translatable("goshopping.ui.incompatible"),false);
        } else if (r.op()==Op.OPEN) open();
        else if (mc.screen instanceof Storefront screen) screen.receive(r);
    }
}
