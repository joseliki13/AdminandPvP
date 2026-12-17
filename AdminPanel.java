package com.pvpcycle;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/** Lógica del servidor para el admin panel: acceso, jugadores conocidos, baneos, congelar y perfiles. */
public class AdminPanel {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    static Supplier<String> password = () -> "";

    static class Rec {
        String name = "?";
        String textures = "";
    }

    static class Store {
        Set<String> admins = new LinkedHashSet<>();
        Map<String, Rec> players = new LinkedHashMap<>();
        Set<String> frozen = new LinkedHashSet<>();
    }

    private static Store store = new Store();
    private static Path file;
    private static final Map<UUID, Vec3> anchors = new HashMap<>();
    private static final Map<UUID, Integer> fails = new HashMap<>();
    private static final Map<UUID, Long> locked = new HashMap<>();
    private static int ticks;

    // ---------------------------------------------------------------- registro
    static void registerEvents(IEventBus bus) {
        bus.addListener(AdminPanel::onCommands);
        bus.addListener(AdminPanel::onLogin);
        bus.addListener(AdminPanel::onLogout);
        bus.addListener(AdminPanel::onTick);
        bus.addListener(AdminPanel::onAttack);
        bus.addListener(AdminPanel::onRightBlock);
        bus.addListener(AdminPanel::onLeftBlock);
        bus.addListener(AdminPanel::onRightItem);
        bus.addListener(AdminPanel::onEntityInteract);
        bus.addListener(AdminPanel::onBreak);
    }

