package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.reservation.ReservationExpireTasklet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 초기 반영 실행 한 번(U7 functional-spec 2.1). 전제를 확인하고 키셋 페이지를 이어 읽으며 건마다 {@link ReservationBackfill}을
 * 부릅니다. 한 건의 예외는 그 건만 실패로 셉니다(BR5.1). 로그에는 예약 ID, 건수, 사유 코드만 남깁니다(NFR7.78).
 */
@Component
public class SettlementBackfillTasklet implements Tasklet {

    static final String LOGGER_NAME = "settlement.backfill";
    private static final Logger log = LoggerFactory.getLogger(LOGGER_NAME);

    private final BackfillTargetQuery query;
    private final ReservationBackfill backfill;
    private final SettlementBackfillProperties properties;
    private final Clock clock;

    public SettlementBackfillTasklet(BackfillTargetQuery query, ReservationBackfill backfill,
                                     SettlementBackfillProperties properties, Clock clock) {
        this.query = query;
        this.backfill = backfill;
        this.properties = properties;
        this.clock = clock;
    }

    /** 실행 전제가 맞지 않아 아무것도 쓰지 않고 멈춤(BR1.1). */
    static final class BackfillRefusedException extends RuntimeException {
        BackfillRefusedException(String reason) {
            super(reason);
        }
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        long started = System.nanoTime();
        BackfillWindow window = window();
        log.info("settlement.backfill result=start operationStartedAt={} operationMonth={}", window.startedAt(), window.month());

        Counts counts = new Counts();
        long after = 0;
        while (true) {
            List<Long> page = query.page(window, after, properties.pageSize());
            if (page.isEmpty()) {
                break;
            }
            for (long reservationId : page) {
                contribution.incrementReadCount();
                counts.read++;
                try {
                    BackfillOutcome outcome = backfill.backfillOne(reservationId, window);
                    if (counts.add(outcome)) {
                        contribution.incrementWriteCount(1);
                    } else {
                        contribution.incrementFilterCount(1);
                    }
                } catch (RuntimeException error) {
                    counts.failed.add(reservationId);
                    contribution.incrementProcessSkipCount();
                    log.warn("settlement.backfill result=failed reservationId={} error={}", reservationId,
                            ReservationExpireTasklet.classify(error));
                }
                after = reservationId;
            }
        }
        log.info("settlement.backfill result=run {} elapsedMs={}", counts, (System.nanoTime() - started) / 1_000_000);
        if (!counts.failed.isEmpty()) {
            contribution.setExitStatus(ExitStatus.FAILED.addExitDescription(ReservationExpireTasklet.failedIds(counts.failed)));
        }
        return RepeatStatus.FINISHED;
    }

    private BackfillWindow window() {
        Instant startedAt = properties.operationStartedAt();
        if (startedAt == null) {
            throw refuse("MISSING_START");
        }
        if (startedAt.isAfter(clock.instant())) {
            throw refuse("START_IN_FUTURE");
        }
        return new BackfillWindow(startedAt);
    }

    private static BackfillRefusedException refuse(String reason) {
        log.error("settlement.backfill result=refused reason={}", reason);
        return new BackfillRefusedException(reason);
    }

    /** 요약 건수(observability-design). read는 나머지 결과의 합이고, 사유별 수는 겹쳐 셉니다. */
    private static final class Counts {
        private int read;
        private int confirmedCanceled;
        private int already;
        private int paymentEvent;
        private int notTarget;
        private final Map<AttributionSource, Integer> confirmed = new EnumMap<>(AttributionSource.class);
        private final Map<AttributionSource, Integer> review = new EnumMap<>(AttributionSource.class);
        private final Map<BackfillIssue, Integer> issues = new EnumMap<>(BackfillIssue.class);
        private final List<Long> failed = new ArrayList<>();

        /** 사건을 기록했으면 true. */
        boolean add(BackfillOutcome outcome) {
            switch (outcome.result()) {
                case ALREADY -> already++;
                case PAYMENT_EVENT -> paymentEvent++;
                case NOT_TARGET -> notTarget++;
                case RECORDED -> {
                    BackfillRestorer.Restored restored = outcome.restored();
                    (restored.confirmed() ? confirmed : review).merge(restored.attributionSource(), 1, Integer::sum);
                    restored.issues().forEach(issue -> issues.merge(issue, 1, Integer::sum));
                    if (restored.confirmed() && Boolean.TRUE.equals(restored.payload().canceled())) {
                        confirmedCanceled++;
                    }
                    return true;
                }
            }
            return false;
        }

        @Override
        public String toString() {
            return "read=" + read
                    + " confirmedSnapshot=" + confirmed.getOrDefault(AttributionSource.SNAPSHOT, 0)
                    + " confirmedRestored=" + confirmed.getOrDefault(AttributionSource.RESTORED, 0)
                    + " confirmedCanceled=" + confirmedCanceled
                    + " reviewSnapshot=" + review.getOrDefault(AttributionSource.SNAPSHOT, 0)
                    + " reviewRestored=" + review.getOrDefault(AttributionSource.RESTORED, 0)
                    + " reviewUnattributed=" + review.getOrDefault(AttributionSource.UNATTRIBUTED, 0)
                    + " missingHostLink=" + issues.getOrDefault(BackfillIssue.MISSING_HOST_LINK, 0)
                    + " statusMismatch=" + issues.getOrDefault(BackfillIssue.STATUS_MISMATCH, 0)
                    + " cancelUncertain=" + issues.getOrDefault(BackfillIssue.CANCEL_UNCERTAIN, 0)
                    + " amountMismatch=" + issues.getOrDefault(BackfillIssue.AMOUNT_MISMATCH, 0)
                    + " already=" + already
                    + " paymentEvent=" + paymentEvent
                    + " notTarget=" + notTarget
                    + " failed=" + failed.size();
        }
    }
}
