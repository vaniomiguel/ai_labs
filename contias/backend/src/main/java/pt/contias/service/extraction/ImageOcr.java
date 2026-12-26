package pt.contias.service.extraction;

import java.awt.image.BufferedImage;
import java.io.IOException;

public interface ImageOcr {
    String recognize(BufferedImage image) throws IOException, InterruptedException;
}
