package dev.skinbridge;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

public final class PngCapeValidator {
    private PngCapeValidator() {
    }

    public static boolean isValidCape(byte[] png) {
        if (png == null || png.length < 24 || png.length > SkinUpdatePayload.MAX_SKIN_BYTES) {
            return false;
        }
        byte[] signature = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
        for (int i = 0; i < signature.length; i++) {
            if (png[i] != signature[i]) {
                return false;
            }
        }
        if (png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R'
            || png[16] != 0 || png[17] != 0 || png[18] != 0 || png[19] != 64
            || png[20] != 0 || png[21] != 0 || png[22] != 0 || (png[23] != 32 && png[23] != 64)) {
            return false;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            return image != null && image.getWidth() == 64
                && (image.getHeight() == 32 || image.getHeight() == 64);
        } catch (IOException exception) {
            return false;
        }
    }
}
