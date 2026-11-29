package dev.skinbridge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.skinbridge.CapeSourcePayload;
import dev.skinbridge.CapeUpdatePayload;
import dev.skinbridge.PngSkinValidator;
import dev.skinbridge.SkinBridge;
import dev.skinbridge.SkinBridgeChat;
import dev.skinbridge.SkinSourcePayload;
import dev.skinbridge.SkinUpdatePayload;
import java.util.Base64;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SkinBridgeClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(SkinBridge.MOD_ID);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
    private static final Map<UUID, PlayerSkin> SKINS = new ConcurrentHashMap<>();
    private static final Map<UUID, CapeOverride> CAPES = new ConcurrentHashMap<>();
    private static SkinBridgeConfig config = new SkinBridgeConfig();

    @Override
    public void onInitializeClient() {
        try {
            config = SkinBridgeConfig.load();
        } catch (IOException exception) {
            LOGGER.error("Could not load SkinBridge settings.", exception);
        }
        ClientPlayNetworking.registerGlobalReceiver(SkinUpdatePayload.TYPE, (payload, context) ->
            context.client().execute(() -> applyUpdate(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(CapeUpdatePayload.TYPE, (payload, context) ->
            context.client().execute(() -> applyCapeUpdate(payload))
        );
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) ->
            config.chatNotifications || !message.getString().startsWith("[SkinBridge]")
        );
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (restoreSavedSkin()) {
                applyConfiguredCape(false);
            } else if (config.autoApply) {
                applyConfiguredSelections();
            }
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(SkinBridgeClient::clearAll));
        registerCommands();
    }

    public static SkinBridgeConfig config() {
        return config;
    }

    public static void saveConfig() {
        try {
            config.save();
        } catch (IOException exception) {
            LOGGER.error("Could not save SkinBridge settings.", exception);
            showMessage("Could not save SkinBridge settings: " + exception.getMessage());
        }
    }

    public static void openSettings(net.minecraft.client.gui.screens.Screen parent) {
        Minecraft client = Minecraft.getInstance();
        client.schedule(() -> client.setScreenAndShow(new SkinBridgeSettingsScreen(parent)));
    }

    public static void applyCapeReset() {
        config.capeEnabled = true;
        config.capeSource = SkinSourcePayload.Source.CURRENT.name();
        config.capeUsername = "";
        saveConfig();
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || client.player == null) {
            showMessage("Cape settings reset; join a server to apply them.");
            return;
        }
        if (!ClientPlayNetworking.canSend(CapeUpdatePayload.TYPE)) {
            showMessage("Cape settings reset, but this server does not support SkinBridge capes.");
            return;
        }
        captureCurrentTexture(false, true, false);
    }

    public static void resetSkinToDefault() {
        config.skinSource = SkinSourcePayload.Source.CURRENT.name();
        config.skinUsername = "";
        config.autoApply = true;
        clearSavedSkin();
        saveConfig();
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || client.player == null) {
            showMessage("Skin settings reset; join a server to apply them.");
            return;
        }
        if (!ClientPlayNetworking.canSend(SkinUpdatePayload.TYPE)) {
            showMessage("Skin settings reset, but this server does not support SkinBridge.");
            return;
        }
        ClientPlayNetworking.send(SkinUpdatePayload.clear(client.player.getUUID()));
        showMessage("Your default profile skin has been restored.");
    }

    private static void sendHelp(FabricClientCommandSource source) {
        String[] lines = {
            "SkinBridge commands:",
            "/skinbridge gui - open settings",
            "/skinbridge source <provider> [username] - choose a skin",
            "/skinbridge cape <provider|off|reset> [username] - choose a cape",
            "/skinbridge refresh <skin|cape> <provider> [username] - reload textures",
            "/skinbridge reset - clear bridged skin and cape overrides",
            "/skinbridge publish <wide|slim> <https-url> - publish a PNG skin",
            "Providers: current, sklauncher, tlauncher, original, elyby, littleskin.",
            "Leave username blank to use your current account; current captures this launcher."
        };
        for (String line : lines) {
            source.sendFeedback(SkinBridgeChat.info(line));
        }
        if (hasOperatorPermission(source)) {
            source.sendFeedback(SkinBridgeChat.info(
                "/skinbridge admin skin <player> <provider> [account] - operator skin control"
            ));
        }
    }

    private static boolean hasOperatorPermission(FabricClientCommandSource source) {
        return source.getPlayer() != null
            && source.getPlayer().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static void sendClientFeedback(FabricClientCommandSource source, Component message) {
        if (config.chatNotifications) {
            source.sendFeedback(message);
        }
    }

    private static void sendClientError(FabricClientCommandSource source, Component message) {
        if (config.chatNotifications) {
            source.sendError(message);
        }
    }

    public static PlayerSkin overrideSkin(UUID playerId, PlayerSkin original) {
        PlayerSkin skin = SKINS.get(playerId);
        CapeOverride cape = CAPES.get(playerId);
        if (skin == null && cape == null) {
            return null;
        }
        ClientAsset.Texture body = skin == null ? original.body() : skin.body();
        ClientAsset.Texture capeTexture = cape == null
            ? original.cape()
            : cape.hidden() ? null : cape.texture();
        PlayerModelType model = skin == null ? original.model() : skin.model();
        return new PlayerSkin(body, capeTexture, original.elytra(), model, false);
    }

    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("skinbridge")
                .executes(context -> {
                    sendHelp(context.getSource());
                    return 1;
                })
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("help")
                    .executes(context -> {
                        sendHelp(context.getSource());
                        return 1;
                    }))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("publish")
                    .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("model", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            builder.suggest("wide");
                            builder.suggest("slim");
                            return builder.buildFuture();
                        })
                        .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("url", StringArgumentType.greedyString())
                            .executes(context -> {
                                String model = StringArgumentType.getString(context, "model");
                                String url = StringArgumentType.getString(context, "url");
                                boolean slim = switch (model.toLowerCase(java.util.Locale.ROOT)) {
                                    case "wide" -> false;
                                    case "slim" -> true;
                                    default -> {
                                        sendClientError(context.getSource(), SkinBridgeChat.error("Invalid model", "choose wide or slim."));
                                        yield false;
                                    }
                                };
                                downloadAndPublish(url, slim);
                                sendClientFeedback(context.getSource(), SkinBridgeChat.info("Downloading skin..."));
                                return 1;
                            }))))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("reset")
                    .executes(context -> {
                        Minecraft client = context.getSource().getClient();
                        if (client.getConnection() == null || client.player == null) {
                            sendClientError(context.getSource(), SkinBridgeChat.error("Not connected", "join a server first."));
                            return 0;
                        }
                        if (!ClientPlayNetworking.canSend(SkinUpdatePayload.TYPE)) {
                            sendClientError(context.getSource(), SkinBridgeChat.error("Unsupported", "this server does not support SkinBridge."));
                            return 0;
                        }
                        config.skinSource = "CURRENT";
                        config.skinUsername = "";
                        config.capeSource = "CURRENT";
                        config.capeUsername = "";
                        config.capeEnabled = true;
                        clearSavedSkin();
                        saveConfig();
                        ClientPlayNetworking.send(SkinUpdatePayload.clear(client.player.getUUID()));
                        if (ClientPlayNetworking.canSend(CapeSourcePayload.TYPE)) {
                            ClientPlayNetworking.send(CapeSourcePayload.reset());
                        }
                        sendClientFeedback(context.getSource(), SkinBridgeChat.success("Reset", "your bridged skin and cape overrides were cleared."));
                        return 1;
                    }))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("gui")
                    .executes(context -> {
                        openSettings(null);
                        return 1;
                    }))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("source")
                    .then(sourceCommand("current", SkinSourcePayload.Source.CURRENT, false, ""))
                    .then(sourceCommand("sklauncher", SkinSourcePayload.Source.SKLAUNCHER, false, ""))
                    .then(sourceCommand("tlauncher", SkinSourcePayload.Source.TLAUNCHER, false, ""))
                    .then(sourceCommand("original", SkinSourcePayload.Source.ORIGINAL, false, ""))
                    .then(sourceCommand("elyby", SkinSourcePayload.Source.ELYBY, false, ""))
                    .then(sourceCommand("littleskin", SkinSourcePayload.Source.LITTLESKIN, false, "")))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("cape")
                    .then(capeSourceCommand("current", SkinSourcePayload.Source.CURRENT, false))
                    .then(capeSourceCommand("sklauncher", SkinSourcePayload.Source.SKLAUNCHER, false))
                    .then(capeSourceCommand("tlauncher", SkinSourcePayload.Source.TLAUNCHER, false))
                    .then(capeSourceCommand("original", SkinSourcePayload.Source.ORIGINAL, false))
                    .then(capeSourceCommand("elyby", SkinSourcePayload.Source.ELYBY, false))
                    .then(capeSourceCommand("littleskin", SkinSourcePayload.Source.LITTLESKIN, false))
                    .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("off")
                        .executes(context -> sendCapeSelection(context.getSource(), CapeSourcePayload.off())))
                    .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("reset")
                        .executes(context -> sendCapeSelection(context.getSource(), CapeSourcePayload.reset()))))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("refresh")
                    .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("skin")
                        .then(sourceCommand("current", SkinSourcePayload.Source.CURRENT, true, ""))
                        .then(sourceCommand("sklauncher", SkinSourcePayload.Source.SKLAUNCHER, true, ""))
                        .then(sourceCommand("tlauncher", SkinSourcePayload.Source.TLAUNCHER, true, ""))
                        .then(sourceCommand("original", SkinSourcePayload.Source.ORIGINAL, true, ""))
                        .then(sourceCommand("elyby", SkinSourcePayload.Source.ELYBY, true, ""))
                        .then(sourceCommand("littleskin", SkinSourcePayload.Source.LITTLESKIN, true, "")))
                    .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("cape")
                        .then(capeSourceCommand("current", SkinSourcePayload.Source.CURRENT, true))
                        .then(capeSourceCommand("sklauncher", SkinSourcePayload.Source.SKLAUNCHER, true))
                        .then(capeSourceCommand("tlauncher", SkinSourcePayload.Source.TLAUNCHER, true))
                        .then(capeSourceCommand("original", SkinSourcePayload.Source.ORIGINAL, true))
                        .then(capeSourceCommand("elyby", SkinSourcePayload.Source.ELYBY, true))
                        .then(capeSourceCommand("littleskin", SkinSourcePayload.Source.LITTLESKIN, true))))
                .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("admin")
                    .requires(SkinBridgeClient::hasOperatorPermission)
                    .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("skin")
                        .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("player", StringArgumentType.word())
                            .then(adminSourceCommand("sklauncher", SkinSourcePayload.Source.SKLAUNCHER))
                            .then(adminSourceCommand("tlauncher", SkinSourcePayload.Source.TLAUNCHER))
                            .then(adminSourceCommand("original", SkinSourcePayload.Source.ORIGINAL))
                            .then(adminSourceCommand("elyby", SkinSourcePayload.Source.ELYBY))
                            .then(adminSourceCommand("littleskin", SkinSourcePayload.Source.LITTLESKIN)))))
            )
        );
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> sourceCommand(
        String command,
        SkinSourcePayload.Source source,
        boolean forceRefresh,
        String targetName
    ) {
        return LiteralArgumentBuilder.<FabricClientCommandSource>literal(command)
            .executes(context -> sendSkinSelection(context.getSource(), source, "", forceRefresh, targetName))
            .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("username", StringArgumentType.word())
                .executes(context -> sendSkinSelection(
                    context.getSource(),
                    source,
                    StringArgumentType.getString(context, "username"),
                    forceRefresh,
                    targetName
                )));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> capeSourceCommand(
        String command,
        SkinSourcePayload.Source source,
        boolean forceRefresh
    ) {
        return LiteralArgumentBuilder.<FabricClientCommandSource>literal(command)
            .executes(context -> sendCapeSelection(context.getSource(), CapeSourcePayload.source(source, "", forceRefresh)))
            .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("username", StringArgumentType.word())
                .executes(context -> sendCapeSelection(
                    context.getSource(),
                    CapeSourcePayload.source(source, StringArgumentType.getString(context, "username"), forceRefresh)
                )));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> adminSourceCommand(
        String command,
        SkinSourcePayload.Source source
    ) {
        return LiteralArgumentBuilder.<FabricClientCommandSource>literal(command)
            .executes(context -> sendSkinSelection(
                context.getSource(),
                source,
                "",
                false,
                StringArgumentType.getString(context, "player")
            ))
            .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("username", StringArgumentType.word())
                .executes(context -> sendSkinSelection(
                    context.getSource(),
                    source,
                    StringArgumentType.getString(context, "username"),
                    false,
                    StringArgumentType.getString(context, "player")
                )));
    }

    private static int sendSkinSelection(
        FabricClientCommandSource sourceCommand,
        SkinSourcePayload.Source source,
        String username
    ) {
        return sendSkinSelection(sourceCommand, source, username, false, "");
    }

    private static int sendSkinSelection(
        FabricClientCommandSource sourceCommand,
        SkinSourcePayload.Source source,
        String username,
        boolean forceRefresh,
        String targetName
    ) {
        Minecraft client = sourceCommand.getClient();
        if (client.getConnection() == null || client.player == null) {
            sendClientError(sourceCommand, SkinBridgeChat.error("Not connected", "join a server first."));
            return 0;
        }
        if (source == SkinSourcePayload.Source.CURRENT) {
            if (!username.isEmpty() || !targetName.isEmpty()) {
                sendClientError(sourceCommand, SkinBridgeChat.error(
                    "Current client",
                    "this source can only capture your own launcher profile."
                ));
                return 0;
            }
            if (targetName.isEmpty()) {
                config.skinSource = "CURRENT";
                config.skinUsername = "";
                saveConfig();
            }
            captureCurrentTexture(true, false, forceRefresh);
            sendClientFeedback(sourceCommand, SkinBridgeChat.info("Capturing the skin loaded by your current launcher..."));
            return 1;
        }
        if (!ClientPlayNetworking.canSend(SkinSourcePayload.TYPE)) {
            sendClientError(sourceCommand, SkinBridgeChat.error("Unsupported", "the server does not support provider skin selection."));
            return 0;
        }
        if (targetName.isEmpty()) {
            config.skinSource = source.name();
            config.skinUsername = username;
            saveConfig();
        }
        ClientPlayNetworking.send(new SkinSourcePayload(source, username, targetName, forceRefresh));
        String target = username.isEmpty() ? "your account" : username;
        sendClientFeedback(sourceCommand, SkinBridgeChat.info(
            (forceRefresh ? "Refreshing " : "Requesting ") + source.name().toLowerCase(java.util.Locale.ROOT)
                + " skin for " + target + (targetName.isEmpty() ? "." : " on " + targetName + ".")
        ));
        return 1;
    }

    private static int sendCapeSelection(FabricClientCommandSource sourceCommand, CapeSourcePayload payload) {
        Minecraft client = sourceCommand.getClient();
        if (client.getConnection() == null || client.player == null) {
            sendClientError(sourceCommand, SkinBridgeChat.error("Not connected", "join a server first."));
            return 0;
        }
        if (payload.action() == CapeSourcePayload.Action.SOURCE
            && payload.source() == SkinSourcePayload.Source.CURRENT) {
            if (!payload.username().isEmpty()) {
                sendClientError(sourceCommand, SkinBridgeChat.error(
                    "Current client",
                    "this source can only capture your own launcher cape."
                ));
                return 0;
            }
            config.capeSource = "CURRENT";
            config.capeUsername = "";
            config.capeEnabled = true;
            saveConfig();
            captureCurrentTexture(false, true, payload.forceRefresh());
            sendClientFeedback(sourceCommand, SkinBridgeChat.info("Capturing the cape loaded by your current launcher..."));
            return 1;
        }
        if (!ClientPlayNetworking.canSend(CapeSourcePayload.TYPE)) {
            sendClientError(sourceCommand, SkinBridgeChat.error("Unsupported", "the server does not support cape selection."));
            return 0;
        }
        if (payload.action() == CapeSourcePayload.Action.SOURCE) {
            config.capeSource = payload.source().name();
            config.capeUsername = payload.username();
            config.capeEnabled = true;
        } else if (payload.action() == CapeSourcePayload.Action.OFF) {
            config.capeEnabled = false;
        } else {
            config.capeSource = "CURRENT";
            config.capeUsername = "";
            config.capeEnabled = true;
        }
        saveConfig();
        ClientPlayNetworking.send(payload);
        sendClientFeedback(sourceCommand, switch (payload.action()) {
            case SOURCE -> SkinBridgeChat.info((payload.forceRefresh() ? "Refreshing " : "Requesting ")
                + payload.source().name().toLowerCase(java.util.Locale.ROOT) + " cape"
                + (payload.username().isEmpty() ? " for your account." : " for " + payload.username() + "."));
            case OFF -> SkinBridgeChat.success("Cape off", "your cape will be hidden.");
            case RESET -> SkinBridgeChat.success("Cape reset", "your normal profile cape will be used.");
        });
        return 1;
    }

    public static void applyConfiguredSkin(boolean forceRefresh) {
        SkinSourcePayload.Source source = configuredSource(config.skinSource);
        if (source == SkinSourcePayload.Source.CURRENT) {
            captureCurrentTexture(true, false, forceRefresh);
            return;
        }
        if (!canSendSkinSelection()) {
            return;
        }
        ClientPlayNetworking.send(new SkinSourcePayload(source, config.skinUsername, "", forceRefresh));
    }

    private static boolean restoreSavedSkin() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || config.savedSkinPng == null || config.savedSkinPng.isEmpty()
            || !client.player.getUUID().toString().equals(config.savedSkinPlayerId)
            || !ClientPlayNetworking.canSend(SkinUpdatePayload.TYPE)) {
            return false;
        }

        try {
            byte[] png = Base64.getDecoder().decode(config.savedSkinPng);
            if (!PngSkinValidator.isValidSkin(png)) {
                throw new IllegalArgumentException("saved skin data is not a valid Minecraft skin PNG");
            }
            ClientPlayNetworking.send(new SkinUpdatePayload(client.player.getUUID(), false, config.savedSkinSlim, png));
            return true;
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Discarding invalid saved SkinBridge skin.", exception);
            clearSavedSkin();
            saveConfig();
            showMessage("The saved SkinBridge skin was invalid and has been cleared.");
            return false;
        }
    }

    private static void rememberSavedSkin(UUID playerId, boolean slim, byte[] png) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !client.player.getUUID().equals(playerId)) {
            return;
        }
        config.savedSkinPlayerId = playerId.toString();
        config.savedSkinPng = Base64.getEncoder().encodeToString(png);
        config.savedSkinSlim = slim;
        saveConfig();
    }

    private static void clearSavedSkin() {
        config.savedSkinPlayerId = "";
        config.savedSkinPng = "";
        config.savedSkinSlim = false;
    }

    public static void applyConfiguredCape(boolean forceRefresh) {
        if (!config.capeEnabled) {
            if (ClientPlayNetworking.canSend(CapeSourcePayload.TYPE)) {
                ClientPlayNetworking.send(CapeSourcePayload.off());
            }
            return;
        }
        SkinSourcePayload.Source source = configuredSource(config.capeSource);
        if (source == SkinSourcePayload.Source.CURRENT) {
            captureCurrentTexture(false, true, forceRefresh);
            return;
        }
        if (ClientPlayNetworking.canSend(CapeSourcePayload.TYPE)) {
            ClientPlayNetworking.send(CapeSourcePayload.source(source, config.capeUsername, forceRefresh));
        }
    }

    private static void applyConfiguredSelections() {
        if (!config.capeEnabled) {
            applyConfiguredSkin(false);
            applyConfiguredCape(false);
            return;
        }
        SkinSourcePayload.Source skinSource = configuredSource(config.skinSource);
        SkinSourcePayload.Source capeSource = configuredSource(config.capeSource);
        if (skinSource == SkinSourcePayload.Source.CURRENT && capeSource == SkinSourcePayload.Source.CURRENT) {
            captureCurrentTexture(true, true, false);
        } else {
            applyConfiguredSkin(false);
            applyConfiguredCape(false);
        }
    }

    private static SkinSourcePayload.Source configuredSource(String sourceName) {
        try {
            return SkinSourcePayload.Source.valueOf(sourceName);
        } catch (IllegalArgumentException exception) {
            LOGGER.error("Unknown SkinBridge provider in settings: {}", sourceName);
            showMessage("Unknown provider in SkinBridge settings. Open the settings screen and select a provider.");
            return SkinSourcePayload.Source.CURRENT;
        }
    }

    private static boolean canSendSkinSelection() {
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || client.player == null) {
            showMessage("Join a server before applying a SkinBridge skin.");
            return false;
        }
        if (!ClientPlayNetworking.canSend(SkinSourcePayload.TYPE)) {
            showMessage("This server does not support SkinBridge provider selection.");
            return false;
        }
        return true;
    }

    private static void captureCurrentTexture(boolean captureSkin, boolean captureCape, boolean forceRefresh) {
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || client.player == null) {
            showMessage("Join a server before capturing your current launcher textures.");
            return;
        }
        if ((captureSkin && !ClientPlayNetworking.canSend(SkinUpdatePayload.TYPE))
            || (captureCape && !ClientPlayNetworking.canSend(CapeUpdatePayload.TYPE))) {
            showMessage("This server does not support current-client texture capture.");
            return;
        }
        UUID playerId = client.player.getUUID();
        GameProfile profile = client.getGameProfile();
        CompletableFuture.supplyAsync(() -> {
            try {
                return captureProfileTextures(profile, captureSkin, captureCape, forceRefresh);
            } catch (IOException | InterruptedException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new java.util.concurrent.CompletionException(exception);
            }
        }).whenComplete((captured, error) -> client.execute(() -> {
            if (client.getConnection() == null || client.player == null || !playerId.equals(client.player.getUUID())) {
                return;
            }
            if (error != null) {
                Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null
                    ? error.getCause()
                    : error;
                LOGGER.warn("Could not capture current launcher textures.", cause);
                showMessage("Could not capture current launcher textures: " + cause.getMessage());
                return;
            }
            if (captured.skin() != null) {
                ClientPlayNetworking.send(new SkinUpdatePayload(playerId, false, captured.slim(), captured.skin()));
            }
            if (captureCape) {
                ClientPlayNetworking.send(captured.cape() == null
                    ? CapeUpdatePayload.reset(playerId)
                    : CapeUpdatePayload.set(playerId, captured.cape()));
            }
            showMessage("Current launcher textures applied.");
        }));
    }

    private static CapturedTextures captureProfileTextures(
        GameProfile profile,
        boolean captureSkin,
        boolean captureCape,
        boolean forceRefresh
    ) throws IOException, InterruptedException {
        Collection<Property> properties = profile.properties().get("textures");
        if (properties.isEmpty()) {
            throw new IOException("your launcher profile does not expose a textures property.");
        }
        JsonObject profileTextures = null;
        for (Property property : properties) {
            try {
                byte[] decoded = Base64.getDecoder().decode(property.value());
                JsonObject root = JsonParser.parseString(new String(decoded, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("textures") && root.get("textures").isJsonObject()) {
                    profileTextures = root.getAsJsonObject("textures");
                    break;
                }
            } catch (IllegalArgumentException | IllegalStateException | JsonParseException exception) {
                throw new IOException("the launcher profile contains invalid texture metadata.", exception);
            }
        }
        if (profileTextures == null) {
            throw new IOException("the launcher profile does not contain usable skin metadata.");
        }

        JsonObject skin = profileTextures.has("SKIN") && profileTextures.get("SKIN").isJsonObject()
            ? profileTextures.getAsJsonObject("SKIN")
            : null;
        JsonObject cape = profileTextures.has("CAPE") && profileTextures.get("CAPE").isJsonObject()
            ? profileTextures.getAsJsonObject("CAPE")
            : null;
        if (captureSkin && skin == null) {
            throw new IOException("the launcher profile does not contain a skin.");
        }

        byte[] skinPng = captureSkin
            ? downloadProfileTexture(requiredTextureUrl(skin), false, forceRefresh)
            : null;
        byte[] capePng = captureCape && cape != null
            ? downloadProfileTexture(requiredTextureUrl(cape), true, forceRefresh)
            : null;
        boolean slim = skin != null && skin.has("metadata") && skin.get("metadata").isJsonObject()
            && skin.getAsJsonObject("metadata").has("model")
            && "slim".equalsIgnoreCase(skin.getAsJsonObject("metadata").get("model").getAsString());
        return new CapturedTextures(skinPng, slim, capePng);
    }

    private static String requiredTextureUrl(JsonObject texture) throws IOException {
        if (!texture.has("url") || !texture.get("url").isJsonPrimitive()
            || !texture.getAsJsonPrimitive("url").isString()) {
            throw new IOException("the launcher texture URL is missing.");
        }
        return texture.get("url").getAsString();
    }

    private static byte[] downloadProfileTexture(String address, boolean cape, boolean forceRefresh)
        throws IOException, InterruptedException {
        URI uri = profileTextureUri(address);
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "SkinBridge/1.0")
            .header("Accept", "image/png")
            .GET();
        if (forceRefresh) {
            requestBuilder.header("Cache-Control", "no-cache");
        }
        HttpResponse<InputStream> response = HTTP_CLIENT.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            URI resolved = response.uri();
            if (!"https".equalsIgnoreCase(resolved.getScheme()) || resolved.getHost() == null || resolved.getUserInfo() != null) {
                throw new IOException("the texture server redirected to an unsafe URL.");
            }
            if (response.statusCode() != 200) {
                throw new IOException("the texture server responded with HTTP " + response.statusCode() + ".");
            }
            byte[] png = body.readNBytes(SkinUpdatePayload.MAX_SKIN_BYTES + 1);
            boolean valid = cape ? dev.skinbridge.PngCapeValidator.isValidCape(png) : PngSkinValidator.isValidSkin(png);
            if (!valid) {
                throw new IOException(cape
                    ? "the cape is not a valid 64x32 or 64x64 PNG."
                    : "the skin is not a valid 64x32 or 64x64 PNG.");
            }
            return png;
        }
    }

    private static URI profileTextureUri(String address) throws IOException {
        try {
            URI uri = URI.create(address);
            String host = uri.getHost();
            if ("http".equalsIgnoreCase(uri.getScheme()) && isTrustedHttpTextureHost(host)) {
                uri = URI.create("https" + address.substring(address.indexOf(':')));
            }
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IOException("texture URLs must use HTTPS and may not include credentials.");
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IOException("the launcher texture URL is invalid.", exception);
        }
    }

    private static boolean isTrustedHttpTextureHost(String host) {
        return host != null && ("textures.minecraft.net".equalsIgnoreCase(host)
            || host.equalsIgnoreCase("ely.by") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".ely.by")
            || host.equalsIgnoreCase("skmedix.pl") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".skmedix.pl")
            || host.equalsIgnoreCase("tlauncher.org") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".tlauncher.org")
            || host.equalsIgnoreCase("littleskin.cn") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".littleskin.cn"));
    }

    private static void downloadAndPublish(String url, boolean slim) {
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || client.player == null) {
            showMessage("Join a server before publishing a skin.");
            return;
        }
        UUID playerId = client.player.getUUID();

        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                byte[] png = downloadSkin(url);
                client.execute(() -> {
                    if (client.getConnection() == null) {
                        showMessage("The server connection closed before the skin could be sent.");
                        return;
                    }
                    ClientPlayNetworking.send(new SkinUpdatePayload(playerId, false, slim, png));
                    showMessage("Skin sent to the server.");
                });
            } catch (IOException | InterruptedException | IllegalArgumentException exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                client.execute(() -> showMessage("Could not load skin: " + exception.getMessage()));
            }
        });
    }

    private static byte[] downloadSkin(String address) throws IOException, InterruptedException {
        URI uri = URI.create(address);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("use a public HTTPS URL without credentials.");
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "SkinBridge/1.0")
            .GET()
            .build();
        HttpResponse<InputStream> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            URI resolved = response.uri();
            if (!"https".equalsIgnoreCase(resolved.getScheme()) || resolved.getHost() == null || resolved.getUserInfo() != null) {
                throw new IOException("the skin server redirected to an unsafe URL.");
            }
            if (response.statusCode() != 200) {
                throw new IOException("the skin server responded with HTTP " + response.statusCode() + ".");
            }
            byte[] png = body.readNBytes(SkinUpdatePayload.MAX_SKIN_BYTES + 1);
            if (png.length > SkinUpdatePayload.MAX_SKIN_BYTES || !PngSkinValidator.isValidSkin(png)) {
                throw new IOException("the image must be a 64x64 or 64x32 skin PNG no larger than 128 KiB.");
            }
            try (NativeImage image = NativeImage.read(png)) {
                if (image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
                    throw new IOException("the PNG is not a 64x64 or 64x32 Minecraft skin.");
                }
            }
            return png;
        }
    }

    private static void applyUpdate(SkinUpdatePayload payload) {
        Minecraft client = Minecraft.getInstance();
        Identifier textureId = textureId(payload.playerId());
        if (payload.clear()) {
            SKINS.remove(payload.playerId());
            client.getTextureManager().release(textureId);
            if (client.player != null && client.player.getUUID().equals(payload.playerId())) {
                clearSavedSkin();
                saveConfig();
            }
            return;
        }

        try {
            NativeImage image = NativeImage.read(payload.png());
            if (image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
                image.close();
                throw new IOException("skin dimensions must be 64x64 or 64x32");
            }

            DynamicTexture texture = new DynamicTexture(() -> "SkinBridge " + payload.playerId(), image);
            client.getTextureManager().register(textureId, texture);
            ClientAsset.ResourceTexture body = new ClientAsset.ResourceTexture(textureId, textureId);
            PlayerModelType model = payload.slim() ? PlayerModelType.SLIM : PlayerModelType.WIDE;
            SKINS.put(payload.playerId(), PlayerSkin.insecure(body, null, null, model));
            rememberSavedSkin(payload.playerId(), payload.slim(), payload.png());
        } catch (IOException | IllegalArgumentException exception) {
            showMessage("The server sent an invalid skin: " + exception.getMessage());
        }
    }

    private static void applyCapeUpdate(CapeUpdatePayload payload) {
        Minecraft client = Minecraft.getInstance();
        Identifier textureId = capeTextureId(payload.playerId());
        if (payload.action() == CapeUpdatePayload.Action.RESET) {
            CAPES.remove(payload.playerId());
            client.getTextureManager().release(textureId);
            return;
        }
        if (payload.action() == CapeUpdatePayload.Action.OFF) {
            CAPES.put(payload.playerId(), new CapeOverride(null, true));
            client.getTextureManager().release(textureId);
            return;
        }

        try {
            NativeImage image = NativeImage.read(payload.png());
            if (image.getWidth() != 64 || (image.getHeight() != 32 && image.getHeight() != 64)) {
                image.close();
                throw new IOException("cape dimensions must be 64x32 or 64x64");
            }
            DynamicTexture texture = new DynamicTexture(() -> "SkinBridge cape " + payload.playerId(), image);
            client.getTextureManager().register(textureId, texture);
            ClientAsset.ResourceTexture cape = new ClientAsset.ResourceTexture(textureId, textureId);
            CAPES.put(payload.playerId(), new CapeOverride(cape, false));
        } catch (IOException | IllegalArgumentException exception) {
            showMessage("The server sent an invalid cape: " + exception.getMessage());
        }
    }

    private static Identifier textureId(UUID playerId) {
        return Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "skins/" + playerId);
    }

    private static Identifier capeTextureId(UUID playerId) {
        return Identifier.fromNamespaceAndPath(SkinBridge.MOD_ID, "capes/" + playerId);
    }

    private static void clearAll() {
        Minecraft client = Minecraft.getInstance();
        for (UUID playerId : SKINS.keySet()) {
            client.getTextureManager().release(textureId(playerId));
        }
        SKINS.clear();
        for (UUID playerId : CAPES.keySet()) {
            client.getTextureManager().release(capeTextureId(playerId));
        }
        CAPES.clear();
    }

    public static void showMessage(String message) {
        Minecraft client = Minecraft.getInstance();
        if (config.chatNotifications && client.player != null) {
            client.player.sendSystemMessage(SkinBridgeChat.info(message));
        }
    }

    private record CapturedTextures(byte[] skin, boolean slim, byte[] cape) {
    }

    private record CapeOverride(ClientAsset.Texture texture, boolean hidden) {
    }
}
