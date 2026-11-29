package dev.skinbridge;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.imageio.ImageIO;

public final class PngSkinValidator {
    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    private PngSkinValidator() {
    }

    public static boolean isValidSkin(byte[] png) {
        if (png == null || png.length < 24 || png.length > SkinUpdatePayload.MAX_SKIN_BYTES) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (png[i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        if (png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') {
            return false;
        }

        ByteBuffer header = ByteBuffer.wrap(png, 16, 8).order(ByteOrder.BIG_ENDIAN);
        int width = header.getInt();
        int height = header.getInt();
        if (width != 64 || (height != 64 && height != 32)) {
            return false;
        }

        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            return image != null && image.getWidth() == 64 && (image.getHeight() == 64 || image.getHeight() == 32);
        } catch (IOException exception) {
            return false;
        }
    }
}
