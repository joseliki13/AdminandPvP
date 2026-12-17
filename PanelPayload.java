package com.pvpcycle;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Lista de jugadores conocidos. open = true abre la pantalla. */
public record PanelPayload(boolean open, List<Row> rows) implements CustomPacketPayload {
    /** banLeft: 0 = no baneado, -1 = permanente, otro = minutos que quedan */
    public record Row(UUID id, String name, String textures, boolean online, long banLeft, boolean frozen) {}

    public static final Type<PanelPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("pvpcycle", "panel"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PanelPayload> CODEC =
            StreamCodec.ofMember(PanelPayload::write, PanelPayload::read);

    void write(RegistryFriendlyByteBuf b) {
        b.writeBoolean(open);
        b.writeVarInt(rows.size());
        for (Row r : rows) {
            b.writeUUID(r.id());
            b.writeUtf(r.name());
            b.writeUtf(r.textures());
            b.writeBoolean(r.online());
            b.writeLong(r.banLeft());
            b.writeBoolean(r.frozen());
        }
    }

    static PanelPayload read(RegistryFriendlyByteBuf b) {
        boolean open = b.readBoolean();
        int n = b.readVarInt();
        List<Row> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            rows.add(new Row(b.readUUID(), b.readUtf(), b.readUtf(), b.readBoolean(), b.readLong(), b.readBoolean()));
        }
        return new PanelPayload(open, rows);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
