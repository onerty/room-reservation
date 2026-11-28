package com.onerty.yeogi.batch.reservation;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 키셋 대상 조회(U6 BR1.2, NFR3.21, scalability-design 3절). 페이지 크기를 2로 줄여, 건너뛰는 건과 같은 키가 페이지 경계에 걸려도
 * 한 실행에서 뒤 대상까지 만료되는지 봅니다. 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest(properties = "yeogi.batch.reservation-expiry.page-size=2")
class ReservationExpiryKeysetTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job job;

    private ExpiryFixture fx;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        fx.closeLeftovers();
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).detachAppender(logs);
    }

    private void runJob() throws Exception {
        jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime() + RUN.incrementAndGet()).toJobParameters());
    }

    @Test
    void skippedReservationsInFrontDoNotBlockLaterTargets() throws Exception {
        // 아주 오래된(앞에 오는) 확인 필요 건 세 개, 그 뒤 정상 대상 하나
        for (int i = 0; i < 3; i++) {
            long review = fx.pending(LocalDateTime.of(2000, 1, 1, 0, 0).plusSeconds(i));
            fx.payment(review, "COMPLETED");
        }
        long normal = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        runJob();

        assertThat(fx.state(normal)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void sameKeyAcrossPageBoundaryIsNotSkipped() throws Exception {
        LocalDateTime same = ExpiryFixture.utcNowMinusMinutes(25).truncatedTo(ChronoUnit.MICROS);
        long a = fx.pending(same);
        long b = fx.pending(same);
        long c = fx.pending(same);

        runJob();

        for (long id : new long[]{a, b, c}) {
            assertThat(fx.state(id)).as("reservation %d", id).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        }
    }

    @Test
    void missingCreatedAtFallsBackToUpdatedAt() throws Exception {
        long noCreated = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET created_at = NULL WHERE id = ?", noCreated);
        long noCreatedRecent = fx.pending(ExpiryFixture.utcNowMinusMinutes(1));
        jdbc.update("UPDATE reservation SET created_at = NULL WHERE id = ?", noCreatedRecent);

        runJob();

        assertThat(fx.state(noCreated)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.state(noCreatedRecent)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
    }

    @Test
    void reservationWithoutAnyTimestampIsCountedNotExpired() throws Exception {
        long none = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET created_at = NULL, updated_at = NULL WHERE id = ?", none);

        runJob();

        assertThat(fx.state(none)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        Pattern summary = Pattern.compile("reservation\\.expire result=run .* noCreatedAt=(\\d+) .*");
        assertThat(logs.list.stream().map(ILoggingEvent::getFormattedMessage).map(summary::matcher).filter(Matcher::matches)
                .map(m -> Long.parseLong(m.group(1)))).anyMatch(n -> n >= 1);
    }
}
