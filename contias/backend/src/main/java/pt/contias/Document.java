package pt.contias;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.apache.pdfbox.Loader;

record Document(String filename, String mediaType, byte[] content) {
    private static final int VALIDATION_EDGE = 2048;

    static Document verified(String originalName, byte[] bytes) {
        if (originalName == null || bytes.length == 0) throw new InvalidInvoice("file");
        String name = originalName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"]", "_");
        int dot = name.lastIndexOf('.');
        if (dot < 1) throw new UnsupportedDocument();
        String format = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (format.equals("jpg")) format = "jpeg";
        try {
            switch (format) {
                case "pdf" -> checkPdf(bytes);
                case "png", "jpeg", "webp" -> checkImage(format, bytes);
                default -> throw new UnsupportedDocument();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new UnsupportedDocument(ex);
        }
        return new Document(name, format.equals("pdf") ? "application/pdf" : "image/" + format, bytes);
    }

    private static void checkPdf(byte[] bytes) throws IOException {
        try (var pdf = Loader.loadPDF(bytes)) {
            if (pdf.getNumberOfPages() < 1) throw new UnsupportedDocument();
        }
    }

    private static void checkImage(String format, byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new UnsupportedDocument();
            var reader = readers.next();
            try {
                reader.setInput(input);
                if (!format.equalsIgnoreCase(reader.getFormatName())) throw new UnsupportedDocument();
                // Sample high-resolution scans without changing the stored original.
                int longestEdge = Math.max(reader.getWidth(0), reader.getHeight(0));
                int step = Math.ceilDiv(longestEdge, VALIDATION_EDGE);
                var options = reader.getDefaultReadParam();
                options.setSourceSubsampling(step, step, 0, 0);
                reader.read(0, options).flush();
            } finally {
                reader.dispose();
            }
        }
    }
}

class UnsupportedDocument extends RuntimeException {
    UnsupportedDocument() {}
    UnsupportedDocument(Throwable cause) {
        super(cause);
    }
}
