package dev.skinbridge;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record SkinUpdatePayload(UUID playerId, boolean clear, boolean slim, byte[] png) implements CustomPacketPayload {
    public static final int MAX_SKIN_BYTES = 128 * 1024;
    public static final Type<SkinUpdatePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "skin"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkinUpdatePayload> CODEC = new StreamCodec<>() {
        @Override
        public SkinUpdatePayload decode(RegistryFriendlyByteBuf buffer) {
            UUID playerId = buffer.readUUID();
            boolean clear = buffer.readBoolean();
            boolean slim = buffer.readBoolean();
            byte[] png = buffer.readByteArray(MAX_SKIN_BYTES);
            return new SkinUpdatePayload(playerId, clear, slim, png);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, SkinUpdatePayload payload) {
            if (payload.png.length > MAX_SKIN_BYTES) {
                throw new IllegalArgumentException("SkinBridge skin exceeds the maximum payload size");
            }
            buffer.writeUUID(payload.playerId);
            buffer.writeBoolean(payload.clear);
            buffer.writeBoolean(payload.slim);
            buffer.writeByteArray(payload.png);
        }
    };

    public SkinUpdatePayload {
        if (png.length > MAX_SKIN_BYTES) {
            throw new IllegalArgumentException("SkinBridge skin exceeds the maximum payload size");
        }
    }

    public static SkinUpdatePayload clear(UUID playerId) {
        return new SkinUpdatePayload(playerId, true, false, new byte[0]);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
