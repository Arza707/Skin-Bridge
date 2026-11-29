package dev.skinbridge;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SkinBridge implements ModInitializer {
    public static final String MOD_ID = "skinbridge";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final int MAX_STORED_SKINS = 256;
    private static final long UPLOAD_COOLDOWN_MILLIS = 5_000L;
    private static final Map<UUID, SkinUpdatePayload> SKINS = new HashMap<>();
    private static final Map<UUID, CapeUpdatePayload> CAPES = new HashMap<>();
    private static final Map<UUID, Long> LAST_UPLOADS = new HashMap<>();
    private static final Map<UUID, Long> LAST_CAPE_UPLOADS = new HashMap<>();
    private static final Map<UUID, UUID> REQUEST_TOKENS = new HashMap<>();
    private static final Map<UUID, UUID> CAPE_REQUEST_TOKENS = new HashMap<>();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(SkinUpdatePayload.TYPE, SkinUpdatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SkinUpdatePayload.TYPE, SkinUpdatePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SkinSourcePayload.TYPE, SkinSourcePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CapeSourcePayload.TYPE, CapeSourcePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CapeUpdatePayload.TYPE, CapeUpdatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CapeUpdatePayload.TYPE, CapeUpdatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(SkinUpdatePayload.TYPE, (payload, context) ->
            context.server().execute(() -> handleUpdate(payload, context.player(), context.server()))
        );
        ServerPlayNetworking.registerGlobalReceiver(SkinSourcePayload.TYPE, (payload, context) ->
            context.server().execute(() -> handleSourceSelection(payload, context.player(), context.server()))
        );
        ServerPlayNetworking.registerGlobalReceiver(CapeUpdatePayload.TYPE, (payload, context) ->
            context.server().execute(() -> handleCapeUpload(payload, context.player(), context.server()))
        );
        ServerPlayNetworking.registerGlobalReceiver(CapeSourcePayload.TYPE, (payload, context) ->
            context.server().execute(() -> handleCapeSelection(payload, context.player(), context.server()))
        );

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joiningPlayer = handler.getPlayer();
            for (SkinUpdatePayload skin : SKINS.values()) {
                sendIfSupported(joiningPlayer, skin);
            }
            for (CapeUpdatePayload cape : CAPES.values()) {
                sendCapeIfSupported(joiningPlayer, cape);
            }
            if (ServerPlayNetworking.canSend(joiningPlayer, SkinSourcePayload.TYPE)) {
                joiningPlayer.sendSystemMessage(SkinBridgeChat.info(
                    "Use /skinbridge gui for settings, or /skinbridge source <provider> [username] to choose a skin."
                ));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID playerId = handler.getPlayer().getUUID();
            LAST_UPLOADS.remove(playerId);
            LAST_CAPE_UPLOADS.remove(playerId);
            REQUEST_TOKENS.remove(playerId);
            CAPE_REQUEST_TOKENS.remove(playerId);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            SKINS.clear();
            CAPES.clear();
            LAST_UPLOADS.clear();
            LAST_CAPE_UPLOADS.clear();
            REQUEST_TOKENS.clear();
            CAPE_REQUEST_TOKENS.clear();
            SkinProviderResolver.clearCache();
        });
    }

    private static void handleUpdate(SkinUpdatePayload request, ServerPlayer player, MinecraftServer server) {
        UUID playerId = request.playerId();
        ServerPlayer target = server.getPlayerList().getPlayer(playerId);
        if (target == null || (target != player && !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))) {
            player.sendSystemMessage(SkinBridgeChat.error("Not allowed", "you can only update your own skin."));
            return;
        }
        long now = System.currentTimeMillis();
        Long lastUpload = LAST_UPLOADS.get(playerId);
        if (lastUpload != null && now - lastUpload < UPLOAD_COOLDOWN_MILLIS) {
            player.sendSystemMessage(SkinBridgeChat.warning("Cooldown", "wait a few seconds before changing this skin again."));
            return;
        }

        SkinUpdatePayload update;
        if (request.clear()) {
            REQUEST_TOKENS.remove(playerId);
            SKINS.remove(playerId);
            update = SkinUpdatePayload.clear(playerId);
        } else {
            byte[] png = request.png();
            if (!PngSkinValidator.isValidSkin(png)) {
                player.sendSystemMessage(SkinBridgeChat.error("Invalid skin", "use a 64x64 or 64x32 PNG no larger than 128 KiB."));
                return;
            }
            if (!SKINS.containsKey(playerId) && SKINS.size() >= MAX_STORED_SKINS) {
                player.sendSystemMessage(SkinBridgeChat.error("Storage limit", "the server has reached its skin limit."));
                return;
            }

            REQUEST_TOKENS.remove(playerId);
            update = new SkinUpdatePayload(playerId, false, request.slim(), png);
            SKINS.put(playerId, update);
        }

        LAST_UPLOADS.put(playerId, now);
        broadcast(server.getPlayerList().getPlayers(), update);
        String targetLabel = target == player ? "your" : target.getGameProfile().name() + "'s";
        player.sendSystemMessage(request.clear()
            ? SkinBridgeChat.success("Reset", targetLabel + " bridged skin has been removed.")
            : SkinBridgeChat.success("Published", targetLabel + " skin is visible to players using SkinBridge."));
    }

    private static void handleSourceSelection(SkinSourcePayload payload, ServerPlayer player, MinecraftServer server) {
        if (payload.source() == SkinSourcePayload.Source.CURRENT) {
            player.sendSystemMessage(SkinBridgeChat.error(
                "Use client capture",
                "choose Current client in the settings or run /skinbridge source current."
            ));
            return;
        }

        ServerPlayer target = player;
        if (!payload.targetName().isEmpty()) {
            if (!player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                player.sendSystemMessage(SkinBridgeChat.error("Not allowed", "operator permission is required to set another player's skin."));
                return;
            }
            target = server.getPlayerList().getPlayerByName(payload.targetName());
            if (target == null) {
                player.sendSystemMessage(SkinBridgeChat.error("Player not found", "that player must be online."));
                return;
            }
        }

        UUID playerId = target.getUUID();
        long now = System.currentTimeMillis();
        Long lastUpload = LAST_UPLOADS.get(playerId);
        if (lastUpload != null && now - lastUpload < UPLOAD_COOLDOWN_MILLIS) {
            player.sendSystemMessage(SkinBridgeChat.warning("Cooldown", "wait a few seconds before changing your skin again."));
            return;
        }
        if (!SKINS.containsKey(playerId) && SKINS.size() >= MAX_STORED_SKINS) {
            player.sendSystemMessage(SkinBridgeChat.error("Storage limit", "the server has reached its skin limit."));
            return;
        }

        LAST_UPLOADS.put(playerId, now);
        UUID requestToken = UUID.randomUUID();
        REQUEST_TOKENS.put(playerId, requestToken);
        String playerName = payload.username().isEmpty() ? target.getGameProfile().name() : payload.username();
        ServerPlayer requestedTarget = target;
        player.sendSystemMessage(SkinBridgeChat.info(
            "Fetching " + sourceLabel(payload.source()) + " skin for " + playerName
                + (target == player ? "..." : " for " + target.getGameProfile().name() + "...")
        ));

        CompletableFuture.supplyAsync(() -> {
            try {
                return SkinProviderResolver.fetch(payload.source(), playerName, payload.forceRefresh());
            } catch (java.io.IOException exception) {
                throw new CompletionException(exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new CompletionException(exception);
            }
        }).whenComplete((skin, error) -> server.execute(() ->
            finishSourceSelection(payload.source(), playerName, player, requestedTarget, server, requestToken, skin, error)
        ));
    }

    private static void handleCapeSelection(CapeSourcePayload payload, ServerPlayer player, MinecraftServer server) {
        if (payload.action() == CapeSourcePayload.Action.SOURCE
            && payload.source() == SkinSourcePayload.Source.CURRENT) {
            player.sendSystemMessage(SkinBridgeChat.error(
                "Use client capture",
                "choose Current client in settings or run /skinbridge cape current."
            ));
            return;
        }
        UUID playerId = player.getUUID();
        long now = System.currentTimeMillis();
        Long lastUpload = LAST_CAPE_UPLOADS.get(playerId);
        if (lastUpload != null && now - lastUpload < UPLOAD_COOLDOWN_MILLIS) {
            player.sendSystemMessage(SkinBridgeChat.warning("Cooldown", "wait a few seconds before changing your cape again."));
            return;
        }

        if (payload.action() != CapeSourcePayload.Action.RESET
            && !CAPES.containsKey(playerId) && CAPES.size() >= MAX_STORED_SKINS) {
            player.sendSystemMessage(SkinBridgeChat.error("Storage limit", "the server has reached its cape limit."));
            return;
        }
        LAST_CAPE_UPLOADS.put(playerId, now);
        CAPE_REQUEST_TOKENS.remove(playerId);
        if (payload.action() == CapeSourcePayload.Action.OFF) {
            storeCapeUpdate(server, CapeUpdatePayload.off(playerId));
            player.sendSystemMessage(SkinBridgeChat.success("Cape off", "your cape is hidden."));
            return;
        }
        if (payload.action() == CapeSourcePayload.Action.RESET) {
            CAPES.remove(playerId);
            broadcastCape(server.getPlayerList().getPlayers(), CapeUpdatePayload.reset(playerId));
            player.sendSystemMessage(SkinBridgeChat.success("Cape reset", "your normal profile cape will be used."));
            return;
        }

        String playerName = payload.username().isEmpty() ? player.getGameProfile().name() : payload.username();
        UUID requestToken = UUID.randomUUID();
        CAPE_REQUEST_TOKENS.put(playerId, requestToken);
        player.sendSystemMessage(SkinBridgeChat.info(
            "Fetching " + sourceLabel(payload.source()) + " cape for " + playerName + "..."
        ));

        CompletableFuture.supplyAsync(() -> {
            try {
                return SkinProviderResolver.fetchCape(payload.source(), playerName, payload.forceRefresh());
            } catch (java.io.IOException exception) {
                throw new CompletionException(exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new CompletionException(exception);
            }
        }).whenComplete((cape, error) -> server.execute(() ->
            finishCapeSelection(payload.source(), playerName, player, server, requestToken, cape, error)
        ));
    }

    private static void handleCapeUpload(CapeUpdatePayload request, ServerPlayer player, MinecraftServer server) {
        UUID playerId = player.getUUID();
        if (!playerId.equals(request.playerId())
            || (request.action() != CapeUpdatePayload.Action.SET && request.action() != CapeUpdatePayload.Action.RESET)) {
            player.sendSystemMessage(SkinBridgeChat.error("Invalid upload", "clients may only update their own cape texture."));
            return;
        }
        long now = System.currentTimeMillis();
        Long lastUpload = LAST_CAPE_UPLOADS.get(playerId);
        if (lastUpload != null && now - lastUpload < UPLOAD_COOLDOWN_MILLIS) {
            player.sendSystemMessage(SkinBridgeChat.warning("Cooldown", "wait a few seconds before changing your cape again."));
            return;
        }
        if (request.action() == CapeUpdatePayload.Action.RESET) {
            LAST_CAPE_UPLOADS.put(playerId, now);
            CAPE_REQUEST_TOKENS.remove(playerId);
            storeCapeUpdate(server, CapeUpdatePayload.reset(playerId));
            player.sendSystemMessage(SkinBridgeChat.success("Cape reset", "your normal profile cape will be used."));
            return;
        }
        if (!PngCapeValidator.isValidCape(request.png())) {
            player.sendSystemMessage(SkinBridgeChat.error("Invalid cape", "use a 64x32 or 64x64 PNG no larger than 128 KiB."));
            return;
        }
        if (!CAPES.containsKey(playerId) && CAPES.size() >= MAX_STORED_SKINS) {
            player.sendSystemMessage(SkinBridgeChat.error("Storage limit", "the server has reached its cape limit."));
            return;
        }

        LAST_CAPE_UPLOADS.put(playerId, now);
        CAPE_REQUEST_TOKENS.remove(playerId);
        storeCapeUpdate(server, CapeUpdatePayload.set(playerId, request.png()));
        player.sendSystemMessage(SkinBridgeChat.success("Cape captured", "your current client cape is now shared."));
    }

    private static void finishSourceSelection(
        SkinSourcePayload.Source source,
        String requestedUsername,
        ServerPlayer requester,
        ServerPlayer target,
        MinecraftServer server,
        UUID requestToken,
        SkinProviderResolver.SkinData skin,
        Throwable error
    ) {
        UUID playerId = target.getUUID();
        if (!requestToken.equals(REQUEST_TOKENS.get(playerId))
            || server.getPlayerList().getPlayer(playerId) != target
            || server.getPlayerList().getPlayer(requester.getUUID()) != requester) {
            return;
        }
        REQUEST_TOKENS.remove(playerId);

        if (error != null) {
            reportFetchError(requester, source, requestedUsername, "skin", error);
            return;
        }

        if (skin == null) {
            requester.sendSystemMessage(SkinBridgeChat.warning(
                "No skin found",
                "no skin was found for " + requestedUsername + "; "
                    + (target == requester ? "your current skin remains unchanged."
                        : target.getGameProfile().name() + "'s current skin remains unchanged.")
            ));
            return;
        }

        SkinUpdatePayload update = new SkinUpdatePayload(playerId, false, skin.slim(), skin.png());
        SKINS.put(playerId, update);
        broadcast(server.getPlayerList().getPlayers(), update);
        requester.sendSystemMessage(SkinBridgeChat.success("Skin applied", sourceLabel(source)
            + " skin for " + requestedUsername + " is now active for "
            + (target == requester ? "you." : target.getGameProfile().name() + ".")));
    }

    private static void finishCapeSelection(
        SkinSourcePayload.Source source,
        String requestedUsername,
        ServerPlayer player,
        MinecraftServer server,
        UUID requestToken,
        SkinProviderResolver.CapeData cape,
        Throwable error
    ) {
        UUID playerId = player.getUUID();
        if (!requestToken.equals(CAPE_REQUEST_TOKENS.get(playerId))
            || server.getPlayerList().getPlayer(playerId) != player) {
            return;
        }
        CAPE_REQUEST_TOKENS.remove(playerId);

        if (error != null) {
            reportFetchError(player, source, requestedUsername, "cape", error);
            return;
        }
        if (cape == null) {
            player.sendSystemMessage(SkinBridgeChat.warning("No cape found", requestedUsername
                + " has no cape from that provider; your current cape was left unchanged."));
            return;
        }
        if (!PngCapeValidator.isValidCape(cape.png())) {
            player.sendSystemMessage(SkinBridgeChat.error("Invalid cape", "the provider returned an unsupported PNG."));
            return;
        }

        storeCapeUpdate(server, CapeUpdatePayload.set(playerId, cape.png()));
        player.sendSystemMessage(SkinBridgeChat.success("Cape applied", sourceLabel(source)
            + " cape for " + requestedUsername + " is now active."));
    }

    private static void reportFetchError(
        ServerPlayer player,
        SkinSourcePayload.Source source,
        String username,
        String textureType,
        Throwable error
    ) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        LOGGER.warn("Failed to fetch {} {} for username {}", source, textureType, username, cause);
        player.sendSystemMessage(SkinBridgeChat.error("Fetch failed", "could not load " + textureType + " from "
            + sourceLabel(source) + ": " + cause.getMessage()));
    }

    private static String sourceLabel(SkinSourcePayload.Source source) {
        return switch (source) {
            case SKLAUNCHER -> "SKlauncher";
            case TLAUNCHER -> "TLauncher";
            case ORIGINAL -> "Minecraft";
            case ELYBY -> "Ely.by";
            case CURRENT -> "Current client";
            case LITTLESKIN -> "LittleSkin";
        };
    }

    private static void storeCapeUpdate(MinecraftServer server, CapeUpdatePayload update) {
        if (update.action() == CapeUpdatePayload.Action.RESET) {
            CAPES.remove(update.playerId());
        } else {
            CAPES.put(update.playerId(), update);
        }
        broadcastCape(server.getPlayerList().getPlayers(), update);
    }

    private static void broadcast(Iterable<ServerPlayer> players, SkinUpdatePayload update) {
        for (ServerPlayer recipient : players) {
            sendIfSupported(recipient, update);
        }
    }

    private static void sendIfSupported(ServerPlayer player, SkinUpdatePayload update) {
        if (ServerPlayNetworking.canSend(player, SkinUpdatePayload.TYPE)) {
            ServerPlayNetworking.send(player, update);
        }
    }

    private static void broadcastCape(Iterable<ServerPlayer> players, CapeUpdatePayload update) {
        for (ServerPlayer recipient : players) {
            sendCapeIfSupported(recipient, update);
        }
    }

    private static void sendCapeIfSupported(ServerPlayer player, CapeUpdatePayload update) {
        if (ServerPlayNetworking.canSend(player, CapeUpdatePayload.TYPE)) {
            ServerPlayNetworking.send(player, update);
        }
    }
}
