package com.telaranas;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Mensaje cliente -> servidor: 0 soltar, 1 pegar, 2 modo activado, 3 modo apagado. */
public record Hilo(int tipo, double x, double y, double z) implements CustomPacketPayload {
    public static final Type<Hilo> TYPE = new Type<>(Identifier.fromNamespaceAndPath("telaranas", "hilo"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Hilo> CODEC =
            CustomPacketPayload.codec(Hilo::write, Hilo::read);

    private void write(RegistryFriendlyByteBuf b) {
        b.writeInt(tipo); b.writeDouble(x); b.writeDouble(y); b.writeDouble(z);
    }
    private static Hilo read(RegistryFriendlyByteBuf b) {
        return new Hilo(b.readInt(), b.readDouble(), b.readDouble(), b.readDouble());
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
