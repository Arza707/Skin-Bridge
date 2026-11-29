package dev.skinbridge;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public final class SkinBridgeChat {
    private SkinBridgeChat() {
    }

    public static Component info(String message) {
        return message(ChatFormatting.GRAY, "Info", message);
    }

    public static Component success(String emphasis, String message) {
        return message(ChatFormatting.GREEN, emphasis, message);
    }

    public static Component warning(String emphasis, String message) {
        return message(ChatFormatting.YELLOW, emphasis, message);
    }

    public static Component error(String emphasis, String message) {
        return message(ChatFormatting.RED, emphasis, message);
    }

    private static Component message(ChatFormatting emphasisColor, String emphasis, String message) {
        return Component.literal("[SkinBridge] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(Component.literal(emphasis).withStyle(emphasisColor, ChatFormatting.BOLD))
            .append(Component.literal(" " + message).withStyle(ChatFormatting.GRAY));
    }
}