    // ---------------------------------------------------------------- guardado
    static void load(MinecraftServer s) {
        file = s.getWorldPath(LevelResource.ROOT).resolve("pvpcycle-panel.json");
        store = new Store();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                Store loaded = GSON.fromJson(r, Store.class);
                if (loaded != null) store = loaded;
            } catch (Exception e) {
                LOG.error("No se pudo leer pvpcycle-panel.json", e);
            }
        }
        if (store.admins == null) store.admins = new LinkedHashSet<>();
        if (store.players == null) store.players = new LinkedHashMap<>();
        if (store.frozen == null) store.frozen = new LinkedHashSet<>();
        anchors.clear();
    }

    static void save() {
        if (file == null) return;
        try {
            Files.writeString(file, GSON.toJson(store));
        } catch (IOException e) {
            LOG.error("No se pudo guardar pvpcycle-panel.json", e);
        }
    }

    static boolean isAdmin(ServerPlayer p) {
        return p != null && store.admins.contains(p.getStringUUID());
    }

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), false);
    }

    // ---------------------------------------------------------------- comandos
    private static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("adminpanel")
                .executes(c -> {
                    c.getSource().sendFailure(Component.literal("Uso: /adminpanel <contraseña>"));
                    return 0;
                })
                .then(Commands.argument("password", StringArgumentType.greedyString())
                        .executes(c -> login(c.getSource(), StringArgumentType.getString(c, "password")))));
        d.register(Commands.literal("adminpanelrevoke")
                .requires(s -> s.hasPermission(4) || isAdmin(s.getPlayer()))
                .then(Commands.argument("jugador", StringArgumentType.word())
                        .executes(c -> revoke(c.getSource(), StringArgumentType.getString(c, "jugador")))));
    }

    private static int login(CommandSourceStack src, String pw) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("Solo los jugadores pueden usar este comando."));
            return 0;
        }
        String real = password.get() == null ? "" : password.get().trim();
        if (real.isEmpty()) {
            src.sendFailure(Component.literal("El admin panel está desactivado: falta adminPassword en config/pvpcycle-common.toml"));
            return 0;
        }
        if (isAdmin(p)) {
            src.sendSuccess(() -> Component.literal("Ya tienes acceso. Pulsa la tecla L.").withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        long now = System.currentTimeMillis();
        Long lock = locked.get(p.getUUID());
        if (lock != null && now < lock) {
            src.sendFailure(Component.literal("Demasiados intentos. Espera un minuto."));
            return 0;
        }
        boolean ok = MessageDigest.isEqual(pw.getBytes(StandardCharsets.UTF_8), real.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            int n = fails.merge(p.getUUID(), 1, Integer::sum);
            if (n >= 5) {
                locked.put(p.getUUID(), now + 60_000L);
                fails.remove(p.getUUID());
            }
            LOG.warn("Intento fallido de /adminpanel de {}", p.getGameProfile().getName());
            src.sendFailure(Component.literal("Contraseña incorrecta."));
            return 0;
        }
        fails.remove(p.getUUID());
        store.admins.add(p.getStringUUID());
        save();
        LOG.info("{} ha obtenido acceso al admin panel", p.getGameProfile().getName());
        src.sendSuccess(() -> Component.literal("¡Acceso concedido para siempre! Pulsa la tecla L para abrir el panel.")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int revoke(CommandSourceStack src, String who) {
        if (who.equalsIgnoreCase("all")) {
            int n = store.admins.size();
            store.admins.clear();
            save();
            src.sendSuccess(() -> Component.literal("Acceso quitado a " + n + " persona(s)."), false);
            return n;
        }
        for (Map.Entry<String, Rec> e : store.players.entrySet()) {
            if (e.getValue().name.equalsIgnoreCase(who)) {
                boolean had = store.admins.remove(e.getKey());
                save();
                src.sendSuccess(() -> Component.literal(had ? "Acceso quitado a " + who : who + " no tenía acceso."), false);
                return had ? 1 : 0;
            }
        }
        src.sendFailure(Component.literal("No conozco a ese jugador."));
        return 0;
    }

    // ---------------------------------------------------------------- eventos
    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        String tex = "";
        for (Property pr : p.getGameProfile().getProperties().get("textures")) {
            tex = pr.value();
            break;
        }
        String name = p.getGameProfile().getName();
        Rec r = store.players.get(p.getStringUUID());
        if (r == null || !name.equals(r.name) || !tex.equals(r.textures)) {
            if (r == null) r = new Rec();
            r.name = name;
            r.textures = tex;
            store.players.put(p.getStringUUID(), r);
            save();
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        anchors.remove(event.getEntity().getUUID());
    }

    private static void onTick(ServerTickEvent.Post event) {
        ticks++;
        if (store.frozen.isEmpty()) return;
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            if (!store.frozen.contains(p.getStringUUID())) continue;
            Vec3 a = anchors.computeIfAbsent(p.getUUID(), k -> p.position());
            if (p.position().distanceToSqr(a) > 0.0004) {
                p.connection.teleport(a.x, a.y, a.z, p.getYRot(), p.getXRot());
            }
            p.fallDistance = 0;
            if (ticks % 40 == 0) {
                p.displayClientMessage(Component.literal("Estás congelado por un administrador")
                        .withStyle(ChatFormatting.AQUA), true);
            }
        }
    }

    private static boolean isFrozen(Player p) {
        return !p.level().isClientSide && store.frozen.contains(p.getStringUUID());
    }

    private static void guard(Player p, ICancellableEvent e) {
        if (isFrozen(p)) e.setCanceled(true);
    }

    private static void onAttack(AttackEntityEvent e) { guard(e.getEntity(), e); }
    private static void onRightBlock(PlayerInteractEvent.RightClickBlock e) { guard(e.getEntity(), e); }
    private static void onLeftBlock(PlayerInteractEvent.LeftClickBlock e) { guard(e.getEntity(), e); }
    private static void onRightItem(PlayerInteractEvent.RightClickItem e) { guard(e.getEntity(), e); }
    private static void onEntityInteract(PlayerInteractEvent.EntityInteract e) { guard(e.getEntity(), e); }
    private static void onBreak(BlockEvent.BreakEvent e) { guard(e.getPlayer(), e); }

    // ---------------------------------------------------------------- datos para el cliente
    static List<PanelPayload.Row> rows(MinecraftServer s) {
        UserBanList bans = s.getPlayerList().getBans();
        List<PanelPayload.Row> out = new ArrayList<>();
        for (Map.Entry<String, Rec> e : store.players.entrySet()) {
            UUID id;
            try {
                id = UUID.fromString(e.getKey());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            Rec r = e.getValue();
            boolean online = s.getPlayerList().getPlayer(id) != null;
            GameProfile gp = new GameProfile(id, r.name);
            long ban = 0;
            if (bans.isBanned(gp)) {
                UserBanListEntry be = bans.get(gp);
                Date ex = be == null ? null : be.getExpires();
                ban = ex == null ? -1 : Math.max(1, (ex.getTime() - System.currentTimeMillis()) / 60_000L + 1);
            }
            out.add(new PanelPayload.Row(id, r.name, r.textures, online, ban, store.frozen.contains(e.getKey())));
        }
        out.sort(Comparator.comparing((PanelPayload.Row r) -> !r.online())
                .thenComparing(r -> r.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    static void sendPanel(ServerPlayer p, boolean open) {
        PacketDistributor.sendToPlayer(p, new PanelPayload(open, rows(p.server)));
    }

    static ProfilePayload profile(MinecraftServer s, UUID id) {
        Rec rec = store.players.get(id.toString());
        String name = rec == null ? "?" : rec.name;
        List<ItemStack> items = new ArrayList<>(41);
        for (int i = 0; i < 41; i++) items.add(ItemStack.EMPTY);

        ServerPlayer on = s.getPlayerList().getPlayer(id);
        if (on != null) {
            for (int i = 0; i < 41; i++) items.set(i, on.getInventory().getItem(i).copy());
            return new ProfilePayload(id, name, true, on.getHealth(), on.getFoodData().getFoodLevel(),
                    on.experienceLevel, (int) on.getX(), (int) on.getY(), (int) on.getZ(),
                    on.level().dimension().location().toString(), items);
        }

        float hp = 0;
        int food = 0, lvl = 0, x = 0, y = 0, z = 0;
        String dim = "?";
        Path f = s.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
        if (Files.exists(f)) {
            try {
                CompoundTag t = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
                hp = t.getFloat("Health");
                food = t.getInt("foodLevel");
                lvl = t.getInt("XpLevel");
                ListTag pos = t.getList("Pos", Tag.TAG_DOUBLE);
                if (pos.size() >= 3) {
                    x = (int) pos.getDouble(0);
                    y = (int) pos.getDouble(1);
                    z = (int) pos.getDouble(2);
                }
                dim = t.getString("Dimension");
                ListTag inv = t.getList("Inventory", Tag.TAG_COMPOUND);
                for (int i = 0; i < inv.size(); i++) {
                    CompoundTag c = inv.getCompound(i);
                    int slot = c.getByte("Slot");
                    int idx = -1;
                    if (slot >= 0 && slot < 36) idx = slot;
                    else if (slot >= 100 && slot <= 103) idx = 36 + (slot - 100);
                    else if (slot == 150 || slot == -106) idx = 40;
                    if (idx >= 0) items.set(idx, ItemStack.parse(s.registryAccess(), c).orElse(ItemStack.EMPTY));
                }
            } catch (Exception e) {
                LOG.warn("No se pudieron leer los datos de {}", name, e);
            }
        }
        return new ProfilePayload(id, name, false, hp, food, lvl, x, y, z, dim, items);
    }

    // ---------------------------------------------------------------- acciones
    static void handle(Player pl, ActionPayload a) {
        if (!(pl instanceof ServerPlayer p)) return;
        if (!isAdmin(p)) {
            msg(p, "No tienes acceso al admin panel. Usa /adminpanel <contraseña>", ChatFormatting.RED);
            return;
        }
        MinecraftServer s = p.server;
        PvpCycle cycle = PvpCycle.INSTANCE;
        boolean known = store.players.containsKey(a.target().toString());
        switch (a.action()) {
            case 0, 9 -> sendPanel(p, a.action() == 0);
            case 1 -> {
                if (known) PacketDistributor.sendToPlayer(p, profile(s, a.target()));
            }
            case 2 -> {
                if (known) ban(p, a.target(), a.value());
                sendPanel(p, false);
            }
            case 3 -> {
                if (known) unban(p, a.target());
                sendPanel(p, false);
            }
            case 4, 5 -> {
                if (known) freeze(p, a.target(), a.action() == 4);
                sendPanel(p, false);
            }
            case 6 -> {
                if (cycle != null) cycle.togglePause();
            }
            case 7 -> {
                if (cycle != null) cycle.forceSwitch();
            }
            case 8 -> {
                if (cycle != null) cycle.setRemaining((int) Math.max(1, Math.min(a.value(), 7L * 86400L)));
            }
            default -> { }
        }
    }

    private static GameProfile profileOf(MinecraftServer s, UUID id) {
        ServerPlayer on = s.getPlayerList().getPlayer(id);
        if (on != null) return on.getGameProfile();
        return new GameProfile(id, store.players.get(id.toString()).name);
    }

    private static String duration(long minutes) {
        if (minutes % 1440 == 0) return (minutes / 1440) + " día(s)";
        if (minutes % 60 == 0) return (minutes / 60) + " hora(s)";
        return minutes + " minuto(s)";
    }

    private static void ban(ServerPlayer admin, UUID id, long minutesRaw) {
        MinecraftServer s = admin.server;
        String name = store.players.get(id.toString()).name;
        if (id.equals(admin.getUUID())) {
            msg(admin, "No puedes banearte a ti mismo.", ChatFormatting.RED);
            return;
        }
        long minutes = Math.max(1, Math.min(minutesRaw, 5_256_000L));
        Date now = new Date();
        Date exp = new Date(now.getTime() + minutes * 60_000L);
        s.getPlayerList().getBans().add(new UserBanListEntry(profileOf(s, id), now,
                admin.getGameProfile().getName(), exp, "Baneado desde el AdminPanel"));
        ServerPlayer target = s.getPlayerList().getPlayer(id);
        if (target != null) {
            target.connection.disconnect(Component.literal("Has sido baneado durante " + duration(minutes)));
        }
        msg(admin, name + " baneado durante " + duration(minutes), ChatFormatting.GREEN);
    }

    private static void unban(ServerPlayer admin, UUID id) {
        MinecraftServer s = admin.server;
        UserBanList bans = s.getPlayerList().getBans();
        GameProfile gp = profileOf(s, id);
        String name = store.players.get(id.toString()).name;
        if (bans.isBanned(gp)) {
            bans.remove(gp);
            msg(admin, name + " desbaneado", ChatFormatting.GREEN);
        } else {
            msg(admin, name + " no estaba baneado", ChatFormatting.YELLOW);
        }
    }

    private static void freeze(ServerPlayer admin, UUID id, boolean on) {
        String name = store.players.get(id.toString()).name;
        ServerPlayer target = admin.server.getPlayerList().getPlayer(id);
        if (on) {
            if (id.equals(admin.getUUID())) {
                msg(admin, "No puedes congelarte a ti mismo.", ChatFormatting.RED);
                return;
            }
            store.frozen.add(id.toString());
            anchors.remove(id);
            if (target != null) msg(target, "Un administrador te ha congelado.", ChatFormatting.AQUA);
            msg(admin, name + " congelado", ChatFormatting.GREEN);
        } else {
            store.frozen.remove(id.toString());
            anchors.remove(id);
            if (target != null) msg(target, "Ya no estás congelado.", ChatFormatting.GREEN);
            msg(admin, name + " descongelado", ChatFormatting.GREEN);
        }
        save();
    }
}
