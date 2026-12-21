package pt.contias;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

interface ImageOcr {
    String recognize(BufferedImage image) throws IOException, InterruptedException;
}

@Component
class Tesseract implements ImageOcr {
    private static final int PAGE_SECONDS = 45;
    private static final int MAX_OUTPUT_BYTES = 2_000_000;
    private final List<String> command;

    Tesseract(@Value("${ocr.execution-mode}") String mode,
              @Value("${ocr.compose-file:}") String composeFile) {
        var args = new ArrayList<String>();
        switch (mode) {
            // Bound the remote process even if the Docker client disconnects.
            case "docker" -> args.addAll(List.of("docker", "compose", "-f", localCompose(composeFile),
                    "exec", "-T", "tesseract", "timeout", "-k", "2", Integer.toString(PAGE_SECONDS)));
            case "native" -> { }
            default -> throw new IllegalArgumentException("Invalid OCR execution mode");
        }
        args.addAll(List.of("tesseract", "stdin", "stdout", "-l", "por+eng"));
        command = List.copyOf(args);
    }

    private static String localCompose(String configured) {
        if (!configured.isBlank()) return configured;
        for (String root : List.of(".", "..", "contias")) {
            Path file = Path.of(root, "compose.local.yaml");
            if (Files.isRegularFile(file)) return file.toString();
        }
        return "compose.local.yaml";
    }

    @Override
    public String recognize(BufferedImage image) throws IOException, InterruptedException {
        Path input = Files.createTempFile("contias-", ".png");
        try {
            ImageIO.write(image, "png", input.toFile());
            return run(input);
        } finally {
            Files.deleteIfExists(input);
        }
    }

    private String run(Path input) throws IOException, InterruptedException {
        Path output = Files.createTempFile("contias-", ".txt");
        try {
            var process = new ProcessBuilder(command).redirectInput(input.toFile())
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!process.waitFor(PAGE_SECONDS + 5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                    throw new IOException("OCR process failed or timed out");
                }
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
            if (Files.size(output) > MAX_OUTPUT_BYTES) throw new IOException("OCR output too large");
            return Files.readString(output).strip();
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
