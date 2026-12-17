package com.pvpcycle;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@Mod("pvpcycle")
public class PvpCycle {
    static PvpCycle INSTANCE;

    private static final ModConfigSpec.IntValue PEACE, FIGHT;
    private static final ModConfigSpec.ConfigValue<String> PASSWORD;
    private static final ModConfigSpec SPEC;
    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        PEACE = b.comment("Minutos sin PvP").defineInRange("minutosPaz", 40, 1, 1440);
        FIGHT = b.comment("Minutos con PvP").defineInRange("minutosCombate", 20, 1, 1440);
        PASSWORD = b.comment("Contraseña del admin panel. Vacío = panel desactivado. Se usa con /adminpanel <contraseña>")
                .define("adminPassword", "");
        SPEC = b.build();
    }

    private MinecraftServer server;
    private boolean pvp;
    private boolean paused;
    private int ticksLeft;
    private int burst;
    private int syncTick;

    public PvpCycle(IEventBus modBus, ModContainer container) {
        INSTANCE = this;
        container.registerConfig(ModConfig.Type.COMMON, SPEC);
        AdminPanel.password = PASSWORD::get;
        modBus.addListener(this::registerPayloads);
        NeoForge.EVENT_BUS.addListener(this::onStart);
        NeoForge.EVENT_BUS.addListener(this::onStop);
        NeoForge.EVENT_BUS.addListener(this::onTick);
        NeoForge.EVENT_BUS.addListener(this::onDamage);
        NeoForge.EVENT_BUS.addListener(this::onLogin);
        NeoForge.EVENT_BUS.addListener(this::onAttack);
        AdminPanel.registerEvents(NeoForge.EVENT_BUS);
        if (FMLEnvironment.dist == Dist.CLIENT) ClientHooks.init(modBus);
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("2");
        r.playToClient(StatePayload.TYPE, StatePayload.CODEC, (p, c) -> ClientHud.receive(p));
        r.playToClient(PanelPayload.TYPE, PanelPayload.CODEC, (p, c) -> ClientHooks.onPanel(p));
        r.playToClient(ProfilePayload.TYPE, ProfilePayload.CODEC, (p, c) -> ClientHooks.onProfile(p));
        r.playToServer(ActionPayload.TYPE, ActionPayload.CODEC, (p, c) -> AdminPanel.handle(c.player(), p));
    }

    private void onStart(ServerStartedEvent event) {
        server = event.getServer();
        AdminPanel.load(server);
        pvp = false;
        paused = false;
        burst = 0;
        ticksLeft = PEACE.get() * 1200;
    }

    private void onStop(ServerStoppingEvent event) {
        AdminPanel.save();
    }

    private StatePayload state(boolean announce) {
        return new StatePayload(pvp, (ticksLeft + 19) / 20, announce, paused);
    }

    private void switchPhase() {
        pvp = !pvp;
        ticksLeft = (pvp ? FIGHT.get() : PEACE.get()) * 1200;
        burst = 60;
        PacketDistributor.sendToAllPlayers(state(true));
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.playNotifySound(pvp ? SoundEvents.ENDER_DRAGON_GROWL : SoundEvents.PLAYER_LEVELUP,
                        SoundSource.MASTER, 0.7f, 1f);
            }
        }
    }

    // ---- Control desde el admin panel ----
    void togglePause() {
        paused = !paused;
        PacketDistributor.sendToAllPlayers(state(false));
    }

    void forceSwitch() {
        switchPhase();
    }

    void setRemaining(int seconds) {
        ticksLeft = Math.max(1, seconds) * 20;
        PacketDistributor.sendToAllPlayers(state(false));
    }

    private void onTick(ServerTickEvent.Post event) {
        MinecraftServer srv = event.getServer();
        if (!paused && --ticksLeft <= 0) {
            switchPhase();
        } else if (++syncTick % 20 == 0) {
            PacketDistributor.sendToAllPlayers(state(false));
        }
        if (burst > 0 && burst-- % 4 == 0) {
            for (ServerPlayer p : srv.getPlayerList().getPlayers()) {
                p.serverLevel().sendParticles(pvp ? ParticleTypes.FLAME : ParticleTypes.HAPPY_VILLAGER,
                        p.getX(), p.getY() + 1, p.getZ(), 20, 1.0, 0.8, 1.0, 0.02);
            }
        }
    }

    private void onDamage(LivingIncomingDamageEvent event) {
        if (!pvp && event.getEntity() instanceof Player victim
                && event.getSource().getEntity() instanceof Player attacker && attacker != victim) {
            event.setCanceled(true);
        }
    }

    private void onAttack(AttackEntityEvent event) {
        if (!pvp && !event.getEntity().level().isClientSide && event.getTarget() instanceof Player) {
            event.setCanceled(true);
        }
    }

    private void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, state(false));
    }
}
