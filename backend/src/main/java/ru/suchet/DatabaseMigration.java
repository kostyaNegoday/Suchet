package ru.suchet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import org.flywaydb.core.Flyway;

final class DatabaseMigration {
    private static final String URL = "jdbc:postgresql://db:5432/suchet";
    private static final String MIGRATOR = "suchet_migration";
    private static final String RUNTIME = "suchet_app";

    private DatabaseMigration() {}

    static void run() {
        String adminPassword = password("POSTGRES_PASSWORD");
        String migrationPassword = password("POSTGRES_MIGRATION_PASSWORD");
        String appPassword = password("POSTGRES_APP_PASSWORD");
        if (adminPassword.equals(migrationPassword) || adminPassword.equals(appPassword)
                || migrationPassword.equals(appPassword)) {
            throw new IllegalStateException("PostgreSQL requires three distinct passwords");
        }

        try {
            try (var connection = DriverManager.getConnection(URL, "suchet", adminPassword)) {
                connection.setAutoCommit(false);
                executeScript(connection, "provision-roles.sql");
                setRolePassword(connection, MIGRATOR, migrationPassword);
                setRolePassword(connection, RUNTIME, appPassword);
                connection.commit();
            }
            Flyway.configure().dataSource(URL, MIGRATOR, migrationPassword).load().migrate();
            try (var connection = DriverManager.getConnection(URL, MIGRATOR, migrationPassword)) {
                connection.setAutoCommit(false);
                executeScript(connection, "grant-runtime.sql");
                if (Boolean.parseBoolean(System.getenv("SUCHET_DEMO_ENABLED"))) {
                    try (var statement = connection.createStatement()) {
                        statement.execute("GRANT TEMPORARY ON DATABASE suchet TO suchet_app");
                    }
                }
                connection.commit();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("PostgreSQL role setup failed (SQLSTATE " + e.getSQLState() + ")");
        }
    }

    private static String password(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " for database setup");
        }
        return value;
    }

    private static void setRolePassword(Connection connection, String role, String password) throws SQLException {
        try (var format = connection.prepareStatement("SELECT format('ALTER ROLE %I PASSWORD %L', ?::text, ?::text)")) {
            format.setString(1, role);
            format.setString(2, password);
            try (var sql = format.executeQuery(); var statement = connection.createStatement()) {
                sql.next();
                statement.execute(sql.getString(1));
            }
        }
    }

    private static void executeScript(Connection connection, String filename) throws SQLException {
        try (var script = DatabaseMigration.class.getResourceAsStream("/db/setup/" + filename);
                var statement = connection.createStatement()) {
            statement.execute(new String(script.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
