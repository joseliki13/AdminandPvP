package com.pvpcycle;

import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid = "pvpcycle", value = Dist.CLIENT)
public class ClientHud {
    private static final int LENGTH = 80;
    static StatePayload state;
    private static int age = LENGTH;

    static void receive(StatePayload payload) {
        state = payload;
        if (payload.announce()) age = 0;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (age < LENGTH) age++;
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        state = null;
        age = LENGTH;
    }

    @SubscribeEvent
    static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (state == null || mc.options.hideGui) return;
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        int color = state.pvp() ? 0xFF5555 : 0x55FF77;

        String timer = String.format("%s %d:%02d%s", state.pvp() ? "PvP ON" : "PvP OFF",
                state.seconds() / 60, state.seconds() % 60, state.paused() ? " (PAUSA)" : "");
        g.pose().pushPose();
        g.pose().translate(w / 2f, 3, 0);
        g.pose().scale(0.65f, 0.65f, 1);
        g.drawCenteredString(mc.font, timer, 0, 0, 0xFF000000 | color);
        g.pose().popPose();

        if (age >= LENGTH) return;
        float t = age + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float in = Math.min(1f, t / 10f);
        float fade = Math.max(0f, Math.min(1f, (LENGTH - t) / 15f));
        int alpha = (int) (255 * fade);
        if (alpha < 8) return;
        int cy = h / 3;

        int half = (int) (w / 2f * in);
        g.fill(w / 2 - half, cy - 24, w / 2 + half, cy + 24, (int) (170 * fade) << 24);
        g.fill(w / 2 - half, cy - 25, w / 2 + half, cy - 24, alpha << 24 | color);
        g.fill(w / 2 - half, cy + 24, w / 2 + half, cy + 25, alpha << 24 | color);

        Random r = new Random(7);
        for (int i = 0; i < 90; i++) {
            double angle = r.nextDouble() * Math.PI * 2;
            double speed = 1.5 + r.nextDouble() * 3.5;
            int x = w / 2 + (int) (Math.cos(angle) * speed * t);
            int y = cy + (int) (Math.sin(angle) * speed * t * 0.5 + 0.015 * t * t);
            int size = 1 + r.nextInt(3);
            int c = i % 3 == 0 ? 0xFFFFFF : i % 3 == 1 ? color : 0xFFCC33;
            g.fill(x, y, x + size, y + size, alpha << 24 | c);
        }

        float scale = 2.5f + (1f - in) * 2f;
        g.pose().pushPose();
        g.pose().translate(w / 2f, cy - 14, 0);
        g.pose().scale(scale, scale, 1);
        g.drawCenteredString(mc.font, state.pvp() ? "¡PVP ACTIVADO!" : "PVP DESACTIVADO", 0, 0, alpha << 24 | color);
        g.pose().popPose();
        g.drawCenteredString(mc.font, state.pvp() ? "¡A pelear!" : "Tiempo de paz", w / 2, cy + 12, alpha << 24 | 0xFFFFFF);
    }
}
