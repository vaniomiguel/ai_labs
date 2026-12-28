package pt.contias.service.extraction;

import java.io.IOException;
import java.util.List;
import java.util.StringJoiner;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import pt.contias.exception.ExtractionFailed;

final class PdfExtraction extends PDFTextStripper {
    private static final float TARGET_SCALE = 300f / 72;
    private static final int MAX_RENDER_EDGE = 4096;
    private static final double SCAN_AREA_FRACTION = 0.20;
    private final ImageOcr ocr;
    private boolean hasScan;

    PdfExtraction(ImageOcr ocr) {
        this.ocr = ocr;
        setSortByPosition(true);
    }

    String read(byte[] bytes) throws IOException, InterruptedException {
        try (var pdf = Loader.loadPDF(bytes)) {
            var renderer = new PDFRenderer(pdf);
            renderer.setSubsamplingAllowed(true);
            var pages = new StringJoiner("\n\n");
            boolean unreadableScan = false;
            for (int index = 0; index < pdf.getNumberOfPages(); index++) {
                if (Thread.interrupted()) throw new InterruptedException();
                var page = pdf.getPage(index);
                if (!page.hasContents()) continue;
                String text = readPage(pdf, renderer, index, page);
                if (text == null || text.isBlank()) unreadableScan = true;
                else pages.add(text);
            }
            // A partial invoice must not be sent for classification.
            if (unreadableScan && pages.length() > 0) throw new ExtractionFailed("Incomplete PDF");
            return pages.toString();
        }
    }

    private String readPage(PDDocument pdf, PDFRenderer renderer, int index, PDPage page)
            throws IOException, InterruptedException {
        hasScan = false;
        setStartPage(index + 1);
        setEndPage(index + 1);
        String text = getText(pdf).strip();
        if (hasScan || text.isBlank() || text.contains("\uFFFD")) {
            return recognize(renderer, index, page);
        }
        return text;
    }

    // A readable header can sit above a scanned invoice. OCR the whole page once in that case.
    @Override
    protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
        if ("Do".equals(operator.getName()) && !operands.isEmpty()
                && operands.getFirst() instanceof COSName name && getResources().isImageXObject(name)) {
            var matrix = getGraphicsState().getCurrentTransformationMatrix();
            var box = getCurrentPage().getCropBox();
            double area = matrix.getScalingFactorX() * matrix.getScalingFactorY();
            hasScan |= area >= box.getWidth() * box.getHeight() * SCAN_AREA_FRACTION;
        }
        super.processOperator(operator, operands);
    }

    private String recognize(PDFRenderer renderer, int index, PDPage page) throws IOException, InterruptedException {
        var box = page.getCropBox();
        float scale = Math.min(TARGET_SCALE, MAX_RENDER_EDGE / Math.max(box.getWidth(), box.getHeight()));
        var image = renderer.renderImage(index, scale, ImageType.GRAY);
        try {
            return ocr.recognize(image);
        } finally {
            image.flush();
        }
    }
}
