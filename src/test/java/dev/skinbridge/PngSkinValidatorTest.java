package dev.skinbridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class PngSkinValidatorTest {
    @Test
    void acceptsStandardAndLegacySkinSizes() throws IOException {
        assertTrue(PngSkinValidator.isValidSkin(createPng(64, 64)));
        assertTrue(PngSkinValidator.isValidSkin(createPng(64, 32)));
    }

    @Test
    void rejectsNonSkinDimensionsAndMalformedPngs() throws IOException {
        assertFalse(PngSkinValidator.isValidSkin(createPng(128, 128)));
        assertFalse(PngSkinValidator.isValidSkin(new byte[24]));

        byte[] truncated = createPng(64, 64);
        assertFalse(PngSkinValidator.isValidSkin(java.util.Arrays.copyOf(truncated, 24)));
    }

    private static byte[] createPng(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
