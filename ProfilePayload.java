package com.pvpcycle;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Perfil e inventario de un jugador. items: 0-35 inventario, 36-39 armadura (botas..casco), 40 mano secundaria. */
public record ProfilePayload(UUID id, String name, boolean online, float health, int food, int level,
                             int x, int y, int z, String dim, List<ItemStack> items) implements CustomPacketPayload {
    public static final Type<ProfilePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("pvpcycle", "profile"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ProfilePayload> CODEC =
            StreamCodec.ofMember(ProfilePayload::write, ProfilePayload::read);

    void write(RegistryFriendlyByteBuf b) {
        b.writeUUID(id);
        b.writeUtf(name);
        b.writeBoolean(online);
        b.writeFloat(health);
        b.writeVarInt(food);
        b.writeVarInt(level);
        b.writeInt(x);
        b.writeInt(y);
        b.writeInt(z);
        b.writeUtf(dim);
        b.writeVarInt(items.size());
        for (ItemStack s : items) ItemStack.OPTIONAL_STREAM_CODEC.encode(b, s);
    }

    static ProfilePayload read(RegistryFriendlyByteBuf b) {
        UUID id = b.readUUID();
        String name = b.readUtf();
        boolean online = b.readBoolean();
        float health = b.readFloat();
        int food = b.readVarInt();
        int level = b.readVarInt();
        int x = b.readInt(), y = b.readInt(), z = b.readInt();
        String dim = b.readUtf();
        int n = b.readVarInt();
        List<ItemStack> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) items.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
        return new ProfilePayload(id, name, online, health, food, level, x, y, z, dim, items);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
