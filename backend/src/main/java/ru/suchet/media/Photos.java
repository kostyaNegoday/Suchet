package ru.suchet.media;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;
import javax.imageio.stream.FileImageOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Component
public class Photos {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 4096;
    private static final int MAX_DECODED_PIXELS = 2048 * 2048;
    private static final Logger log = LoggerFactory.getLogger(Photos.class);
    private final Path root;
    private final Semaphore processing = new Semaphore(1);

    public Photos(@Value("${suchet.upload-directory:./uploads}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }

    public Image store(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid();
        }
        if (!processing.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Обрабатывается другое фото. Повторите загрузку через несколько секунд.");
        }

        UUID id = UUID.randomUUID();
        boolean stored = false;
        try {
            String mime = encode(file, id);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) delete(id);
                }
            });
            stored = true;
            return new Image(id, mime);
        } finally {
            try {
                if (!stored) delete(id);
            } finally {
                processing.release();
            }
        }
    }

    private String encode(MultipartFile file, UUID id) {
        try (var stream = file.getInputStream(); var input = ImageIO.createImageInputStream(stream)) {
            if (input == null) throw invalid();
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                String mime = switch (format) {
                    case "jpeg" -> "image/jpeg";
                    case "png" -> "image/png";
                    default -> throw invalid();
                };
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) throw invalid();
                var parameters = reader.getDefaultReadParam();
                // Decode large photos directly at half resolution to bound the in-memory raster.
                if ((long) width * height > MAX_DECODED_PIXELS) parameters.setSourceSubsampling(2, 2, 0, 0);
                save(reader.read(0, parameters), format, id);
                return mime;
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    private void save(BufferedImage image, String format, UUID id) {
        try {
            Files.createDirectories(root);
            try (var output = new FileImageOutputStream(path(id).toFile())) {
                if (!ImageIO.write(image, format, output)) throw invalid();
            }
            if (Files.size(path(id)) > MAX_BYTES) throw invalid();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось сохранить фото.", e);
        }
    }

    public byte[] read(UUID id) {
        try {
            return Files.readAllBytes(path(id));
        } catch (java.nio.file.NoSuchFileException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Фото недоступно.");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось открыть фото.", e);
        }
    }

    public void deleteAfterCommit(UUID id) {
        if (id == null) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { delete(id); }
        });
    }

    private Path path(UUID id) {
        return root.resolve(id.toString());
    }

    private void delete(UUID id) {
        try {
            Files.deleteIfExists(path(id));
        } catch (IOException e) {
            log.warn("Cannot delete upload {}", id, e);
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Загрузите фото JPEG или PNG до 5 МБ и 4096 × 4096 пикселей.");
    }

    public record Image(UUID id, String contentType) {}
}
