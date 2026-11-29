package dev.skinbridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SkinProviderResolver {
    private static final String USER_AGENT = "SkinBridge/1.0";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
    private static final long CACHE_TTL_MILLIS = java.time.Duration.ofMinutes(5).toMillis();
    private static final int MAX_CACHE_ENTRIES = 1_024;
    private static final Map<CacheKey, CachedSkin> SKIN_CACHE = new ConcurrentHashMap<>();
    private static final Map<CacheKey, CachedCape> CAPE_CACHE = new ConcurrentHashMap<>();

    private SkinProviderResolver() {
    }

    public static SkinData fetch(SkinSourcePayload.Source source, String username) throws IOException, InterruptedException {
        return fetch(source, username, false);
    }

    public static SkinData fetch(SkinSourcePayload.Source source, String username, boolean forceRefresh)
        throws IOException, InterruptedException {
        validateUsername(username);
        CacheKey key = cacheKey(source, username);
        CachedSkin cached = SKIN_CACHE.get(key);
        long now = System.currentTimeMillis();
        if (!forceRefresh && cached != null && now - cached.fetchedAt() < CACHE_TTL_MILLIS) {
            return copy(cached.skin());
        }

        JsonObject textures = fetchTextures(source, username);
        SkinData skin = downloadTexture(textures, "SKIN", sourceName(source));
        if (skin == null && source == SkinSourcePayload.Source.TLAUNCHER) {
            skin = fetchTlauncherSkin(username.toLowerCase(Locale.ROOT));
        }
        cacheSkin(key, skin);
        return copy(skin);
    }

    public static CapeData fetchCape(SkinSourcePayload.Source source, String username) throws IOException, InterruptedException {
        return fetchCape(source, username, false);
    }

    public static CapeData fetchCape(SkinSourcePayload.Source source, String username, boolean forceRefresh)
        throws IOException, InterruptedException {
        validateUsername(username);
        CacheKey key = cacheKey(source, username);
        CachedCape cached = CAPE_CACHE.get(key);
        long now = System.currentTimeMillis();
        if (!forceRefresh && cached != null && now - cached.fetchedAt() < CACHE_TTL_MILLIS) {
            return copy(cached.cape());
        }

        JsonObject textures = fetchTextures(source, username);
        CapeData cape = downloadCapeTexture(textures, sourceName(source));
        if (cape == null && source == SkinSourcePayload.Source.TLAUNCHER) {
            cape = fetchTlauncherCape(username.toLowerCase(Locale.ROOT));
        }
        cacheCape(key, cape);
        return copy(cape);
    }

    static void clearCache() {
        SKIN_CACHE.clear();
        CAPE_CACHE.clear();
    }

    private static void validateUsername(String username) throws IOException {
        if (username == null || !username.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IOException("Username must contain 1-16 letters, numbers, or underscores.");
        }
    }

    private static CacheKey cacheKey(SkinSourcePayload.Source source, String username) throws IOException {
        if (source == SkinSourcePayload.Source.CURRENT) {
            throw new IOException("Current client textures are available only from that player's client.");
        }
        String normalized = source == SkinSourcePayload.Source.TLAUNCHER
            ? username.toLowerCase(Locale.ROOT)
            : username;
        return new CacheKey(source, normalized);
    }

    private static void cacheSkin(CacheKey key, SkinData skin) {
        if (SKIN_CACHE.size() >= MAX_CACHE_ENTRIES) {
            SKIN_CACHE.clear();
        }
        SKIN_CACHE.put(key, new CachedSkin(copy(skin), System.currentTimeMillis()));
    }

    private static void cacheCape(CacheKey key, CapeData cape) {
        if (CAPE_CACHE.size() >= MAX_CACHE_ENTRIES) {
            CAPE_CACHE.clear();
        }
        CAPE_CACHE.put(key, new CachedCape(copy(cape), System.currentTimeMillis()));
    }

    private static SkinData copy(SkinData skin) {
        return skin == null ? null : new SkinData(skin.png().clone(), skin.slim());
    }

    private static CapeData copy(CapeData cape) {
        return cape == null ? null : new CapeData(cape.png().clone());
    }

    static UUID offlineUuid(String username) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }

    private static String sourceName(SkinSourcePayload.Source source) {
        return switch (source) {
            case SKLAUNCHER -> "SKlauncher";
            case TLAUNCHER -> "TLauncher";
            case ORIGINAL -> "Mojang";
            case ELYBY -> "Ely.by";
            case CURRENT -> throw new IllegalArgumentException("Current client textures cannot be resolved by the server.");
            case LITTLESKIN -> "LittleSkin";
        };
    }

    private static JsonObject fetchTextures(SkinSourcePayload.Source source, String username)
        throws IOException, InterruptedException {
        return switch (source) {
            case SKLAUNCHER -> fetchSklauncherTextures(username);
            case TLAUNCHER -> fetchTlauncherTextures(username);
            case ORIGINAL -> fetchOriginalTextures(username);
            case ELYBY -> fetchElybyTextures(username);
            case CURRENT -> throw new IOException(
                "Current client textures are transferred directly from the player; do not request them by username."
            );
            case LITTLESKIN -> fetchLittleskinTextures(username);
        };
    }

    private static JsonObject fetchSklauncherTextures(String username) throws IOException, InterruptedException {
        String uuid = offlineUuid(username).toString().replace("-", "");
        URI profileUri = URI.create("https://sessionserver.skmedix.pl/profile/secure/" + uuid + ".json");
        TextResponse profileResponse = getText(profileUri, "sessionserver.skmedix.pl", "sklauncher/3.2");
        if (profileResponse.statusCode() == 404 || profileResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(profileResponse.statusCode(), "SKlauncher");

        JsonObject profile = parseJson(profileResponse.body(), "SKlauncher profile");
        return texturesFromProfile(profile);
    }

    private static JsonObject fetchTlauncherTextures(String username) throws IOException, InterruptedException {
        String normalizedUsername = username.toLowerCase(Locale.ROOT);
        URI profileUri = URI.create("https://auth.tlauncher.org/skin/profile/texture/login/" + normalizedUsername);
        TextResponse profileResponse = getText(profileUri, "auth.tlauncher.org", USER_AGENT);
        if (profileResponse.statusCode() == 404 || profileResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(profileResponse.statusCode(), "TLauncher");

        JsonObject profile = parseJson(profileResponse.body(), "TLauncher profile");
        if (!profile.has("SKIN") && !profile.has("CAPE") && !profile.has("textures") && !profile.has("properties")) {
            return new JsonObject();
        }
        return texturesFromProfile(profile);
    }

    private static JsonObject fetchOriginalTextures(String username) throws IOException, InterruptedException {
        URI lookupUri = URI.create("https://api.mojang.com/users/profiles/minecraft/" + username);
        TextResponse lookupResponse = getText(lookupUri, "api.mojang.com", USER_AGENT);
        if (lookupResponse.statusCode() == 404 || lookupResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(lookupResponse.statusCode(), "Mojang");

        JsonObject lookup = parseJson(lookupResponse.body(), "Mojang profile");
        String uuid = requiredString(lookup, "id", "Mojang profile");
        if (!uuid.matches("[0-9a-fA-F]{32}")) {
            throw new IOException("Mojang returned an invalid profile UUID.");
        }

        URI profileUri = URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid + "?unsigned=false");
        TextResponse profileResponse = getText(profileUri, "sessionserver.mojang.com", USER_AGENT);
        if (profileResponse.statusCode() == 404 || profileResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(profileResponse.statusCode(), "Mojang");

        JsonObject profile = parseJson(profileResponse.body(), "Mojang texture profile");
        return texturesFromProfile(profile);
    }

    private static JsonObject fetchElybyTextures(String username) throws IOException, InterruptedException {
        URI profileUri = URI.create("https://skinsystem.ely.by/profile/" + username + "?unsigned=false");
        TextResponse profileResponse = getText(profileUri, "skinsystem.ely.by", USER_AGENT);
        if (profileResponse.statusCode() == 404 || profileResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(profileResponse.statusCode(), "Ely.by");
        return texturesFromProfile(parseJson(profileResponse.body(), "Ely.by profile"));
    }

    private static JsonObject fetchLittleskinTextures(String username) throws IOException, InterruptedException {
        URI lookupUri = URI.create("https://littleskin.cn/api/yggdrasil/api/profiles/minecraft");
        TextResponse lookupResponse = postText(
            lookupUri,
            "[\"" + username + "\"]",
            "littleskin.cn",
            USER_AGENT
        );
        if (lookupResponse.statusCode() == 404 || lookupResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(lookupResponse.statusCode(), "LittleSkin");

        JsonArray profiles;
        try {
            JsonElement parsed = JsonParser.parseString(lookupResponse.body());
            if (!parsed.isJsonArray()) {
                throw new IOException("LittleSkin profile lookup did not return a JSON array.");
            }
            profiles = parsed.getAsJsonArray();
        } catch (com.google.gson.JsonParseException exception) {
            throw new IOException("LittleSkin profile lookup returned invalid JSON.", exception);
        }
        if (profiles.isEmpty() || !profiles.get(0).isJsonObject()) {
            return new JsonObject();
        }

        String uuid = requiredString(profiles.get(0).getAsJsonObject(), "id", "LittleSkin profile");
        if (!uuid.matches("[0-9a-fA-F]{32}")) {
            throw new IOException("LittleSkin returned an invalid profile UUID.");
        }
        URI sessionUri = URI.create(
            "https://littleskin.cn/api/yggdrasil/sessionserver/session/minecraft/profile/" + uuid + "?unsigned=false"
        );
        TextResponse sessionResponse = getText(sessionUri, "littleskin.cn", USER_AGENT);
        if (sessionResponse.statusCode() == 404 || sessionResponse.statusCode() == 204) {
            return new JsonObject();
        }
        requireSuccess(sessionResponse.statusCode(), "LittleSkin");
        return texturesFromProfile(parseJson(sessionResponse.body(), "LittleSkin texture profile"));
    }

    private static SkinData fetchTlauncherSkin(String username) throws IOException, InterruptedException {
        byte[] png = fetchTlauncherPng(username, "skin");
        return png == null ? null : new SkinData(png, false);
    }

    private static CapeData fetchTlauncherCape(String username) throws IOException, InterruptedException {
        byte[] png = fetchTlauncherPng(username, "cape");
        return png == null ? null : new CapeData(png);
    }

    private static byte[] fetchTlauncherPng(String username, String type) throws IOException, InterruptedException {
        URI textureUri = tlauncherTextureUri(username, type);
        DownloadResponse response = getBytes(textureUri, allowedTextureHost("TLauncher"), USER_AGENT);
        if (response.statusCode() == 404 || response.statusCode() == 204) {
            return null;
        }
        requireSuccess(response.statusCode(), "TLauncher");

        byte[] png = response.body();
        boolean valid = "cape".equals(type) ? PngCapeValidator.isValidCape(png) : PngSkinValidator.isValidSkin(png);
        if (!valid) {
            throw new IOException("the TLauncher " + type + " file is not a PNG with valid dimensions.");
        }
        return png;
    }

    static URI tlauncherTextureUri(String username, String type) {
        return URI.create("https://auth.tlauncher.org/skin/fileservice/skins/" + type + "_" + username + ".png");
    }

    static JsonObject texturesFromProfile(JsonObject profile) throws IOException {
        if ((profile.has("SKIN") && profile.get("SKIN").isJsonObject())
            || (profile.has("CAPE") && profile.get("CAPE").isJsonObject())) {
            return profile;
        }
        if (profile.has("textures") && profile.get("textures").isJsonObject()) {
            return profile.getAsJsonObject("textures");
        }
        if (!profile.has("properties") || !profile.get("properties").isJsonArray()) {
            throw new IOException("the profile does not include a textures property.");
        }

        for (JsonElement element : profile.getAsJsonArray("properties")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject property = element.getAsJsonObject();
            if (!property.has("name") || !"textures".equals(property.get("name").getAsString())
                || !property.has("value")) {
                continue;
            }
            try {
                byte[] decoded = Base64.getDecoder().decode(property.get("value").getAsString());
                return parseJson(new String(decoded, StandardCharsets.UTF_8), "data tekstur").getAsJsonObject("textures");
            } catch (IllegalArgumentException exception) {
                throw new IOException("the profile texture data is invalid.", exception);
            }
        }
        throw new IOException("the profile does not contain a skin texture.");
    }

    private static SkinData downloadTexture(JsonObject textures, String key, String provider) throws IOException, InterruptedException {
        JsonElement skinElement = textures.get(key);
        if (skinElement == null || !skinElement.isJsonObject()) {
            return null;
        }
        JsonObject skin = skinElement.getAsJsonObject();
        String url = requiredString(skin, "url", "URL skin " + provider);
        URI uri = secureTextureUri(url, provider);
        DownloadResponse response = getBytes(uri, allowedTextureHost(provider), USER_AGENT);
        if (response.statusCode() == 404 || response.statusCode() == 204) {
            return null;
        }
        requireSuccess(response.statusCode(), provider);

        byte[] png = response.body();
        if (!PngSkinValidator.isValidSkin(png)) {
            throw new IOException("the " + provider + " texture is not a valid 64x64 or 64x32 skin PNG.");
        }

        boolean slim = false;
        if (skin.has("metadata") && skin.get("metadata").isJsonObject()) {
            JsonObject metadata = skin.getAsJsonObject("metadata");
            slim = metadata.has("model") && "slim".equalsIgnoreCase(metadata.get("model").getAsString());
        }
        return new SkinData(png, slim);
    }

    private static CapeData downloadCapeTexture(JsonObject textures, String provider) throws IOException, InterruptedException {
        JsonElement capeElement = textures.get("CAPE");
        if (capeElement == null || !capeElement.isJsonObject()) {
            return null;
        }
        JsonObject cape = capeElement.getAsJsonObject();
        String url = requiredString(cape, "url", "URL cape " + provider);
        URI uri = secureTextureUri(url, provider);
        DownloadResponse response = getBytes(uri, allowedTextureHost(provider), USER_AGENT);
        if (response.statusCode() == 404 || response.statusCode() == 204) {
            return null;
        }
        requireSuccess(response.statusCode(), provider);

        byte[] png = response.body();
        if (!PngCapeValidator.isValidCape(png)) {
            throw new IOException("the " + provider + " texture is not a valid 64x32 or 64x64 cape PNG.");
        }
        return new CapeData(png);
    }

    static URI secureTextureUri(String address, String provider) throws IOException {
        try {
            URI uri = URI.create(address);
            if ("http".equalsIgnoreCase(uri.getScheme())
                && allowedTextureHost(provider).test(uri.getHost())) {
                uri = URI.create("https" + address.substring(address.indexOf(':')));
            }
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                || !allowedTextureHost(provider).test(uri.getHost())) {
                throw new IOException("the texture URL from " + provider + " is not trusted.");
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IOException("the texture URL from " + provider + " is invalid.", exception);
        }
    }

    private static java.util.function.Predicate<String> allowedTextureHost(String provider) {
        return host -> switch (provider) {
            case "Mojang" -> "textures.minecraft.net".equalsIgnoreCase(host);
            case "TLauncher" -> "auth.tlauncher.org".equalsIgnoreCase(host);
            case "Ely.by" -> isElybyHost(host) || "textures.minecraft.net".equalsIgnoreCase(host);
            case "LittleSkin" -> isLittleSkinHost(host);
            case "SKlauncher" -> "textures.minecraft.net".equalsIgnoreCase(host) || isSkmedixHost(host);
            default -> false;
        };
    }

    private static boolean isSkmedixHost(String host) {
        return host != null && (host.equalsIgnoreCase("skmedix.pl") || host.toLowerCase(Locale.ROOT).endsWith(".skmedix.pl"));
    }

    private static boolean isElybyHost(String host) {
        return host != null && (host.equalsIgnoreCase("ely.by") || host.toLowerCase(Locale.ROOT).endsWith(".ely.by"));
    }

    private static boolean isLittleSkinHost(String host) {
        return host != null
            && (host.equalsIgnoreCase("littleskin.cn") || host.toLowerCase(Locale.ROOT).endsWith(".littleskin.cn"));
    }

    private static TextResponse getText(URI uri, String expectedHost, String userAgent) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(java.time.Duration.ofSeconds(15))
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .GET()
            .build();
        HttpResponse<java.io.InputStream> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (java.io.InputStream body = response.body()) {
            if (!expectedHost.equalsIgnoreCase(response.uri().getHost()) || !"https".equalsIgnoreCase(response.uri().getScheme())) {
                throw new IOException("the profile service redirected to an untrusted host.");
            }
            byte[] json = body.readNBytes(64 * 1024 + 1);
            if (json.length > 64 * 1024) {
                throw new IOException("the profile response exceeds the size limit.");
            }
            return new TextResponse(response.statusCode(), new String(json, StandardCharsets.UTF_8));
        }
    }

    private static TextResponse postText(URI uri, String json, String expectedHost, String userAgent)
        throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(java.time.Duration.ofSeconds(15))
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
            .build();
        HttpResponse<java.io.InputStream> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (java.io.InputStream body = response.body()) {
            if (!expectedHost.equalsIgnoreCase(response.uri().getHost())
                || !"https".equalsIgnoreCase(response.uri().getScheme())) {
                throw new IOException("LittleSkin redirected the profile request to an untrusted host.");
            }
            byte[] content = body.readNBytes(64 * 1024 + 1);
            if (content.length > 64 * 1024) {
                throw new IOException("LittleSkin profile response exceeds the size limit.");
            }
            return new TextResponse(response.statusCode(), new String(content, StandardCharsets.UTF_8));
        }
    }

    private static DownloadResponse getBytes(URI uri, java.util.function.Predicate<String> allowedHost, String userAgent)
        throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(java.time.Duration.ofSeconds(20))
            .header("User-Agent", userAgent)
            .header("Accept", "image/png")
            .GET()
            .build();
        HttpResponse<java.io.InputStream> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (java.io.InputStream body = response.body()) {
            if (!"https".equalsIgnoreCase(response.uri().getScheme()) || !allowedHost.test(response.uri().getHost())) {
                throw new IOException("the texture server redirected to an untrusted host.");
            }
            if (response.statusCode() != 200) {
                return new DownloadResponse(response.statusCode(), new byte[0]);
            }
            byte[] png = body.readNBytes(SkinUpdatePayload.MAX_SKIN_BYTES + 1);
            if (png.length > SkinUpdatePayload.MAX_SKIN_BYTES) {
                throw new IOException("the skin file exceeds the 128 KiB limit.");
            }
            return new DownloadResponse(response.statusCode(), png);
        }
    }

    private static JsonObject parseJson(String json, String description) throws IOException {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw new IOException(description + " is not a JSON object.");
            }
            return parsed.getAsJsonObject();
        } catch (IllegalStateException | com.google.gson.JsonParseException exception) {
            throw new IOException(description + " is invalid.", exception);
        }
    }

    private static String requiredString(JsonObject object, String key, String description) throws IOException {
        if (!object.has(key) || !object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isString()) {
            throw new IOException(description + " is unavailable.");
        }
        return object.get(key).getAsString();
    }

    private static void requireSuccess(int status, String provider) throws IOException {
        if (status < 200 || status >= 300) {
            throw new IOException(provider + " responded with HTTP " + status + ".");
        }
    }

    public record SkinData(byte[] png, boolean slim) {
    }

    public record CapeData(byte[] png) {
    }

    private record CacheKey(SkinSourcePayload.Source source, String username) {
    }

    private record CachedSkin(SkinData skin, long fetchedAt) {
    }

    private record CachedCape(CapeData cape, long fetchedAt) {
    }

    private record TextResponse(int statusCode, String body) {
    }

    private record DownloadResponse(int statusCode, byte[] body) {
    }
}
