package dev.skinbridge;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record CapeSourcePayload(Action action, SkinSourcePayload.Source source, String username, boolean forceRefresh)
    implements CustomPacketPayload {
    public static final Type<CapeSourcePayload> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "cape_source"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CapeSourcePayload> CODEC = new StreamCodec<>() {
        @Override
        public CapeSourcePayload decode(RegistryFriendlyByteBuf buffer) {
            int actionOrdinal = buffer.readUnsignedByte();
            Action[] actions = Action.values();
            if (actionOrdinal >= actions.length) {
                throw new DecoderException("Unknown SkinBridge cape action: " + actionOrdinal);
            }
            Action action = actions[actionOrdinal];
            if (action != Action.SOURCE) {
                return new CapeSourcePayload(action, null, "", false);
            }

            int sourceOrdinal = buffer.readUnsignedByte();
            SkinSourcePayload.Source[] sources = SkinSourcePayload.Source.values();
            if (sourceOrdinal >= sources.length) {
                throw new DecoderException("Unknown SkinBridge cape source: " + sourceOrdinal);
            }
            String username = buffer.readUtf(16);
            return new CapeSourcePayload(action, sources[sourceOrdinal], username, buffer.readBoolean());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, CapeSourcePayload payload) {
            buffer.writeByte(payload.action.ordinal());
            if (payload.action == Action.SOURCE) {
                buffer.writeByte(payload.source.ordinal());
                buffer.writeUtf(payload.username, 16);
                buffer.writeBoolean(payload.forceRefresh);
            }
        }
    };

    public static CapeSourcePayload source(SkinSourcePayload.Source source, String username) {
        return new CapeSourcePayload(Action.SOURCE, source, username, false);
    }

    public static CapeSourcePayload source(SkinSourcePayload.Source source, String username, boolean forceRefresh) {
        return new CapeSourcePayload(Action.SOURCE, source, username, forceRefresh);
    }

    public static CapeSourcePayload off() {
        return new CapeSourcePayload(Action.OFF, null, "", false);
    }

    public static CapeSourcePayload reset() {
        return new CapeSourcePayload(Action.RESET, null, "", false);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Action {
        SOURCE,
        OFF,
        RESET
    }
}
