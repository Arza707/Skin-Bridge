package dev.skinbridge.mixin.client;

import dev.skinbridge.client.SkinBridgeClient;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void skinbridge$overrideSkin(CallbackInfoReturnable<PlayerSkin> callback) {
        PlayerInfo playerInfo = (PlayerInfo) (Object) this;
        PlayerSkin skin = SkinBridgeClient.overrideSkin(playerInfo.getProfile().id(), callback.getReturnValue());
        if (skin != null) {
            callback.setReturnValue(skin);
        }
    }
}
