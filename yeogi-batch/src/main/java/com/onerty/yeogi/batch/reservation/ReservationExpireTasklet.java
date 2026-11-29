package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.common.reservation.ExpiryOutcome;
import com.onerty.yeogi.common.reservation.LockFailures;
import com.onerty.yeogi.common.reservation.ReservationExpiry;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.StaleObjectStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 미결제 만료 실행 한 번(U6 functional-spec 3.1). 키셋 페이지를 이어 읽고, 건마다 {@link ReservationExpiry#expireOne}을 부릅니다.
 * 한 건의 예외는 그 건만 실패로 세고 다음 건으로 갑니다(FR9.3). 실행 기록과 요약 로그에 수와 실패 예약 ID를 남깁니다(NFR7.69, NFR7.71).
 */
@Component
public class ReservationExpireTasklet implements Tasklet {

    static final String LOGGER_NAME = "reservation.expire";
    static final int EXIT_MESSAGE_LIMIT = 2000;
    private static final Logger log = LoggerFactory.getLogger(LOGGER_NAME);

    private final ExpiryTargetQuery query;
    private final ReservationExpiry expiry;
    private final ReservationExpiryProperties properties;
    private final Clock clock;

    public ReservationExpireTasklet(ExpiryTargetQuery query, ReservationExpiry expiry, ReservationExpiryProperties properties,
                                    Clock clock) {
        this.query = query;
        this.expiry = expiry;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        long started = System.nanoTime();
        Instant start = clock.instant().truncatedTo(ChronoUnit.MICROS);
        LocalDateTime cutoff = LocalDateTime.ofInstant(start.minus(properties.grace()), ZoneId.systemDefault());
        int targets = 0;
        int expired = 0;
        int skipped = 0;
        List<Long> failed = new ArrayList<>();

        ExpiryTargetQuery.Target after = null;
        while (targets < properties.maxPerRun()) {
            List<ExpiryTargetQuery.Target> page = query.page(cutoff, after,
                    Math.min(properties.pageSize(), properties.maxPerRun() - targets));
            if (page.isEmpty()) {
                break;
            }
            for (ExpiryTargetQuery.Target target : page) {
                targets++;
                contribution.incrementReadCount();
                try {
                    ExpiryOutcome outcome = expiry.expireOne(target.id(), cutoff);
                    if (outcome.result() == ExpiryOutcome.Result.EXPIRED) {
                        expired++;
                        contribution.incrementWriteCount(1);
                        if (outcome.paymentId() != null) {
                            log.info("reservation.expire result=expired reservationId={} legacyPendingPaymentId={}", target.id(),
                                    outcome.paymentId());
                        } else {
                            log.info("reservation.expire result=expired reservationId={}", target.id());
                        }
                    } else {
                        skipped++;
                        contribution.incrementFilterCount(1);
                        if (outcome.result() == ExpiryOutcome.Result.NEEDS_REVIEW) {
                            log.warn("reservation.expire result=needs_review reservationId={} paymentId={}", target.id(),
                                    outcome.paymentId());
                        }
                    }
                } catch (RuntimeException error) {
                    failed.add(target.id());
                    contribution.incrementProcessSkipCount();
                    log.warn("reservation.expire result=failed reservationId={} error={}", target.id(), classify(error));
                }
            }
            after = page.get(page.size() - 1);
        }

        long noCreatedAt = query.withoutTimestamps();
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        log.info("reservation.expire result=run targets={} expired={} skipped={} failed={} noCreatedAt={} elapsedMs={}",
                targets, expired, skipped, failed.size(), noCreatedAt, elapsedMs);
        if (!failed.isEmpty()) {
            contribution.setExitStatus(ExitStatus.COMPLETED.addExitDescription(failedIds(failed)));
        }
        return RepeatStatus.FINISHED;
    }

    /** {@code failedIds=1,2,3 (total=N)}. 길이 제한을 넘으면 앞부분과 전체 수만 남깁니다. */
    public static String failedIds(List<Long> failed) {
        String suffix = " (total=" + failed.size() + ")";
        StringBuilder ids = new StringBuilder("failedIds=");
        for (int i = 0; i < failed.size(); i++) {
            String next = (i == 0 ? "" : ",") + failed.get(i);
            if (ids.length() + next.length() + suffix.length() + 4 > EXIT_MESSAGE_LIMIT) {
                ids.append(",...");
                break;
            }
            ids.append(next);
        }
        return ids.append(suffix).toString();
    }

    /** 오류 분류(로그용). 메시지에는 SQL 값이 섞일 수 있어 클래스 이름만 씁니다(NFR7.61). */
    public static String classify(Throwable error) {
        if (LockFailures.isLockFailure(error)) {
            return "lock_timeout";
        }
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        for (Throwable cause = error; cause != null && seen.put(cause, true) == null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockingFailureException || cause instanceof OptimisticLockException
                    || cause instanceof StaleObjectStateException) {
                return "conflict";
            }
        }
        return error.getClass().getSimpleName();
    }
}
