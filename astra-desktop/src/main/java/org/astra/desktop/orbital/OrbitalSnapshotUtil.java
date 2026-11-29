package org.astra.desktop.orbital;

import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Pure JavaFX/AWT PNG screenshot exporter using {@link PixelReader} (avoids javafx.embed.swing).
 */
public final class OrbitalSnapshotUtil {

    private OrbitalSnapshotUtil() {
    }

    public static void savePng(WritableImage snap, Path outputPath) throws IOException {
        int w = (int) snap.getWidth();
        int h = (int) snap.getHeight();
        BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader pr = snap.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                bi.setRGB(x, y, pr.getArgb(x, y));
            }
        }
        ImageIO.write(bi, "png", outputPath.toFile());
    }
}
