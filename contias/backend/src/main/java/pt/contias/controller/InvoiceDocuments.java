package pt.contias.controller;

import java.io.IOException;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import pt.contias.domain.Document;
import pt.contias.exception.InvalidInvoice;

final class InvoiceDocuments {
    private InvoiceDocuments() {}

    static Document document(MultipartHttpServletRequest request) throws IOException {
        var parts = request.getMultiFileMap();
        if (parts.keySet().stream().anyMatch(key -> !key.equals("file") && !key.equals("invoice"))
                || parts.getOrDefault("invoice", List.of()).size() > 1) {
            throw new InvalidInvoice("file");
        }
        List<MultipartFile> files = request.getFiles("file");
        if (files.isEmpty()) return null;
        if (files.size() != 1) throw new InvalidInvoice("file");
        var file = files.getFirst();
        return Document.verified(file.getOriginalFilename(), file.getBytes());
    }
}
