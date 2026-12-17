package com.pvpcycle;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Acciones del cliente al servidor.
 * 0 abrir panel, 1 ver perfil, 2 banear (value = minutos), 3 desbanear, 4 congelar, 5 descongelar,
 * 6 pausar/reanudar temporizador, 7 cambiar de fase ya, 8 poner tiempo restante (value = segundos), 9 refrescar lista
 */
public record ActionPayload(int action, UUID target, long value) implements CustomPacketPayload {
    public static final Type<ActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("pvpcycle", "action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC =
            StreamCodec.ofMember(ActionPayload::write, ActionPayload::read);

    void write(RegistryFriendlyByteBuf b) {
        b.writeVarInt(action);
        b.writeUUID(target);
        b.writeLong(value);
    }

    static ActionPayload read(RegistryFriendlyByteBuf b) {
        return new ActionPayload(b.readVarInt(), b.readUUID(), b.readLong());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
