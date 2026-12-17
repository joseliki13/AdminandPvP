package com.pvpcycle;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

public class AdminScreen extends Screen {
    static final UUID ZERO = new UUID(0L, 0L);
    private static final int ROW_H = 22;
    private static final String[] UNITS = {"Minutos", "Horas", "Días"};
    private static final long[] UNIT_MIN = {1L, 60L, 1440L};

    private List<PanelPayload.Row> rows;
    private UUID selected;
    private ProfilePayload profile;
    private final Map<UUID, PlayerSkin> skins = new HashMap<>();

    private EditBox search, banAmount, pvpMinutes;
    private Button unitBtn, banBtn, unbanBtn, freezeBtn, pauseBtn;
    private int unit = 1, scroll, ticks;
    private int listX, listTop, listW, listBottom, rx;
    private ItemStack hovered = ItemStack.EMPTY;

    public AdminScreen(List<PanelPayload.Row> rows) {
        super(Component.literal("Admin Panel"));
        this.rows = rows;
    }

    // ---------------------------------------------------------------- datos
    void setRows(List<PanelPayload.Row> newRows) { this.rows = newRows; }

    void setProfile(ProfilePayload p) {
        if (p.id().equals(selected)) this.profile = p;
    }

    private void send(int action, UUID target, long value) {
        PacketDistributor.sendToServer(new ActionPayload(action, target, value));
    }

    private PanelPayload.Row selectedRow() {
        if (selected == null) return null;
        for (PanelPayload.Row r : rows) if (r.id().equals(selected)) return r;
        return null;
    }

