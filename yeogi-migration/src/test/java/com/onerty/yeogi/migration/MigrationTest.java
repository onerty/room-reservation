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
    private static final String V3 = "V3__settlement_event.sql";
    private static final String V4 = "V4__identity_accounts.sql";
    private static final String V5 = "V5__reservation_attribution_cancel_type.sql";
    private static final String V6 = "V6__terms_unique_title_version.sql";
    private static final String V7 = "V7__payment_attempt.sql";
    private static final String V6_GUARD = "terms_has_duplicate_title_version_rows_resolve_before_V6";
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
        assertThat(flyway().migrate().migrationsExecuted).isEqualTo(8);
        assertThat(read("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                + "AND table_name <> 'flyway_schema_history'")).isEqualTo("26");
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE success AND version IN ('1','1.1','2','3','4','5','6','7')"))
                .isEqualTo("8");
    }

    @Test
    void createsSettlementEventTableWithConstraintsAndIndexes() throws SQLException {
        flyway().migrate();
        assertThat(read("SELECT GROUP_CONCAT(CONSTRAINT_NAME ORDER BY CONSTRAINT_NAME) FROM information_schema.TABLE_CONSTRAINTS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_event' AND CONSTRAINT_TYPE = 'CHECK'"))
                .isEqualTo("chk_settlement_event_aggregate_id,chk_settlement_event_aggregate_type,"
                        + "chk_settlement_event_schema_version");
        assertThat(read("SELECT GROUP_CONCAT(DISTINCT CONCAT(INDEX_NAME, ':', NON_UNIQUE) ORDER BY INDEX_NAME) "
                + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_event'"))
                .isEqualTo("idx_settlement_event_aggregate:1,PRIMARY:0,uq_settlement_event_event_id:0");
        assertThat(read("SELECT COLUMN_DEFAULT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'settlement_event' AND COLUMN_NAME = 'schema_version'")).isEqualTo("1");
    }

    @Test
    void settlementEventRejectsInvalidRowsAndKeepsValidOne() throws SQLException {
        flyway().migrate();
        String insert = "INSERT INTO settlement_event (event_id, event_type, aggregate_type, aggregate_id, occurred_at, payload) "
                + "VALUES ('%s', 'PAYMENT_COMPLETED', '%s', %d, '2026-01-01 00:00:00.000000', '{}')";
        execute(url, insert.formatted(UUID.randomUUID(), "PAYMENT", 1));
        assertThatThrownBy(() -> execute(url, insert.formatted(UUID.randomUUID(), "ORDER", 1)))
                .isInstanceOf(SQLException.class).hasMessageContaining("chk_settlement_event_aggregate_type");
        assertThatThrownBy(() -> execute(url, insert.formatted(UUID.randomUUID(), "RESERVATION", 0)))
                .isInstanceOf(SQLException.class).hasMessageContaining("chk_settlement_event_aggregate_id");
        assertThatThrownBy(() -> execute(url, "INSERT INTO settlement_event (event_id, event_type, aggregate_type, "
                + "aggregate_id, occurred_at, payload) VALUES ('" + UUID.randomUUID() + "', 'PAYMENT_COMPLETED', "
                + "'PAYMENT', 1, '2026-01-01 00:00:00', 'not json')"))
                .isInstanceOf(SQLException.class);
        assertThat(read("SELECT COUNT(*) FROM settlement_event")).isEqualTo("1");
        assertThat(read("SELECT schema_version FROM settlement_event")).isEqualTo("1");
    }

    @Test
    void createsIdentityAccountTablesWithCaseSensitiveLoginIds() throws SQLException {
        flyway().migrate();
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(TABLE_NAME, ':', COLLATION_NAME) ORDER BY TABLE_NAME) "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'login_id'"))
                .isEqualTo("admin_user:utf8mb4_bin,host_credential:utf8mb4_bin");
        assertThat(read("SELECT GROUP_CONCAT(DISTINCT CONCAT(TABLE_NAME, '.', INDEX_NAME) ORDER BY TABLE_NAME, INDEX_NAME) "
                + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME IN ('admin_user', 'host_credential') AND NON_UNIQUE = 0 AND INDEX_NAME <> 'PRIMARY'"))
                .isEqualTo("admin_user.uk_admin_user_login_id,host_credential.uk_host_credential_host,"
                        + "host_credential.uk_host_credential_login_id");
        assertThat(read("SELECT CONSTRAINT_NAME FROM information_schema.REFERENTIAL_CONSTRAINTS "
                + "WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'host_credential'"))
                .isEqualTo("fk_host_credential_host");
    }

    @Test
    void identityAccountConstraintsAcceptCaseVariantsAndRejectUnknownHost() throws SQLException {
        flyway().migrate();
        String admin = "INSERT INTO admin_user (login_id, password_hash, created_at) VALUES ('%s', 'h', '2026-01-01 00:00:00')";
        execute(url, admin.formatted("Admin"));
        execute(url, admin.formatted("admin"));
        assertThatThrownBy(() -> execute(url, admin.formatted("admin"))).isInstanceOf(SQLException.class);
        assertThat(read("SELECT COUNT(*) FROM admin_user")).isEqualTo("2");
        execute(url, "INSERT INTO host (host_id) VALUES (5)");
        String host = "INSERT INTO host_credential (host_id, login_id, password_hash, created_at) "
                + "VALUES (%d, '%s', 'h', '2026-01-01 00:00:00')";
        execute(url, host.formatted(5, "host5"));
        assertThatThrownBy(() -> execute(url, host.formatted(999, "nohost")))
                .isInstanceOf(SQLException.class).hasMessageContaining("fk_host_credential_host");
        assertThatThrownBy(() -> execute(url, host.formatted(5, "second"))).isInstanceOf(SQLException.class);
    }

    @Test
    void addsReservationAttributionAndCancelTypeColumns() throws SQLException {
        flyway().migrate();
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(ORDINAL_POSITION, ':', COLUMN_NAME, ':', COLUMN_TYPE, ':', IS_NULLABLE) "
                + "ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'reservation' AND COLUMN_NAME IN ('cancel_type', 'accommodation_id', 'host_id', "
                + "'updated_at', 'version', 'room_type_id')"))
                .isEqualTo("3:updated_at:datetime(6):YES,4:cancel_type:enum('CUSTOMER_CANCEL','UNPAID_EXPIRED'):YES,"
                        + "10:version:bigint:YES,11:accommodation_id:bigint:YES,12:host_id:bigint:YES,"
                        + "13:room_type_id:bigint:YES");
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(CONSTRAINT_NAME, '>', REFERENCED_TABLE_NAME) ORDER BY CONSTRAINT_NAME) "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'reservation' AND CONSTRAINT_NAME LIKE 'fk_reservation_%'"))
                .isEqualTo("fk_reservation_accommodation>accommodation,fk_reservation_host>host");
        assertThat(read("SELECT GROUP_CONCAT(DISTINCT INDEX_NAME ORDER BY INDEX_NAME) FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reservation' AND INDEX_NAME LIKE 'fk_reservation_%'"))
                .isEqualTo("fk_reservation_accommodation,fk_reservation_host");
    }

    @Test
    void reservationSnapshotRejectsUnknownAccommodationAndHost() throws SQLException {
        flyway().migrate();
        assertThatThrownBy(() -> execute(url, "INSERT INTO reservation (guest_count, total_price, accommodation_id) VALUES (1, 1, 999)"))
                .isInstanceOf(SQLException.class).hasMessageContaining("fk_reservation_accommodation");
        assertThatThrownBy(() -> execute(url, "INSERT INTO reservation (guest_count, total_price, host_id) VALUES (1, 1, 999)"))
                .isInstanceOf(SQLException.class).hasMessageContaining("fk_reservation_host");
        assertThatThrownBy(() -> execute(url, "INSERT INTO reservation (guest_count, total_price, cancel_type) VALUES (1, 1, 'OTHER')"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void existingReservationsKeepEmptySnapshotAndCancelType() throws Exception {
        existingSchema();
        execute(url, "INSERT INTO reservation (id, guest_count, total_price, status) VALUES (41, 2, 100000, 'CANCELED')");
        flyway().migrate();
        assertThat(read("SELECT CONCAT_WS('|', status, IFNULL(cancel_type, '-'), IFNULL(accommodation_id, '-'), "
                + "IFNULL(host_id, '-'), total_price) FROM reservation WHERE id = 41")).isEqualTo("CANCELED|-|-|-|100000");
    }

    @Test
    void addsUniqueTitleVersionConstraintToTerms() throws SQLException {
        flyway().migrate();
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(INDEX_NAME, ':', NON_UNIQUE, ':', SEQ_IN_INDEX, ':', COLUMN_NAME) "
                + "ORDER BY SEQ_IN_INDEX) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'terms' AND INDEX_NAME = 'uk_terms_title_version'"))
                .isEqualTo("uk_terms_title_version:0:1:title,uk_terms_title_version:0:2:version");
        assertThat(read("SELECT CONSTRAINT_TYPE FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'terms' AND CONSTRAINT_NAME = 'uk_terms_title_version'")).isEqualTo("UNIQUE");
        assertThat(read("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'v6_terms_duplicate_guard'")).isEqualTo("0"); // 검사 표는 임시 표라 남지 않음
    }

    @Test
    void termsRejectSameTitleAndVersionButAllowOtherVersionsAndNulls() throws SQLException {
        flyway().migrate();
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'PRIVACY_POLICY', 1)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'PRIVACY_POLICY', 2)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'MARKETING_CONSENT', 1)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, NULL, NULL)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, NULL, NULL)");
        assertThatThrownBy(() -> execute(url, "INSERT INTO terms (is_required, title, version) VALUES (0, 'PRIVACY_POLICY', 2)"))
                .isInstanceOf(SQLException.class).hasMessageContaining("uk_terms_title_version");
        assertThat(read("SELECT COUNT(*) FROM terms")).isEqualTo("5");
    }

    @Test
    void existingDuplicateTermsStopV6WithClearMessageAndKeepRows() throws Exception {
        existingSchema();
        execute(url, "INSERT INTO terms (term_id, is_required, title, version, content) VALUES (11, 1, 'PRIVACY_POLICY', 2, 'a')");
        execute(url, "INSERT INTO terms (term_id, is_required, title, version, content) VALUES (12, 1, 'PRIVACY_POLICY', 2, 'b')");
        execute(url, "INSERT INTO terms (term_id, is_required, title, version, content) VALUES (13, 1, NULL, NULL, 'n')");
        execute(url, "INSERT INTO terms (term_id, is_required, title, version, content) VALUES (14, 1, NULL, NULL, 'n')");

        assertThatThrownBy(() -> flyway().migrate()).isInstanceOf(FlywayException.class).hasMessageContaining(V6_GUARD);

        // 자동 삭제 없음, 제약도 생기지 않음, V5까지는 적용됨
        assertThat(read("SELECT GROUP_CONCAT(term_id ORDER BY term_id) FROM terms")).isEqualTo("11,12,13,14");
        assertThat(read("SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = 'terms' AND INDEX_NAME = 'uk_terms_title_version'")).isEqualTo("0");
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '5' AND success")).isEqualTo("1");
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '6' AND success")).isEqualTo("0");

        // MySQL DDL은 트랜잭션으로 되돌릴 수 없어 Flyway가 실패 기록(success=0)을 남깁니다. 검사가 첫 문장이라 바뀐 구조는 없습니다.
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '6' AND NOT success")).isEqualTo("1");
        assertThatThrownBy(() -> flyway().migrate()).isInstanceOf(FlywayException.class); // 실패 기록이 있으면 다시 막힘

        // 사람이 중복을 정리하고(시험에서는 직접 정리) 실패 기록을 repair로 지우면 같은 마이그레이션이 이어서 적용됩니다.
        execute(url, "UPDATE terms SET version = 3 WHERE term_id = 12");
        Flyway retry = flyway();
        retry.repair();
        assertThat(retry.migrate().migrationsExecuted).isEqualTo(2); // V6과 V7
        assertThat(read("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '6' AND success")).isEqualTo("1");
        assertThat(read("SELECT COUNT(*) FROM terms")).isEqualTo("4");
    }

    @Test
    void existingDistinctTermsPassV6() throws Exception {
        existingSchema();
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'PRIVACY_POLICY', 1)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'PRIVACY_POLICY', 2)");
        execute(url, "INSERT INTO terms (is_required, title, version) VALUES (1, 'TERMS_OF_SERVICE', 1)");
        assertThat(flyway().migrate().migrationsExecuted).isEqualTo(7);
        assertThat(read("SELECT COUNT(*) FROM terms")).isEqualTo("3");
    }

    // ---------- V7 (U5, 사람 결정 Q1, NFR7.55) ----------

    private Flyway flywayUpTo(String target) {
        return Flyway.configure().dataSource(url, username, password).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("1").cleanDisabled(true).target(target).load();
    }

    /** V6까지 적용한 뒤 결제 상태별 행과 paid_at NULL 행, 환불 행을 넣습니다. 예약 1~6을 씁니다. */
    private void legacyPayments() throws SQLException {
        flywayUpTo("6").migrate();
        execute(url, "INSERT INTO users (user_id, nickname) VALUES (1, 'u')");
        execute(url, "INSERT INTO accommodation (id, name, location) VALUES (1, 'a', 'seoul')");
        execute(url, "INSERT INTO room_type (id, name, capacity, price_per_night, accommodation_id) VALUES (1, 's', 2, 100, 1)");
        for (int id = 1; id <= 6; id++) {
            execute(url, "INSERT INTO reservation (id, check_in, check_out, guest_count, total_price, status, user_id, room_type_id) "
                    + "VALUES (" + id + ", '2030-01-01', '2030-01-02', 2, 100, 'PENDING', 1, 1)");
        }
        execute(url, "INSERT INTO payment (id, amount, paid_at, status, reservation_id) VALUES "
                + "(11, 1, '2026-01-01 00:00:00', 'FAILED', 1), (12, 100, NULL, 'PENDING', 2), "
                + "(13, 100, '2026-01-02 00:00:00', 'COMPLETED', 3), (14, 100, '2026-01-03 00:00:00', 'CANCELED', 4), "
                + "(15, 2, NULL, 'FAILED', 5)");
        execute(url, "INSERT INTO payment_cancel (id, canceled_at, reason, refund_amount, payment_id) "
                + "VALUES (21, '2026-01-04 00:00:00', 'r', 100, 14)");
    }

    @Test
    void v7CopiesLegacyAttemptsAndDetachesOnlyFailedRows() throws Exception {
        legacyPayments();

        flyway().migrate();

        // (1) payment 행 수 불변 (2) FAILED·PENDING 복사, 원래 값 그대로
        assertThat(read("SELECT COUNT(*) FROM payment")).isEqualTo("5");
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(payment_id, ':', result, ':', legacy_status, ':', requested_amount, ':', "
                + "IFNULL(reservation_id, '-'), ':', IFNULL(DATE_FORMAT(attempted_at, '%Y-%m-%d'), '-')) ORDER BY payment_id) "
                + "FROM payment_attempt")).isEqualTo(
                "11:LEGACY_FAILED:FAILED:1:1:2026-01-01,12:LEGACY_PENDING:PENDING:100:2:-,15:LEGACY_FAILED:FAILED:2:5:-");
        // (4) FAILED만 예약 연결 해제
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(id, ':', IFNULL(reservation_id, '-')) ORDER BY id) FROM payment"))
                .isEqualTo("11:-,12:2,13:3,14:4,15:-");
        // (5) 새 열: created_at·updated_at = paid_at(NULL이면 NULL), 환불 created_at = canceled_at, cancel_type NULL
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(id, ':', IFNULL(DATE_FORMAT(created_at, '%m-%d'), '-'), ':', "
                + "IFNULL(DATE_FORMAT(updated_at, '%m-%d'), '-')) ORDER BY id) FROM payment"))
                .isEqualTo("11:01-01:01-01,12:-:-,13:01-02:01-02,14:01-03:01-03,15:-:-");
        assertThat(read("SELECT CONCAT(DATE_FORMAT(created_at, '%m-%d'), ':', IFNULL(cancel_type, '-')) FROM payment_cancel"))
                .isEqualTo("01-04:-");
        // (8) 연결된 PENDING 1건
        try (Connection connection = connect(url)) {
            assertThat(LegacyPaymentCheck.check(connection)).isEqualTo(1);
        }
    }

    @Test
    void v7CopySectionIsIdempotent() throws Exception {
        legacyPayments();
        flyway().migrate();
        String copy;
        try (var resource = getClass().getResourceAsStream("/db/migration/" + V7)) {
            String sql = new String(resource.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            copy = sql.substring(sql.indexOf("-- legacy-copy:begin") + "-- legacy-copy:begin".length(), sql.indexOf("-- legacy-copy:end"));
        }

        execute(url, copy.replace(";", ""));

        // (3) 다시 실행해도 시도 행이 늘지 않음
        assertThat(read("SELECT COUNT(*) FROM payment_attempt")).isEqualTo("3");
    }

    @Test
    void v7CreatesPaymentAttemptWithNamedKeysAndColumnOrder() throws Exception {
        flyway().migrate();
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(ORDINAL_POSITION, ':', COLUMN_NAME) ORDER BY ORDINAL_POSITION) "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment'"))
                .isEqualTo("1:id,2:amount,3:created_at,4:paid_at,5:status,6:updated_at,7:reservation_id");
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(ORDINAL_POSITION, ':', COLUMN_NAME) ORDER BY ORDINAL_POSITION) "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_cancel'"))
                .isEqualTo("1:id,2:cancel_type,3:canceled_at,4:created_at,5:reason,6:refund_amount,7:payment_id");
        assertThat(read("SELECT GROUP_CONCAT(CONCAT(CONSTRAINT_NAME, '>', REFERENCED_TABLE_NAME) ORDER BY CONSTRAINT_NAME) "
                + "FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_attempt'"))
                .isEqualTo("fk_payment_attempt_payment>payment,fk_payment_attempt_reservation>reservation");
        assertThat(read("SELECT GROUP_CONCAT(DISTINCT INDEX_NAME ORDER BY INDEX_NAME) FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_attempt'"))
                .isEqualTo("fk_payment_attempt_payment,ix_payment_attempt_reservation,PRIMARY"); // 대소문자 무시 정렬
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void migrationRunLogsRemainingPendingPayments(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        legacyPayments();
        String[] args = {"--spring.datasource.url=" + url, "--spring.datasource.username=" + username,
                "--spring.datasource.password=" + password};

        assertThat(MigrationApplication.run(args)).isZero();

        // 콜백이 마이그레이션 실행기에 등록되어, 연결된 PENDING 1건을 WARN으로 남깁니다(Spring Boot가 로그 설정을 다시 하므로 출력으로 확인).
        assertThat(output.getOut()).containsPattern("WARN.*LegacyPaymentCheck.*migration\\.legacy_pending_payments count=1");
    }

    @Test
    void rerunMakesNoChanges() {
        flyway().migrate();
        assertThat(flyway().migrate().migrationsExecuted).isZero();
    }

    @Test
    void baselinesExistingSchemaAndPreservesBusinessData() throws Exception {
        existingSchema();
        assertThat(flyway().migrate().migrationsExecuted).isEqualTo(7);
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
        for (String name : new String[]{V1, V1_1, V2, V3, V4, V5, V6, V7}) {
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
