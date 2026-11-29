package dev.skinbridge;

import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CapeUpdatePayload(UUID playerId, Action action, byte[] png) implements CustomPacketPayload {
    public static final Type<CapeUpdatePayload> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "cape"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CapeUpdatePayload> CODEC = new StreamCodec<>() {
        @Override
        public CapeUpdatePayload decode(RegistryFriendlyByteBuf buffer) {
            UUID playerId = buffer.readUUID();
            int ordinal = buffer.readUnsignedByte();
            Action[] actions = Action.values();
            if (ordinal >= actions.length) {
                throw new DecoderException("Unknown SkinBridge cape update: " + ordinal);
            }
            Action action = actions[ordinal];
            byte[] png = action == Action.SET ? buffer.readByteArray(SkinUpdatePayload.MAX_SKIN_BYTES) : new byte[0];
            return new CapeUpdatePayload(playerId, action, png);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, CapeUpdatePayload payload) {
            buffer.writeUUID(payload.playerId);
            buffer.writeByte(payload.action.ordinal());
            if (payload.action == Action.SET) {
                buffer.writeByteArray(payload.png);
            }
        }
    };

    public CapeUpdatePayload {
        if (png.length > SkinUpdatePayload.MAX_SKIN_BYTES) {
            throw new IllegalArgumentException("SkinBridge cape exceeds the maximum payload size");
        }
        if (action != Action.SET && png.length != 0) {
            throw new IllegalArgumentException("Only cape set updates may contain image data");
        }
    }

    public static CapeUpdatePayload set(UUID playerId, byte[] png) {
        return new CapeUpdatePayload(playerId, Action.SET, png);
    }

    public static CapeUpdatePayload off(UUID playerId) {
        return new CapeUpdatePayload(playerId, Action.OFF, new byte[0]);
    }

    public static CapeUpdatePayload reset(UUID playerId) {
        return new CapeUpdatePayload(playerId, Action.RESET, new byte[0]);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Action {
        SET,
        OFF,
        RESET
    }
}