    private List<PanelPayload.Row> filtered() {
        String q = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT);
        return rows.stream().filter(r -> q.isEmpty() || r.name().toLowerCase(Locale.ROOT).contains(q)).toList();
    }

    private PlayerSkin skin(PanelPayload.Row r) {
        return skins.computeIfAbsent(r.id(), id -> {
            if (r.textures().isEmpty()) return DefaultPlayerSkin.get(id);
            GameProfile gp = new GameProfile(id, r.name());
            gp.getProperties().put("textures", new Property("textures", r.textures()));
            return Minecraft.getInstance().getSkinManager().getInsecureSkin(gp);
        });
    }

    private void select(UUID id) {
        selected = id;
        profile = null;
        send(1, id, 0);
    }

    // ---------------------------------------------------------------- interfaz
    @Override
    protected void init() {
        listX = 8;
        listW = Math.min(150, width / 3);
        listTop = 28;
        listBottom = height - 8;
        rx = listX + listW + 8;

        search = new EditBox(font, listX, 6, listW, 16, Component.literal("Buscar"));
        search.setHint(Component.literal("Buscar jugador..."));
        search.setResponder(s -> scroll = 0);
        addRenderableWidget(search);

        int y1 = 143, y2 = 164, y3 = 198;
        banAmount = new EditBox(font, rx, y1, 40, 18, Component.literal("Cantidad"));
        banAmount.setFilter(s -> s.matches("\\d{0,5}"));
        banAmount.setValue("30");
        addRenderableWidget(banAmount);

        unitBtn = addRenderableWidget(Button.builder(Component.literal(UNITS[unit]), b -> {
            unit = (unit + 1) % 3;
            b.setMessage(Component.literal(UNITS[unit]));
        }).bounds(rx + 44, y1, 54, 18).build());
        banBtn = addRenderableWidget(Button.builder(Component.literal("Banear"), b -> ban())
                .bounds(rx + 102, y1, 56, 18).build());
        unbanBtn = addRenderableWidget(Button.builder(Component.literal("Desbanear"),
                b -> { if (selected != null) send(3, selected, 0); }).bounds(rx + 162, y1, 66, 18).build());
        freezeBtn = addRenderableWidget(Button.builder(Component.literal("Congelar"), b -> toggleFreeze())
                .bounds(rx, y2, 100, 18).build());

        pauseBtn = addRenderableWidget(Button.builder(Component.literal("Pausar"),
                b -> send(6, ZERO, 0)).bounds(rx, y3, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cambiar fase"),
                b -> send(7, ZERO, 0)).bounds(rx + 74, y3, 80, 18).build());
        pvpMinutes = new EditBox(font, rx + 158, y3, 30, 18, Component.literal("Minutos"));
        pvpMinutes.setFilter(s -> s.matches("\\d{0,4}"));
        pvpMinutes.setValue("10");
        addRenderableWidget(pvpMinutes);
        addRenderableWidget(Button.builder(Component.literal("Poner min"), b -> setTimer())
                .bounds(rx + 192, y3, 60, 18).build());
    }

    private void ban() {
        if (selected == null) return;
        try {
            long amount = Long.parseLong(banAmount.getValue());
            if (amount < 1) return;
            send(2, selected, amount * UNIT_MIN[unit]);
        } catch (NumberFormatException ignored) { }
    }

    private void toggleFreeze() {
        PanelPayload.Row r = selectedRow();
        if (r != null) send(r.frozen() ? 5 : 4, r.id(), 0);
    }

    private void setTimer() {
        try {
            long m = Long.parseLong(pvpMinutes.getValue());
            if (m >= 1) send(8, ZERO, m * 60L);
        } catch (NumberFormatException ignored) { }
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        ticks++;
        if (selected != null && ticks % 40 == 0) send(1, selected, 0);
        if (ticks % 100 == 0) send(9, ZERO, 0);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button == 0 && mx >= listX && mx < listX + listW && my >= listTop && my < listBottom) {
            int idx = (int) ((my - listTop + scroll) / ROW_H);
            List<PanelPayload.Row> l = filtered();
            if (idx >= 0 && idx < l.size()) select(l.get(idx).id());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (mx >= listX && mx < listX + listW && my >= listTop && my < listBottom) {
            scroll = Math.max(0, scroll - (int) (scrollY * ROW_H));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    private String statusText(PanelPayload.Row r) {
        String s = r.online() ? "En línea" : "Desconectado";
        if (r.banLeft() != 0) s += " | BAN";
        if (r.frozen()) s += " | CONGELADO";
        return s;
    }

    private int statusColor(PanelPayload.Row r) {
        if (r.banLeft() != 0) return 0xFFFF5555;
        if (r.frozen()) return 0xFF55FFFF;
        return r.online() ? 0xFF55FF55 : 0xFF888888;
    }

    private void slot(GuiGraphics g, ItemStack stack, int x, int y, int mx, int my) {
        g.fill(x, y, x + 18, y + 18, 0xFF202020);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF555555);
        if (mx >= x && mx < x + 18 && my >= y && my < y + 18) {
            g.fill(x + 1, y + 1, x + 17, y + 17, 0x55FFFFFF);
            if (!stack.isEmpty()) hovered = stack;
        }
        if (!stack.isEmpty()) {
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(font, stack, x + 1, y + 1);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        PanelPayload.Row sel = selectedRow();
        boolean has = sel != null;
        unitBtn.active = has;
        banBtn.active = has;
        unbanBtn.active = has;
        freezeBtn.active = has;
        freezeBtn.setMessage(Component.literal(has && sel.frozen() ? "Descongelar" : "Congelar"));
        StatePayload st = ClientHud.state;
        pauseBtn.setMessage(Component.literal(st != null && st.paused() ? "Reanudar" : "Pausar"));

        super.render(g, mx, my, pt);
        hovered = ItemStack.EMPTY;

        // ---- lista de jugadores
        List<PanelPayload.Row> list = filtered();
        int maxScroll = Math.max(0, list.size() * ROW_H - (listBottom - listTop));
        if (scroll > maxScroll) scroll = maxScroll;
        g.fill(listX, listTop, listX + listW, listBottom, 0x90000000);
        g.enableScissor(listX, listTop, listX + listW, listBottom);
        int y = listTop - scroll;
        for (PanelPayload.Row r : list) {
            if (y + ROW_H >= listTop && y <= listBottom) {
                if (r.id().equals(selected)) g.fill(listX, y, listX + listW, y + ROW_H - 1, 0x55FFFFFF);
                else if (mx >= listX && mx < listX + listW && my >= y && my < y + ROW_H) {
                    g.fill(listX, y, listX + listW, y + ROW_H - 1, 0x25FFFFFF);
                }
                PlayerFaceRenderer.draw(g, skin(r), listX + 3, y + 3, 16);
                g.drawString(font, r.name(), listX + 24, y + 2, r.online() ? 0xFFFFFFFF : 0xFFAAAAAA, false);
                g.drawString(font, font.plainSubstrByWidth(statusText(r), listW - 28), listX + 24, y + 12,
                        statusColor(r), false);
            }
            y += ROW_H;
        }
        g.disableScissor();

        // ---- cabecera y perfil
        if (sel == null) {
            g.drawString(font, "Selecciona un jugador de la lista", rx, 12, 0xFFAAAAAA, false);
        } else {
            PlayerFaceRenderer.draw(g, skin(sel), rx, 6, 28);
            g.drawString(font, Component.literal(sel.name()).withStyle(ChatFormatting.BOLD), rx + 34, 9, 0xFFFFFFFF, false);
            String stt = statusText(sel);
            if (sel.banLeft() > 0) stt += " (" + sel.banLeft() + " min)";
            if (sel.banLeft() < 0) stt += " (permanente)";
            g.drawString(font, stt, rx + 34, 21, statusColor(sel), false);

            if (profile != null && sel.id().equals(profile.id())) {
                String dim = profile.dim().replace("minecraft:", "");
                g.drawString(font, String.format(Locale.ROOT, "Vida %.1f   Comida %d   Nivel %d",
                        profile.health(), profile.food(), profile.level()), rx, 41, 0xFFDDDDDD, false);
                g.drawString(font, "Pos " + profile.x() + ", " + profile.y() + ", " + profile.z() + "  (" + dim + ")",
                        rx, 51, 0xFFDDDDDD, false);
                List<ItemStack> it = profile.items();
                int iy = 63;
                if (it.size() >= 41) {
                    for (int r = 0; r < 3; r++)
                        for (int c = 0; c < 9; c++) slot(g, it.get(9 + r * 9 + c), rx + c * 18, iy + r * 18, mx, my);
                    for (int c = 0; c < 9; c++) slot(g, it.get(c), rx + c * 18, iy + 57, mx, my);
                    int ax = rx + 170;
                    slot(g, it.get(39), ax, iy, mx, my);
                    slot(g, it.get(38), ax + 18, iy, mx, my);
                    slot(g, it.get(37), ax, iy + 18, mx, my);
                    slot(g, it.get(36), ax + 18, iy + 18, mx, my);
                    slot(g, it.get(40), ax, iy + 36, mx, my);
                }
            } else {
                g.drawString(font, "Cargando inventario...", rx, 41, 0xFF888888, false);
            }
        }

        // ---- temporizador
        String t = "Temporizador PvP: sin datos";
        if (st != null) {
            t = "Temporizador PvP: " + (st.pvp() ? "ACTIVADO" : "DESACTIVADO") + " - "
                    + st.seconds() / 60 + ":" + String.format("%02d", st.seconds() % 60)
                    + (st.paused() ? " (PAUSADO)" : "");
        }
        g.drawString(font, t, rx, 187, st != null && st.pvp() ? 0xFFFF5555 : 0xFF55FF77, false);

        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mx, my);
    }
}
