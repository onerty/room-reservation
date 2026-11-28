package com.onerty.yeogi.migration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationTest {

    private static final String V1 = "V1__baseline.sql";
    private static final String V1_1 = "V1_1__convert_kst_to_utc.sql";
    private static final String V2 = "V2__spring_batch_metadata.sql";
    private String schema;
    private String url;
    private String username;
    private String password;
    private boolean schemaCreated;

    @BeforeEach
    void createSchema() throws SQLException {
        String databaseUrl = System.getenv("DB_URL");
        String prefix = System.getenv().getOrDefault("VERIFY_DB_NAME", "yeogi_verify");
        var pattern = Pattern.compile("(jdbc:mysql://[^/]+/)([^?]+)(\\?.*)?");
        assertThat(databaseUrl).isNotBlank();
        var matcher = pattern.matcher(databaseUrl);
        assertThat(matcher.matches()).isTrue();
        assertThat(prefix).matches("yeogi_verify(?:_[A-Za-z0-9_]+)?").hasSizeLessThanOrEqualTo(50);
        assertThat(matcher.group(2)).isEqualTo(prefix);
        schema = prefix + "_t" + UUID.randomUUID().toString().substring(0, 8);
        url = matcher.group(1) + schema + (matcher.group(3) == null ? "" : matcher.group(3));
        username = credential("MIGRATION_DB_USERNAME", "DB_USERNAME");
        password = credential("MIGRATION_DB_PASSWORD", "DB_PASSWORD");
        execute(databaseUrl, "CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        schemaCreated = true;
    }

    @AfterEach
    void dropSchema() throws SQLException {
        if (schemaCreated) {
            execute(System.getenv("DB_URL"), "DROP DATABASE IF EXISTS `" + schema + "`");
        }
    }

    @Test
    void createsBusinessTablesAndBatchMetadataOnEmptySchema() throws SQLException {
        assertThat(flyway().migrate().migrationsExecuted).isEqualTo(3);
        assertThat(read("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                + "AND table_name <> 'flyway_schema_history'")).isEqualTo("22");
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE success AND version IN ('1','1.1','2')"))
                .isEqualTo("3");
    }

    @Test
    void rerunMakesNoChanges() {
        flyway().migrate();
        assertThat(flyway().migrate().migrationsExecuted).isZero();
    }

    @Test
    void baselinesExistingSchemaAndPreservesBusinessData() throws Exception {
        existingSchema();
        assertThat(flyway().migrate().migrationsExecuted).isEqualTo(2);
        assertThat(read("SELECT type FROM flyway_schema_history WHERE version='1'")).isEqualTo("BASELINE");
        assertThat(read("SELECT nickname FROM users WHERE user_id=73")).isEqualTo("fixture");
        assertThat(read("SELECT COUNT(*) FROM users")).isEqualTo("1");
    }

    @Test
    void convertsExistingKstOnlyOnce() throws Exception {
        existingSchema();
        flyway().migrate();
        flyway().migrate();
        assertThat(storedTime()).isEqualTo("2026-01-01 00:30:00");
    }

    @Test
    void rollsBackAllUpdatesWhenLastStatementFails(@TempDir Path migrations) throws Exception {
        existingSchema();
        copyMigrations(migrations);
        Path migration = migrations.resolve(V1_1);
        Files.writeString(migration, Files.readString(migration).replace("UPDATE payment_cancel", "UPDATE missing_table"));
        assertThatThrownBy(() -> flyway("filesystem:" + migrations).migrate()).isInstanceOf(FlywayException.class);
        assertThat(storedTime()).isEqualTo("2026-01-01 09:30:00");
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE version='1.1' AND success")).isEqualTo("0");
    }

    @Test
    void preservesExistingBatchSequence() throws Exception {
        existingSchema();
        runSqlResource(V2);
        execute(url, "UPDATE BATCH_JOB_SEQ SET ID=94");
        flyway().migrate();
        assertThat(read("SELECT ID FROM BATCH_JOB_SEQ")).isEqualTo("94");
    }

    @Test
    void rejectsChangedAppliedMigration(@TempDir Path migrations) throws Exception {
        flyway().migrate();
        copyMigrations(migrations);
        Path migration = migrations.resolve(V1_1);
        Files.writeString(migration, Files.readString(migration) + "\n-- changed checksum\n");
        assertThatThrownBy(() -> flyway("filesystem:" + migrations).migrate())
                .isInstanceOf(FlywayException.class).hasMessageContaining("checksum");
    }

    @Test
    void rejectsClean() {
        assertThatThrownBy(() -> flyway().clean()).isInstanceOf(FlywayException.class);
    }

    @Test
    void returnsExitCodesForStartupAndConnectionFailure() {
        String[] args = {"--spring.datasource.url=" + url, "--spring.datasource.username=" + username,
                "--spring.datasource.password=" + password};
        assertThat(MigrationApplication.run(args)).isZero();
        args[0] = "--spring.datasource.url=jdbc:mysql://localhost:1/unreachable?connectTimeout=500";
        assertThat(MigrationApplication.run(args)).isNotZero();
    }

    private static String credential(String preferred, String fallback) {
        return System.getenv().getOrDefault(preferred, System.getenv(fallback));
    }

    private Flyway flyway() {
        return flyway("classpath:db/migration");
    }

    private Flyway flyway(String location) {
        return Flyway.configure().dataSource(url, username, password).locations(location)
                .baselineOnMigrate(true).baselineVersion("1").cleanDisabled(true).load();
    }

    private void existingSchema() throws Exception {
        runSqlResource(V1);
        execute(url, "INSERT INTO users (user_id, nickname, created_at) VALUES (73, 'fixture', '2026-01-01 09:30:00')");
    }

    private String storedTime() throws SQLException {
        return read("SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s') FROM users WHERE user_id=73");
    }

    private void runSqlResource(String name) throws Exception {
        try (var resource = getClass().getResourceAsStream("/db/migration/" + name)) {
            for (String statement : new String(resource.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split(";")) {
                if (!statement.isBlank()) {
                    execute(url, statement);
                }
            }
        }
    }

    private void copyMigrations(Path directory) throws Exception {
        for (String name : new String[]{V1, V1_1, V2}) {
            try (var input = getClass().getResourceAsStream("/db/migration/" + name)) {
                Files.copy(input, directory.resolve(name));
            }
        }
    }

    private Connection connect(String databaseUrl) throws SQLException {
        return DriverManager.getConnection(databaseUrl, username, password);
    }

    private void execute(String databaseUrl, String sql) throws SQLException {
        try (var connection = connect(databaseUrl); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String read(String sql) throws SQLException {
        try (var connection = connect(url); var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
