package dev.skinbridge.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

public final class SkinBridgeConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("skinbridge.json");

    public String skinSource = "CURRENT";
    public String skinUsername = "";
    public String capeSource = "CURRENT";
    public String capeUsername = "";
    public boolean capeEnabled = true;
    public boolean autoApply = true;
    public boolean chatNotifications = true;
    public String savedSkinPlayerId = "";
    public String savedSkinPng = "";
    public boolean savedSkinSlim;
    public List<Preset> presets = new ArrayList<>();

    public static SkinBridgeConfig load() throws IOException {
        if (!Files.exists(FILE)) {
            return new SkinBridgeConfig();
        }
        try (Reader reader = Files.newBufferedReader(FILE)) {
            SkinBridgeConfig config = GSON.fromJson(reader, SkinBridgeConfig.class);
            if (config == null) {
                throw new IOException("SkinBridge settings file is empty.");
            }
            if (config.presets == null) {
                config.presets = new ArrayList<>();
            }
            validate(config);
            return config;
        } catch (JsonParseException exception) {
            throw new IOException("SkinBridge settings file contains invalid JSON.", exception);
        } catch (IllegalStateException exception) {
            throw new IOException("SkinBridge settings file has an invalid value.", exception);
        }
    }

    public void save() throws IOException {
        validate(this);
        Files.createDirectories(FILE.getParent());
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            GSON.toJson(this, writer);
        }
    }

    private static void validate(SkinBridgeConfig config) throws IOException {
        validateSource(config.skinSource);
        validateSource(config.capeSource);
        validateUsername(config.skinUsername);
        validateUsername(config.capeUsername);
        if (config.presets.size() > 10) {
            throw new IOException("SkinBridge settings may contain no more than 10 presets.");
        }
        for (Preset preset : config.presets) {
            if (preset == null || preset.name == null || preset.name.isBlank() || preset.name.length() > 24) {
                throw new IOException("SkinBridge settings contain a preset with an invalid name.");
            }
            validateSource(preset.skinSource);
            validateSource(preset.capeSource);
            validateUsername(preset.skinUsername);
            validateUsername(preset.capeUsername);
        }
    }

    private static void validateSource(String source) throws IOException {
        try {
            dev.skinbridge.SkinSourcePayload.Source.valueOf(source);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IOException("SkinBridge settings contain an unknown provider.", exception);
        }
    }

    private static void validateUsername(String username) throws IOException {
        if (username == null || (!username.isEmpty() && !username.matches("[A-Za-z0-9_]{1,16}"))) {
            throw new IOException("SkinBridge settings contain an invalid username.");
        }
    }

    public static final class Preset {
        public String name;
        public String skinSource;
        public String skinUsername;
        public String capeSource;
        public String capeUsername;
        public boolean capeEnabled;

        public Preset() {
        }

        public Preset(
            String name,
            String skinSource,
            String skinUsername,
            String capeSource,
            String capeUsername,
            boolean capeEnabled
        ) {
            this.name = name;
            this.skinSource = skinSource;
            this.skinUsername = skinUsername;
            this.capeSource = capeSource;
            this.capeUsername = capeUsername;
            this.capeEnabled = capeEnabled;
        }
    }
}
