package ru.suchet.monitoring;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import ru.suchet.access.AccessService;
import ru.suchet.access.Role.Permission;

@Service
class ActivityImport {
    static final String HEADER = "branch_code;month;visitors;shipments;cargo_kg;heated_area;gas_kwh_per_m3;gas_source";
    private final AccessService access;
    private final JdbcTemplate db;

    ActivityImport(AccessService access, JdbcTemplate db) {
        this.access = access;
        this.db = db;
    }

    @Transactional
    public int upload(String user, String csv) {
        access.requirePermission(user, Permission.COMPARE_BRANCHES);
        if (csv == null || csv.length() > 180_000) throw invalid("Файл должен быть размером до 180 КБ.");
        var lines = csv.replaceFirst("^\\uFEFF", "").lines().toList();
        if (lines.size() < 2 || lines.size() > 1001 || !HEADER.equals(lines.getFirst().strip())) {
            throw invalid("Используйте шаблон CSV. Файл должен содержать от 1 до 1 000 строк данных.");
        }
        var visible = Set.copyOf(access.visibleBranchCodes(user, null));
        var keys = new HashSet<List<Object>>();
        var rows = new java.util.ArrayList<Object[]>();
        for (int i = 1; i < lines.size(); i++) {
            var fields = lines.get(i).split(";", -1);
            try {
                if (fields.length != 8) throw new IllegalArgumentException("Ожидается восемь полей через точку с запятой.");
                String code = fields[0].strip();
                if (!visible.contains(code)) throw new IllegalArgumentException("Отделение недоступно.");
                String period = fields[1].strip();
                if (!period.matches("[0-9]{4}-(0[1-9]|1[0-2])")) throw new IllegalArgumentException("Укажите месяц в формате ГГГГ-ММ.");
                var month = YearMonth.parse(period).atDay(1);
                if (month.getYear() < 1901 || month.getYear() > 9998) throw new IllegalArgumentException("Год вне допустимого диапазона.");
                if (!keys.add(List.of(code, month))) throw new IllegalArgumentException("Отделение и месяц повторяются.");
                var factor = decimal(fields[6], 5, 5, true);
                String source = fields[7].strip();
                if ((factor == null) != source.isEmpty() || source.length() > 200) {
                    throw new IllegalArgumentException("Укажите коэффициент газа вместе с его источником (до 200 символов).");
                }
                rows.add(new Object[]{code, month, counter(fields[2]), counter(fields[3]), decimal(fields[4], 12, 3, false),
                        decimal(fields[5], 10, 2, true), factor, source.isEmpty() ? null : source});
            } catch (IllegalArgumentException error) {
                throw invalid("Строка " + (i + 1) + ". " + error.getMessage());
            }
        }
        db.batchUpdate("""
                INSERT INTO branch_activity (branch_code, month, visitors, shipments, cargo_kg, heated_area,
                                             gas_kwh_per_m3, gas_source)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (branch_code, month) DO UPDATE SET visitors = EXCLUDED.visitors, shipments = EXCLUDED.shipments,
                    cargo_kg = EXCLUDED.cargo_kg, heated_area = EXCLUDED.heated_area,
                    gas_kwh_per_m3 = EXCLUDED.gas_kwh_per_m3, gas_source = EXCLUDED.gas_source, demo = false
                """, rows);
        return rows.size();
    }

    private static Long counter(String raw) {
        var value = raw.strip();
        if (value.isEmpty()) return null;
        if (!value.matches("[0-9]{1,15}")) throw new IllegalArgumentException("Посетители и отправления указываются целыми числами от 0.");
        return Long.valueOf(value);
    }

    private static BigDecimal decimal(String raw, int digits, int scale, boolean positive) {
        var value = raw.strip().replace(',', '.');
        if (value.isEmpty()) return null;
        if (!value.matches("[0-9]{1," + digits + "}(\\.[0-9]{1," + scale + "})?")) {
            throw new IllegalArgumentException("Проверьте точность и диапазон чисел в шаблоне.");
        }
        var number = new BigDecimal(value);
        if (positive && number.signum() == 0) throw new IllegalArgumentException("Площадь и коэффициент газа должны быть больше нуля.");
        return number;
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
