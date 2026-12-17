package com.pvpcycle;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Todo lo que solo existe en el cliente (tecla L, recepción de datos del panel). */
public class ClientHooks {
    static final KeyMapping OPEN = new KeyMapping("key.pvpcycle.panel", InputConstants.Type.KEYSYM,
            InputConstants.KEY_L, "key.categories.pvpcycle");

    static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(OPEN));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick());
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        while (OPEN.consumeClick()) {
            if (mc.player != null && mc.screen == null) {
                PacketDistributor.sendToServer(new ActionPayload(0, AdminScreen.ZERO, 0));
            }
        }
    }

    static void onPanel(PanelPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AdminScreen s) s.setRows(p.rows());
        else if (p.open()) mc.setScreen(new AdminScreen(p.rows()));
    }

    static void onProfile(ProfilePayload p) {
        if (Minecraft.getInstance().screen instanceof AdminScreen s) s.setProfile(p);
    }
}
