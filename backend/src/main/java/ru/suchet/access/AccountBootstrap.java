package ru.suchet.access;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(10)
class AccountBootstrap implements ApplicationRunner {
    private final JdbcClient database;
    private final PasswordEncoder passwordEncoder;
    private final boolean demoEnabled;
    private final String demoPassword;
    private final String adminPassword;

    AccountBootstrap(JdbcClient database, PasswordEncoder passwordEncoder,
                     @Value("${suchet.demo.enabled}") boolean demoEnabled,
                     @Value("${suchet.demo.password}") String demoPassword,
                     @Value("${suchet.admin.password}") String adminPassword) {
        this.database = database;
        this.passwordEncoder = passwordEncoder;
        this.demoEnabled = demoEnabled;
        this.demoPassword = demoPassword;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (demoEnabled) {
            validatePassword(demoPassword, "SUCHET_DEMO_PASSWORD", 4);
            boolean seeded = database.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE username = 'staff')")
                    .query(Boolean.class).single();
            if (!seeded) {
                seedDemo();
            }
        }
        if (adminPassword.isBlank()) {
            if (demoEnabled) {
                insertUser(AccessService.ROOT_ADMIN, "Администратор Энергоучёта", demoPassword, Role.ADMIN, null);
            }
            return;
        }

        validatePassword(adminPassword, "SUCHET_ADMIN_PASSWORD", demoEnabled ? 12 : 16);
        if (!demoEnabled && !demoPassword.isBlank() && adminPassword.equals(demoPassword)) {
            throw new IllegalArgumentException("SUCHET_ADMIN_PASSWORD must be separate from SUCHET_DEMO_PASSWORD");
        }
        synchronizeRootAdmin(adminPassword);
    }

    private void seedDemo() {
        insertRegion("SAM", "Самарская область");
        insertRegion("TAT", "Республика Татарстан");
        insertBranch("443001", "Самара · Центральное", "Самара, ул. Самарская, 162", "SAM");
        insertBranch("445001", "Тольятти · Центральное", "Тольятти, ул. Карла Маркса, 47", "SAM");
        insertBranch("420001", "Казань · Центральное", "Казань, ул. Петербургская, 50", "TAT");
        insertBranch("423800", "Набережные Челны", "Набережные Челны, пр. Мира, 23", "TAT");

        if (insertUser("staff", "Анна Соколова", demoPassword, Role.STAFF, null)) {
            insertAssignment("staff", "443001");
        }
        if (insertUser("manager", "Мария Орлова", demoPassword, Role.BRANCH_MANAGER, null)) {
            insertAssignment("manager", "443001");
        }
        if (insertUser("maintenance", "Илья Волков", demoPassword, Role.MAINTENANCE, null)) {
            insertAssignment("maintenance", "443001");
            insertAssignment("maintenance", "420001");
        }
        insertUser("regional", "Ольга Лебедева", demoPassword, Role.REGIONAL_MANAGER, "SAM");
    }

    private static void validatePassword(String value, String setting, int minimumLength) {
        if (value.length() < minimumLength || value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(setting + " must be at least " + minimumLength
                    + " characters and at most 72 UTF-8 bytes");
        }
    }

    private void insertRegion(String code, String name) {
        database.sql("INSERT INTO region (code, name) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(code, name).update();
    }

    private void insertBranch(String code, String name, String address, String region) {
        database.sql("""
                INSERT INTO branch (code, name, address, region_code, area, floors, opening_hours, responsible_people)
                VALUES (?, ?, ?, ?, 120, 1, 'Пн–Сб 09:00–18:00', 'Руководитель отделения') ON CONFLICT DO NOTHING
                """).params(code, name, address, region).update();
    }

    private boolean insertUser(String username, String name, String password, Role role, String region) {
        return database.sql("""
                INSERT INTO app_user (username, display_name, password_hash, role, region_code)
                VALUES (:username, :name, :hash, :role, :region) ON CONFLICT DO NOTHING
                """)
                .param("username", username)
                .param("name", name)
                .param("hash", passwordEncoder.encode(password))
                .param("role", role.name())
                .param("region", region, java.sql.Types.VARCHAR)
                .update() == 1;
    }

    private void synchronizeRootAdmin(String password) {
        if (insertUser(AccessService.ROOT_ADMIN, "Администратор Энергоучёта", password, Role.ADMIN, null)) return;
        String storedHash = database.sql("SELECT password_hash FROM app_user WHERE username = ?")
                .param(AccessService.ROOT_ADMIN).query(String.class).single();
        if (!passwordEncoder.matches(password, storedHash)) {
            database.sql("UPDATE app_user SET password_hash = ? WHERE username = ?")
                    .params(passwordEncoder.encode(password), AccessService.ROOT_ADMIN).update();
        }
    }

    private void insertAssignment(String username, String branch) {
        database.sql("INSERT INTO user_branch (username, branch_code) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(username, branch).update();
    }
}
