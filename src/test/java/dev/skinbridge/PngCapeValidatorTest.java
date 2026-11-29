package dev.skinbridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class PngCapeValidatorTest {
    @Test
    void acceptsLegacyAndCurrentCapeDimensions() throws IOException {
        assertTrue(PngCapeValidator.isValidCape(createPng(64, 32)));
        assertTrue(PngCapeValidator.isValidCape(createPng(64, 64)));
    }

    @Test
    void rejectsOtherDimensionsAndMalformedPngs() throws IOException {
        assertFalse(PngCapeValidator.isValidCape(createPng(128, 128)));
        assertFalse(PngCapeValidator.isValidCape(new byte[24]));
    }

    private static byte[] createPng(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
