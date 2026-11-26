package ru.suchet.access;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.persistence.EntityManager;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import ru.suchet.media.Photos;

@Service
class BranchRegistry {
    private static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,29}");
    private final JdbcClient database;
    private final AccessService access;
    private final EntityManager entities;
    private final Photos photos;

    BranchRegistry(JdbcClient database, AccessService access, EntityManager entities, Photos photos) {
        this.database = database;
        this.access = access;
        this.entities = entities;
        this.photos = photos;
    }

    Catalog catalog() {
        return new Catalog(options("SELECT code, name FROM region ORDER BY name"),
                options("SELECT code, name FROM branch_type ORDER BY name"));
    }

    @Transactional
    AccessService.BranchView save(String username, String currentCode, BranchInput input) {
        if (currentCode == null) {
            if (!access.isAdministrator(username)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Добавлять отделения может администратор.");
            }
        } else {
            lockPhoto(currentCode, true);
            access.requireBranchPermission(username, currentCode, Role.Permission.EDIT_BRANCH);
        }

        String code = required(input.code(), "код", 30).toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) throw invalid("Код отделения содержит недопустимые символы.");
        String name = required(input.name(), "название", 160);
        String address = required(input.address(), "адрес", 240);
        String region = required(input.regionCode(), "регион", 30);
        String type = required(input.typeCode(), "тип", 30);
        Catalog choices = catalog();
        if (choices.regions().stream().noneMatch(item -> item.code().equals(region))) {
            throw invalid("Выберите существующий регион.");
        }
        if (choices.types().stream().noneMatch(item -> item.code().equals(type))) {
            throw invalid("Выберите существующий тип отделения.");
        }
        if (currentCode != null && !access.isAdministrator(username)
                && !access.branch(username, currentCode).regionCode().equals(region)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Изменить регион может администратор.");
        }
        BigDecimal area = input.area();
        if (area == null || area.signum() <= 0 || area.compareTo(new BigDecimal("10000000000")) >= 0
                || area.stripTrailingZeros().scale() > 2) {
            throw invalid("Укажите положительную площадь с точностью до сотых.");
        }
        Integer floors = input.floors();
        if (floors == null || floors < 1 || floors > 200) throw invalid("Укажите этажность от 1 до 200.");
        String hours = required(input.openingHours(), "режим работы", 300);
        String responsible = required(input.responsiblePeople(), "ответственные", 500);

        try {
            if (currentCode == null) {
                database.sql("""
                        INSERT INTO branch (code, name, address, region_code, type_code, area, floors,
                                            opening_hours, responsible_people)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """).params(code, name, address, region, type, area, floors, hours, responsible).update();
            } else {
                database.sql("""
                        UPDATE branch SET code = ?, name = ?, address = ?, region_code = ?, type_code = ?,
                                          area = ?, floors = ?, opening_hours = ?, responsible_people = ?,
                                          directory_source = CASE WHEN ROW(code, name, address, region_code, type_code, opening_hours)
                                              IS NOT DISTINCT FROM ROW(?::varchar, ?::varchar, ?::varchar, ?::varchar, ?::varchar, ?::varchar)
                                              THEN directory_source END,
                                          directory_as_of = CASE WHEN ROW(code, name, address, region_code, type_code, opening_hours)
                                              IS NOT DISTINCT FROM ROW(?::varchar, ?::varchar, ?::varchar, ?::varchar, ?::varchar, ?::varchar)
                                              THEN directory_as_of END
                        WHERE code = ?
                        """).params(code, name, address, region, type, area, floors, hours, responsible,
                                code, name, address, region, type, hours, code, name, address, region, type, hours, currentCode)
                        .update();
            }
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Отделение с таким кодом уже существует.", e);
        }
        entities.clear();
        return access.branch(username, code);
    }

    @Transactional
    void replacePhoto(String username, String code, MultipartFile file) {
        PhotoRef previous = lockPhoto(code, true);
        access.requireBranchPermission(username, code, Role.Permission.EDIT_BRANCH);
        var image = photos.store(file);
        database.sql("UPDATE branch SET photo_id = ?, photo_content_type = ? WHERE code = ?")
                .params(image.id(), image.contentType(), code).update();
        photos.deleteAfterCommit(previous.id());
    }

    @Transactional
    PhotoFile photo(String username, String code) {
        PhotoRef photo = lockPhoto(code, false);
        access.requireBranch(username, code);
        if (photo.id() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Фото недоступно.");
        return new PhotoFile(photo.contentType(), photos.read(photo.id()));
    }

    private PhotoRef lockPhoto(String code, boolean write) {
        return database.sql("SELECT photo_id, photo_content_type FROM branch WHERE code = ? "
                        + (write ? "FOR UPDATE" : "FOR SHARE"))
                .param(code).query((rs, row) -> new PhotoRef(rs.getObject(1, UUID.class), rs.getString(2)))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Отделение недоступно."));
    }

    private List<Option> options(String sql) {
        return database.sql(sql).query((rs, row) -> new Option(rs.getString(1), rs.getString(2))).list();
    }

    private static String required(String value, String field, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit) {
            throw invalid("Заполните поле «" + field + "» (до " + limit + " символов).");
        }
        return value.strip();
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    record BranchInput(String code, String name, String address, String regionCode, String typeCode,
                       BigDecimal area, Integer floors, String openingHours, String responsiblePeople) {}
    record Option(String code, String name) {}
    record Catalog(List<Option> regions, List<Option> types) {}
    record PhotoFile(String contentType, byte[] bytes) {}
    private record PhotoRef(UUID id, String contentType) {}
}
