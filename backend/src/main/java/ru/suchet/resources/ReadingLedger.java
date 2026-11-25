package ru.suchet.resources;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role;
import ru.suchet.media.Photos;

import static ru.suchet.resources.ResourceInput.*;

@Service
class ReadingLedger {
    private final JdbcClient database;
    private final AccessService access;
    private final Meters meters;
    private final Photos photos;

    ReadingLedger(JdbcClient database, AccessService access, Meters meters, Photos photos) {
        this.database = database;
        this.access = access;
        this.meters = meters;
        this.photos = photos;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<Reading> list(String actor, String branch, long meterId) {
        access.requireBranch(actor, branch);
        var meter = meters.find(branch, meterId);
        var rates = meters.rates(branch, meter);
        Map<Long, List<Correction>> corrections = corrections(meterId);
        List<Reading> result = new ArrayList<>();
        ReadingRow previous = null;
        for (var reading : rows(meterId)) {
            result.add(reading.view(quote(previous, reading.readingOn(), reading.readingValue(), rates),
                    corrections.getOrDefault(reading.id(), List.of())));
            previous = reading;
        }
        return List.copyOf(result.reversed());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Quote preview(String actor, String branch, long meterId, LocalDate on, BigDecimal value) {
        access.requireBranch(actor, branch);
        var meter = meters.find(branch, meterId);
        var date = readingDate(meter, on);
        var reading = amount(value, 14, "показание");
        var previous = validateNeighbors(rows(meterId), date, reading, false);
        return quote(previous, date, reading, meters.rates(branch, meter));
    }

    @Transactional
    Reading add(String actor, String branch, long meterId, ReadingInput input, MultipartFile photo) {
        meters.lockBranch(actor, branch, Role.Permission.REPORT_READINGS);
        var meter = meters.find(branch, meterId);
        var date = readingDate(meter, input.readingOn());
        var value = amount(input.value(), 14, "показание");
        var previous = validateNeighbors(rows(meterId), date, value, false);
        var quote = quote(previous, date, value, meters.rates(branch, meter));
        long id = Meters.insertReading(database, meterId, date, value, actor);
        if (photo != null && !photo.isEmpty()) {
            var stored = photos.store(photo);
            database.sql("UPDATE meter_reading SET photo_id = ?, photo_content_type = ? WHERE id = ?")
                    .params(stored.id(), stored.contentType(), id).update();
            return new Reading(id, date, decimal(value), actor, true, quote, List.of());
        }
        return new Reading(id, date, decimal(value), actor, false, quote, List.of());
    }

    @Transactional
    Reading correct(String actor, String branch, long meterId, long readingId, CorrectionInput input) {
        meters.lockBranch(actor, branch, Role.Permission.MANAGE_METERS);
        var meter = meters.find(branch, meterId);
        var all = rows(meterId);
        var original = all.stream().filter(reading -> reading.id() == readingId).findFirst()
                .orElseThrow(() -> Meters.notFound("Показание недоступно."));
        var value = amount(input.value(), 14, "исправленное показание");
        var reason = text(input.reason(), "причина исправления", 500);
        if (value.compareTo(original.readingValue()) == 0) throw invalid("Укажите изменённое значение.");
        var previous = validateNeighbors(all, original.readingOn(), value, true);
        database.sql("""
                INSERT INTO reading_correction (reading_id, previous_value, corrected_value, author, reason)
                VALUES (?, ?, ?, ?, ?)
                """).params(readingId, original.readingValue(), value, actor, reason).update();
        database.sql("UPDATE meter_reading SET reading_value = ? WHERE id = ?").params(value, readingId).update();

        return new Reading(readingId, original.readingOn(), decimal(value), original.author(),
                original.photoId() != null,
                quote(previous, original.readingOn(), value, meters.rates(branch, meter)),
                corrections(meterId).get(readingId));
    }

    @Transactional
    PhotoFile photo(String actor, String branch, long meterId, long readingId) {
        meters.lockBranchForPhoto(actor, branch);
        meters.find(branch, meterId);
        return database.sql("""
                SELECT photo_id, photo_content_type FROM meter_reading
                WHERE meter_id = ? AND id = ? AND photo_id IS NOT NULL
                """).params(meterId, readingId)
                .query((rs, row) -> new PhotoFile(rs.getString(2), photos.read(rs.getObject(1, UUID.class))))
                .optional().orElseThrow(() -> Meters.notFound("Фото недоступно."));
    }

    private List<ReadingRow> rows(long meterId) {
        return database.sql("""
                SELECT id, reading_on, reading_value, author, photo_id
                FROM meter_reading WHERE meter_id = ? ORDER BY reading_on
                """).param(meterId).query(ReadingRow.class).list();
    }

    private Map<Long, List<Correction>> corrections(long meterId) {
        return database.sql("""
                SELECT c.reading_id, c.previous_value, c.corrected_value, c.author, c.reason, c.corrected_at
                FROM reading_correction c JOIN meter_reading r ON r.id = c.reading_id
                WHERE r.meter_id = ? ORDER BY c.id
                """).param(meterId).query(CorrectionRow.class).list().stream()
                .collect(Collectors.groupingBy(CorrectionRow::readingId,
                        Collectors.mapping(CorrectionRow::view, Collectors.toList())));
    }

    private static LocalDate readingDate(Meters.Meter meter, LocalDate value) {
        var date = date(value);
        if (date.isBefore(meter.installedOn()) || (meter.retiredOn() != null && date.isAfter(meter.retiredOn()))) {
            throw invalid("Дата показания вне периода эксплуатации этого прибора.");
        }
        return date;
    }

    private static ReadingRow validateNeighbors(List<ReadingRow> all, LocalDate date, BigDecimal value,
                                                boolean correcting) {
        ReadingRow previous = null;
        for (var row : all) {
            int order = row.readingOn().compareTo(date);
            if (order == 0 && !correcting) throw conflict("Показание этого прибора за указанную дату уже есть.");
            if (order < 0) previous = row;
            if (order > 0) {
                if (value.compareTo(row.readingValue()) > 0) {
                    throw invalid("Показание не может превышать следующее накопительное значение.");
                }
                break;
            }
        }
        if (previous != null && value.compareTo(previous.readingValue()) < 0) {
            throw invalid("Показание меньше предыдущего. Если прибор заменили, зарегистрируйте замену.");
        }
        return previous;
    }

    private static Quote quote(ReadingRow previous, LocalDate date, BigDecimal value,
                               NavigableMap<LocalDate, BigDecimal> rates) {
        if (previous == null) return new Quote(null, null, null, null, ChargeCalculator.Status.NO_PREVIOUS);
        BigDecimal consumption = value.subtract(previous.readingValue());
        var charge = ChargeCalculator.calculate(previous.readingOn(), date, consumption, rates);
        return new Quote(previous.readingOn(), decimal(previous.readingValue()), decimal(consumption),
                charge.cost() == null ? null : charge.cost().toPlainString(), charge.status());
    }

    record ReadingInput(LocalDate readingOn, BigDecimal value) {}
    record CorrectionInput(BigDecimal value, String reason) {}
    record Quote(LocalDate previousOn, String previousValue, String consumption, String cost, ChargeCalculator.Status status) {}
    record Correction(String previousValue, String correctedValue, String author, String reason, OffsetDateTime correctedAt) {}
    record Reading(long id, LocalDate readingOn, String value, String author, boolean hasPhoto,
                   Quote calculation, List<Correction> corrections) {}
    record PhotoFile(String contentType, byte[] bytes) {}

    private record ReadingRow(long id, LocalDate readingOn, BigDecimal readingValue, String author, UUID photoId) {
        Reading view(Quote quote, List<Correction> corrections) {
            return new Reading(id, readingOn, decimal(readingValue), author, photoId != null, quote, corrections);
        }
    }

    private record CorrectionRow(long readingId, BigDecimal previousValue, BigDecimal correctedValue,
                                 String author, String reason, OffsetDateTime correctedAt) {
        Correction view() {
            return new Correction(decimal(previousValue), decimal(correctedValue), author, reason, correctedAt);
        }
    }
}
