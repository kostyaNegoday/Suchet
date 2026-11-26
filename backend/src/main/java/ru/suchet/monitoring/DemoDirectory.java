package ru.suchet.monitoring;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(20)
class DemoDirectory implements ApplicationRunner {
    static final String EXAMPLE_CODE = "DEMO-SAM-01";
    private static final LocalDate CHECKED = LocalDate.of(2026, 11, 26);
    private static final String SNAPSHOT = "post-directory-2026-11";
    private static final Map<String, String> OLD_ADDRESSES = Map.of(
            "443001", "Самара, ул. Самарская, 162",
            "445001", "Тольятти, ул. Карла Маркса, 47",
            "420001", "Казань, ул. Петербургская, 50",
            "423800", "Набережные Челны, пр. Мира, 23");

    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final boolean enabled;
    private final String password;

    DemoDirectory(JdbcClient db, PasswordEncoder passwords,
                  @Value("${suchet.demo.enabled}") boolean enabled,
                  @Value("${suchet.demo.password}") String password) {
        this.db = db;
        this.passwords = passwords;
        this.enabled = enabled;
        this.password = password;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments arguments) throws Exception {
        if (!enabled) return;
        if (initialize(SNAPSHOT)) {
            importDirectory();
        }
        if (initialize("energy-training-2026-09")) {
            seedTraining();
        }
    }

    private boolean initialize(String name) {
        return db.sql("INSERT INTO demo_dataset (name) VALUES (?) ON CONFLICT DO NOTHING").param(name).update() > 0;
    }

    private void importDirectory() throws java.io.IOException {
        var file = new ClassPathResource("data/" + SNAPSHOT + ".tsv");
        try (var reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            reader.readLine();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                var columns = line.split("\t", -1);
                db.sql("""
                        INSERT INTO branch (code, name, address, region_code, type_code, opening_hours,
                                            directory_source, directory_as_of)
                        VALUES (?, ?, ?, ?, ?, NULLIF(?, ''), ?, ?)
                        ON CONFLICT DO NOTHING
                        """).params(columns[0], columns[1], columns[2], columns[3], columns[4], columns[5], columns[6], CHECKED)
                        .update();
                String legacyAddress = OLD_ADDRESSES.get(columns[0]);
                if (legacyAddress != null) {
                    db.sql("""
                            UPDATE branch SET name = ?, address = ?, type_code = ?, opening_hours = NULLIF(?, ''),
                                              directory_source = ?, directory_as_of = ?
                            WHERE code = ? AND address = ? AND region_code = ? AND directory_source IS NULL
                            """).params(columns[1], columns[2], columns[4], columns[5], columns[6], CHECKED,
                                    columns[0], legacyAddress, columns[3]).update();
                }
            }
        }
        for (String code : new String[]{"420001", "445001"}) {
            db.sql("""
                    UPDATE branch SET name = ?, address = 'Учебный объект; адрес не подтверждён'
                    WHERE code = ? AND address = ? AND directory_source IS NULL
                    """).params("Учебное отделение " + code, code, OLD_ADDRESSES.get(code)).update();
        }
    }

    private void seedTraining() {
        db.sql("""
                INSERT INTO branch (code, name, address, region_code, type_code, area, floors,
                                    opening_hours, responsible_people)
                VALUES (?, 'Учебное отделение · сценарий по воде', 'Учебный объект, Самарская область',
                        'SAM', 'OFFICE', 120, 1, 'Пн–Сб 09:00–18:00', 'Учебный сотрудник')
                """).param(EXAMPLE_CODE).update();
        addUser("staff-scenario", "Учебный сотрудник", "STAFF");
        addUser("maintenance-scenario", "Учебный инженер", "MAINTENANCE");
        long meter = db.sql("""
                INSERT INTO meter (branch_code, resource, unit, serial_number, installed_on)
                VALUES (?, 'WATER', 'M3', 'DEMO-WATER-01', DATE '2026-06-01') RETURNING id
                """).param(EXAMPLE_CODE).query(Long.class).single();
        db.sql("""
                INSERT INTO resource_tariff (branch_code, resource, unit, effective_on, rate, source_kind)
                VALUES (?, 'WATER', 'M3', DATE '2026-06-01', 55, 'DEMO')
                """).param(EXAMPLE_CODE).update();
        String[] dates = {"2026-06-01", "2026-07-01", "2026-08-01", "2026-09-01", "2026-10-01", "2026-10-02"};
        int[] values = {100, 160, 222, 284, 464, 464};
        for (int i = 0; i < dates.length; i++) {
            db.sql("""
                    INSERT INTO meter_reading (meter_id, reading_on, reading_value, author, demo)
                    VALUES (?, ?, ?, 'staff-scenario', true)
                    """).params(meter, LocalDate.parse(dates[i]), BigDecimal.valueOf(values[i])).update();
        }
    }

    private void addUser(String username, String name, String role) {
        db.sql("INSERT INTO app_user (username, display_name, password_hash, role) VALUES (?, ?, ?, ?)")
                .params(username, name, passwords.encode(password), role).update();
        db.sql("INSERT INTO user_branch (username, branch_code) VALUES (?, ?)")
                .params(username, EXAMPLE_CODE).update();
    }
}
