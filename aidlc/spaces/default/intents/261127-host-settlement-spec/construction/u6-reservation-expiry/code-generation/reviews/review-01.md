## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | yeogi-batch/src/test/java/com/onerty/yeogi/batch/reservation/ReservationExpireCharacterizationTest.java > keepsRecentPendingAndPaidReservations | 1) 이 시험은 5분 전에 만든 PENDING 예약(`recent`)을 만들고 끝나도 닫지 않습니다. 이 클래스에는 `closeLeftovers` 정리가 없습니다. code-summary.md "코드 리뷰"는 "batch·common 만료 시험이 끝날 때 자기 예약을 닫는다"고 쓰는데, 이 클래스는 그 말에서 빠져 있습니다. 남은 행은 공유 검증 스키마에서 10분 뒤 다음 배치 실행의 만료 대상이 됩니다. 값이 틀려지는 문제는 아니고, 만료 시험이 정리 대상으로 삼은 남은 행 문제가 한 군데 남은 것입니다. | `@AfterEach`에서 `fx.closeLeftovers()`를 부르거나, code-summary.md 문장을 "만료 흐름 시험 중 일부"로 좁혀 씁니다. | New |
| R-02 | Minor | yeogi-batch/src/test/java/com/onerty/yeogi/batch/reservation/ExpiryFixture.java > closeLeftovers | 2) `closeLeftovers`는 `status`만 `CANCELED`로 바꾸고 객실 연결, 재고, `cancel_type`은 그대로 둡니다. 그래서 정리 뒤의 행은 실제 취소 상태가 아닙니다. 지금은 시험 데이터 키(`room_type_id`)가 시험마다 달라 다른 시험을 해치지 않습니다. 다만 이 메서드의 설명 주석에 "상태만 바꾼다"는 말이 없어, 뒤에 이 행을 상태 일관성 점검에 쓰면 오해할 수 있습니다. | 메서드 주석에 "배치 대상에서 빼는 용도이며 객실·재고는 되돌리지 않는다"를 적습니다. | New |
| R-03 | Minor | yeogi-batch/src/test/java/com/onerty/yeogi/batch/reservation/ReservationExpireSchedulerTest.java > @DirtiesContext(AFTER_CLASS) | 3) 앞선 Major(스케줄러가 켜진 컨텍스트가 캐시에 남음)는 해소됐습니다. `@SpringBootTest` 속성(`enabled=true`)이 build.gradle의 시스템 속성(`false`)보다 우선하므로 이 시험만 켜지고, 클래스가 끝나면 컨텍스트와 스케줄러(`@PreDestroy`)가 닫힙니다. 남는 위험은 이 클래스가 도는 동안 같은 스키마의 다른 프로세스 시험 데이터를 만료할 수 있다는 점입니다. 배치 모듈 시험이 순차 실행이라는 가정에 기댑니다. | 필요하면 build.gradle에 `maxParallelForks = 1`을 못 박거나 현 가정을 시험 주석에 적습니다. 지금은 막는 문제가 아닙니다. | New |
| R-04 | Minor | yeogi-common/src/main/java/com/onerty/yeogi/common/reservation/LockWaitScope.java > restore | 4) 복원 실패 때 `evict(connection)`을 트랜잭션이 끝나기 전에 부릅니다. Hikari의 `evictConnection`은 사용 중인 연결을 "반납될 때 닫는" 표시로 처리하므로 현재 건의 커밋·롤백에는 영향이 없다고 봅니다. 그래도 이 경로(복원 실패 뒤에도 커밋은 성공)를 실제로 시험으로 닫은 증거가 보이지 않습니다. 복원 실패는 드문 경로이고 원래 오류를 우선하는 방어 코드입니다. | `LockWaitScopeTest`에 "복원 실패 시 `evictConnection` 호출과 원래 예외 보존"이 있는지 확인하고, 없으면 한 건 추가합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 정적 검토(`git diff origin/feature-try-ai-dlc..HEAD`) | 설계와 어긋나는 점 없음 | `ReservationExpiry`는 건마다 REQUIRES_NEW·READ COMMITTED 트랜잭션을 엽니다. 대기 3초를 `finally`에서 복원하고, 예약 행만 `PESSIMISTIC_WRITE`로 잠근 뒤 PENDING, 기준 시각, 결제 상태 순서로 다시 확인합니다. 결제가 이전 PENDING이면 결제 행과 환불 기록을 건드리지 않습니다. 기준 시각은 JVM 시간대 값이며 Tasklet과 키셋 질의에서도 같은 값을 씁니다. |
| 키셋 페이징·건별 격리 검토 | 이상 없음 | `ExpiryTargetQuery`는 `(COALESCE(createdAt, updatedAt), id)` 다음 위치부터 읽어 건너뛴 건이 뒤 대상을 막지 않습니다. Tasklet은 건마다 `RuntimeException`을 잡아 실패 목록에 넣고 계속 갑니다. 건수는 `maxPerRun`으로 제한합니다. |
| Job 설정·스케줄러 검토 | 이상 없음 | `ResourcelessTransactionManager`는 빈이 아니라 Step에 직접 넘겨 JPA 트랜잭션 관리자 자동 구성을 막지 않습니다. 스케줄러는 `ApplicationReadyEvent` 뒤 단일 스레드, 고정 지연으로 등록하고 실행마다 새 파라미터를 주며 실패 시 한 번 재시도합니다. |
| 시험 증명력 | 대체로 충족 | 만료 흐름·동시성·키셋·실패 주입·성능 시험은 실제 MySQL 상태(상태·객실·재고·cancel_type·사건)를 단정합니다. 스케줄러 시험의 "기동 러너 중 실행 0건" 단정은 의미가 있고, "겹치지 않음"은 구조상 늘 참이라는 점을 코드 요약이 이미 밝힙니다. 전체 검증(verify.sh)은 재실행하지 않았습니다. |

### Summary

승인된 설계와 C2 계약에 맞는 구현으로, 막는 문제는 없습니다. 앞선 Major(스케줄러 컨텍스트 캐시)는 `@DirtiesContext`로 해소됐고, 남은 PENDING 정리는 한 클래스(`ReservationExpireCharacterizationTest`)만 빠졌습니다. 나머지는 Minor 4건입니다.
