package dev.skinbridge;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record SkinSourcePayload(Source source, String username, String targetName, boolean forceRefresh)
    implements CustomPacketPayload {
    public static final Type<SkinSourcePayload> TYPE =
        new Type<>(Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "skin_source"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkinSourcePayload> CODEC = new StreamCodec<>() {
        @Override
        public SkinSourcePayload decode(RegistryFriendlyByteBuf buffer) {
            int ordinal = buffer.readUnsignedByte();
            Source[] sources = Source.values();
            if (ordinal >= sources.length) {
                throw new DecoderException("Unknown SkinBridge skin source: " + ordinal);
            }
            String username = buffer.readUtf(16);
            String targetName = buffer.readUtf(16);
            boolean forceRefresh = buffer.readBoolean();
            return new SkinSourcePayload(sources[ordinal], username, targetName, forceRefresh);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, SkinSourcePayload payload) {
            buffer.writeByte(payload.source.ordinal());
            buffer.writeUtf(payload.username, 16);
            buffer.writeUtf(payload.targetName, 16);
            buffer.writeBoolean(payload.forceRefresh);
        }
    };

    public SkinSourcePayload(Source source, String username) {
        this(source, username, "", false);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Source {
        SKLAUNCHER,
        TLAUNCHER,
        ORIGINAL,
        ELYBY,
        CURRENT,
        LITTLESKIN
    }
}
