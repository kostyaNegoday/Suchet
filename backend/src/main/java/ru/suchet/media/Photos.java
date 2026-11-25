package ru.suchet.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

import javax.imageio.ImageIO;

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
    private static final Logger log = LoggerFactory.getLogger(Photos.class);
    private final Path root;

    public Photos(@Value("${suchet.upload-directory:./uploads}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }

    public Image store(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid();
        }

        byte[] bytes;
        String mime;
        try (var stream = file.getInputStream(); var input = ImageIO.createImageInputStream(stream)) {
            if (input == null) throw invalid();
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                mime = switch (format) {
                    case "jpeg" -> "image/jpeg";
                    case "png" -> "image/png";
                    default -> throw invalid();
                };
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096) throw invalid();
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(reader.read(0), format, output) || output.size() > MAX_BYTES) throw invalid();
                bytes = output.toByteArray();
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }

        UUID id = UUID.randomUUID();
        try {
            Files.createDirectories(root);
            Files.write(path(id), bytes);
        } catch (IOException e) {
            delete(id);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось сохранить фото.", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) delete(id);
            }
        });
        return new Image(id, mime);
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
