package ru.suchet.resources;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role;

import static ru.suchet.resources.ResourceInput.*;

@Service
class Meters {
    private final JdbcClient database;
    private final AccessService access;

    Meters(JdbcClient database, AccessService access) {
        this.database = database;
        this.access = access;
    }

    @Transactional(readOnly = true)
    Inventory inventory(String actor, String branch) {
        access.requireBranch(actor, branch);
        var meters = database.sql("""
                SELECT id, resource, unit, serial_number, installed_on, retired_on, replaces_id
                FROM meter WHERE branch_code = ? ORDER BY retired_on IS NOT NULL, resource, id DESC
                """).param(branch).query(Meter.class).list();
        var tariffs = database.sql("""
                SELECT id, resource, unit, effective_on, rate
                FROM resource_tariff WHERE branch_code = ? ORDER BY resource, unit, effective_on DESC
                """).param(branch).query(TariffRow.class).list().stream().map(TariffRow::view).toList();
        return new Inventory(meters, tariffs);
    }

    @Transactional
    Meter addMeter(String actor, String branch, MeterInput input) {
        lockBranch(actor, branch, Role.Permission.MANAGE_METERS);
        ResourceKind.validate(input.resource(), input.unit());
        return insertMeter(actor, branch, input.resource(), input.unit(),
                text(input.serialNumber(), "номер прибора", 100), date(input.installedOn()), null, input.openingValue());
    }

    @Transactional
    Meter replace(String actor, String branch, long meterId, Replacement input) {
        lockBranch(actor, branch, Role.Permission.MANAGE_METERS);
        Meter old = find(branch, meterId);
        if (old.retiredOn() != null) throw conflict("Этот прибор уже заменён.");
        LocalDate installed = date(input.installedOn());
        var latestReading = database.sql("""
                SELECT reading_on FROM meter_reading WHERE meter_id = ? ORDER BY reading_on DESC LIMIT 1
                """).param(meterId).query(LocalDate.class).optional().orElse(old.installedOn());
        if (installed.isBefore(latestReading)) {
            throw invalid("Дата замены должна быть не раньше установки и последнего показания старого прибора.");
        }
        Meter next = insertMeter(actor, branch, old.resource(), old.unit(), text(input.serialNumber(), "номер прибора", 100),
                installed, old.id(), input.openingValue());
        database.sql("UPDATE meter SET retired_on = ? WHERE id = ?").params(installed, meterId).update();
        return next;
    }

    @Transactional
    Tariff addTariff(String actor, String branch, TariffInput input) {
        lockBranch(actor, branch, Role.Permission.MANAGE_METERS);
        ResourceKind.validate(input.resource(), input.unit());
        var start = date(input.effectiveOn());
        var rate = amount(input.rate(), 12, "тариф");
        try {
            long id = database.sql("""
                    INSERT INTO resource_tariff (branch_code, resource, unit, effective_on, rate)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """).params(branch, input.resource().name(), input.unit().name(), start, rate).query(Long.class).single();
            return new Tariff(id, input.resource(), input.unit(), start, decimal(rate));
        } catch (DuplicateKeyException e) {
            throw conflict("Тариф для этого ресурса и даты уже существует.");
        }
    }

    void lockBranch(String actor, String branch, Role.Permission permission) {
        lockBranchRow(branch, "FOR UPDATE");
        access.requireBranchPermission(actor, branch, permission);
    }

    void lockBranchForPhoto(String actor, String branch) {
        lockBranchRow(branch, "FOR SHARE");
        access.requireBranch(actor, branch);
    }

    private void lockBranchRow(String branch, String lock) {
        database.sql("SELECT code FROM branch WHERE code = ? " + lock)
                .param(branch).query(String.class).optional().orElseThrow(() -> notFound("Отделение недоступно."));
    }

    Meter find(String branch, long id) {
        return database.sql("""
                SELECT id, resource, unit, serial_number, installed_on, retired_on, replaces_id
                FROM meter WHERE branch_code = ? AND id = ?
                """).params(branch, id).query(Meter.class).optional().orElseThrow(() -> notFound("Прибор недоступен."));
    }

    NavigableMap<LocalDate, BigDecimal> rates(String branch, Meter meter) {
        var result = new TreeMap<LocalDate, BigDecimal>();
        database.sql("""
                SELECT effective_on, rate FROM resource_tariff
                WHERE branch_code = ? AND resource = ? AND unit = ?
                """).params(branch, meter.resource().name(), meter.unit().name())
                .query((rs, row) -> new Rate(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2)))
                .list().forEach(rate -> result.put(rate.date(), rate.value()));
        return result;
    }

    private Meter insertMeter(String actor, String branch, ResourceKind resource, ResourceKind.Unit unit,
                              String serial, LocalDate installed, Long replaces, BigDecimal opening) {
        long id;
        try {
            id = database.sql("""
                    INSERT INTO meter (branch_code, resource, unit, serial_number, installed_on, replaces_id)
                    VALUES (:branch, :resource, :unit, :serial, :installed, :replaces) RETURNING id
                    """).param("branch", branch).param("resource", resource.name()).param("unit", unit.name())
                    .param("serial", serial).param("installed", installed).param("replaces", replaces, java.sql.Types.BIGINT)
                    .query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw conflict("Прибор с таким номером уже есть для этого ресурса.");
        }
        if (opening != null) {
            insertReading(database, id, installed, amount(opening, 14, "начальное показание"), actor);
        }
        return new Meter(id, resource, unit, serial, installed, null, replaces);
    }

    static long insertReading(JdbcClient database, long meterId, LocalDate date, BigDecimal value, String actor) {
        return database.sql("""
                INSERT INTO meter_reading (meter_id, reading_on, reading_value, author)
                VALUES (?, ?, ?, ?) RETURNING id
                """).params(meterId, date, value, actor).query(Long.class).single();
    }

    static ResponseStatusException notFound(String reason) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, reason);
    }

    record Meter(long id, ResourceKind resource, ResourceKind.Unit unit, String serialNumber,
                 LocalDate installedOn, LocalDate retiredOn, Long replacesId) {}
    record MeterInput(ResourceKind resource, ResourceKind.Unit unit, String serialNumber, LocalDate installedOn,
                      BigDecimal openingValue) {}
    record Replacement(String serialNumber, LocalDate installedOn, BigDecimal openingValue) {}
    record TariffInput(ResourceKind resource, ResourceKind.Unit unit, LocalDate effectiveOn, BigDecimal rate) {}
    record Tariff(long id, ResourceKind resource, ResourceKind.Unit unit, LocalDate effectiveOn, String rate) {}
    record Inventory(List<Meter> meters, List<Tariff> tariffs) {}
    private record Rate(LocalDate date, BigDecimal value) {}
    private record TariffRow(long id, ResourceKind resource, ResourceKind.Unit unit, LocalDate effectiveOn, BigDecimal rate) {
        Tariff view() { return new Tariff(id, resource, unit, effectiveOn, decimal(rate)); }
    }
}
