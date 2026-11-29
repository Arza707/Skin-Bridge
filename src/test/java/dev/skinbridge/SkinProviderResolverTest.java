package dev.skinbridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

final class SkinProviderResolverTest {
    @Test
    void parsesTlauncherProfileTextureJson() throws IOException {
        JsonObject profile = JsonParser.parseString("""
            {
              "SKIN":{"url":"http://auth.tlauncher.org/skin/fileservice/skins/skin_player.png"},
              "CAPE":{"url":"http://auth.tlauncher.org/skin/fileservice/skins/cape_player.png"}
            }
            """).getAsJsonObject();

        JsonObject textures = SkinProviderResolver.texturesFromProfile(profile);

        assertEquals(
            "http://auth.tlauncher.org/skin/fileservice/skins/skin_player.png",
            textures.getAsJsonObject("SKIN").get("url").getAsString()
        );
        assertEquals(
            "http://auth.tlauncher.org/skin/fileservice/skins/cape_player.png",
            textures.getAsJsonObject("CAPE").get("url").getAsString()
        );
    }

    @Test
    void buildsTlauncherCapeFileUrl() {
        assertEquals(
            URI.create("https://auth.tlauncher.org/skin/fileservice/skins/cape_wemmbu.png"),
            SkinProviderResolver.tlauncherTextureUri("wemmbu", "cape")
        );
    }

    @Test
    void parsesYggdrasilTextureProperty() throws IOException {
        String encodedTextures = Base64.getEncoder().encodeToString("""
            {"textures":{"SKIN":{"url":"https://textures.skmedix.pl/skin.png","metadata":{"model":"slim"}}}}
            """.getBytes(StandardCharsets.UTF_8));
        JsonObject profile = JsonParser.parseString("""
            {"properties":[{"name":"textures","value":"%s"}]}
            """.formatted(encodedTextures)).getAsJsonObject();

        JsonObject skin = SkinProviderResolver.texturesFromProfile(profile).getAsJsonObject("SKIN");

        assertEquals("https://textures.skmedix.pl/skin.png", skin.get("url").getAsString());
        assertEquals("slim", skin.getAsJsonObject("metadata").get("model").getAsString());
    }

    @Test
    void upgradesKnownHttpTextureUrlsAndRejectsOtherHosts() throws IOException {
        assertEquals(
            URI.create("https://auth.tlauncher.org/skin/fileservice/skins/skin_player.png"),
            SkinProviderResolver.secureTextureUri(
                "http://auth.tlauncher.org/skin/fileservice/skins/skin_player.png",
                "TLauncher"
            )
        );
        assertEquals(
            URI.create("https://textures.minecraft.net/texture/example"),
            SkinProviderResolver.secureTextureUri("http://textures.minecraft.net/texture/example", "Mojang")
        );
        assertEquals(
            URI.create("https://ely.by/storage/skins/example.png"),
            SkinProviderResolver.secureTextureUri("http://ely.by/storage/skins/example.png", "Ely.by")
        );
        assertEquals(
            URI.create("https://littleskin.cn/textures/example"),
            SkinProviderResolver.secureTextureUri("https://littleskin.cn/textures/example", "LittleSkin")
        );
        assertThrows(
            IOException.class,
            () -> SkinProviderResolver.secureTextureUri("https://example.com/skin.png", "TLauncher")
        );
    }

    @Test
    void parsesLittleSkinYggdrasilTextureProperty() throws IOException {
        String encodedTextures = Base64.getEncoder().encodeToString("""
            {"textures":{"SKIN":{"url":"https://littleskin.cn/textures/example","metadata":{"model":"slim"}}}}
            """.getBytes(StandardCharsets.UTF_8));
        JsonObject profile = JsonParser.parseString("""
            {"properties":[{"name":"textures","value":"%s"}]}
            """.formatted(encodedTextures)).getAsJsonObject();

        JsonObject skin = SkinProviderResolver.texturesFromProfile(profile).getAsJsonObject("SKIN");

        assertEquals("https://littleskin.cn/textures/example", skin.get("url").getAsString());
        assertEquals("slim", skin.getAsJsonObject("metadata").get("model").getAsString());
    }

    @Test
    void currentClientSourceCannotBeResolvedByTheServer() {
        assertThrows(
            IOException.class,
            () -> SkinProviderResolver.fetch(SkinSourcePayload.Source.CURRENT, "Player")
        );
    }
}
