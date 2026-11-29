package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.onerty.yeogi.batch.backfill.BackfillFixture.AFTER_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.BEFORE_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.PRICE;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.WINDOW;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 절차(yeogi-batch/README.md)의 기존 서비스 조회문이 실제로 동작하는지 확인합니다(U7 NFR7.93).
 * 정산 스키마 조회문은 정산 서비스 시험이 확인합니다.
 */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT)
class SettlementBackfillRunbookTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private ReservationBackfill backfill;

    private BackfillFixture fx;

    @BeforeEach
    void setUp() {
        fx = BackfillFixture.create(jdbc);
    }

    @AfterEach
    void tearDown() {
        fx.cleanUp();
    }

    private List<Map<String, Object>> query(String name) throws Exception {
        String readme = Files.readString(Path.of("README.md"));
        Matcher block = Pattern.compile("<!-- runbook:" + name + " -->\\s*```sql\\s(.*?);\\s*```", Pattern.DOTALL).matcher(readme);
        assertThat(block.find()).as(name).isTrue();
        try (Connection connection = dataSource.getConnection()) {
            JdbcTemplate single = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            single.execute("SET @started_at = '2020-06-15 00:00:00'");
            return single.queryForList(block.group(1));
        }
    }

    @Test
    void reviewListShowsProposalsAndRefundsAroundTheStart() throws Exception {
        long review = fx.legacy().create();
        long confirmed = fx.canceled(BEFORE_T).create();
        backfill.backfillOne(review, WINDOW);
        backfill.backfillOne(confirmed, WINDOW);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            BackfillFixture.cancelLikeU5(connection, review, AFTER_T);
            connection.commit();
        }

        List<Map<String, Object>> rows = query("review-list").stream()
                .filter(row -> List.of(review, confirmed).contains(((Number) row.get("reservation_id")).longValue())).toList();
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        assertThat(((Number) row.get("reservation_id")).longValue()).isEqualTo(review);
        assertThat(row.get("issues")).isEqualTo("[\"CANCEL_UNCERTAIN\"]");
        assertThat(row.get("proposed_host_id")).isEqualTo(String.valueOf(fx.hostId));
        assertThat(((Number) row.get("refunds_before_start")).intValue()).isZero();
        assertThat(((Number) row.get("refunds_after_start")).intValue()).isEqualTo(PRICE);
    }

    @Test
    void refundsBeforeStartMatchTheBackfilledSum() throws Exception {
        long before = fx.canceled(BEFORE_T).create();
        long after = fx.canceled(AFTER_T).create();
        backfill.backfillOne(before, WINDOW);
        List<Map<String, Object>> rows = query("refunds-before-start");
        assertThat(rows).anySatisfy(row -> {
            assertThat(((Number) row.get("payment_id")).longValue()).isEqualTo(fx.paymentId(before));
            assertThat(String.valueOf(row.get("refunded_before_start"))).isEqualTo(fx.payload(before, "backfilledRefundAmount"));
        });
        assertThat(rows).noneMatch(row -> ((Number) row.get("payment_id")).longValue() == fx.paymentId(after));
    }
}
