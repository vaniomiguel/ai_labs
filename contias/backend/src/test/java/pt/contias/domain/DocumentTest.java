package pt.contias.domain;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import pt.contias.exception.UnsupportedDocument;
import static org.junit.jupiter.api.Assertions.*;

class DocumentTest {
    @Test
    void preservesMultipageOriginal() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            pdf.addPage(new PDPage());
            pdf.save(output);
        }
        byte[] bytes = output.toByteArray();
        assertArrayEquals(bytes, Document.verified("bill.PDF", bytes).content());
        assertThrows(UnsupportedDocument.class, () -> Document.verified("bill.jpg", bytes));
    }

    @Test
    void checksImageFormat() throws Exception {
        var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", output);
        byte[] bytes = output.toByteArray();
        assertEquals("image/jpeg", Document.verified("foto.jpg", bytes).mediaType());
        assertThrows(UnsupportedDocument.class, () -> Document.verified("foto.png", bytes));
    }
}
