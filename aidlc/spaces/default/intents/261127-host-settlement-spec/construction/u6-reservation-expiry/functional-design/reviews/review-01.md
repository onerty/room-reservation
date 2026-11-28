## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/rules.md > BR1.2 (대상 조회 상한), BR2.3, BR2.5 | 조회는 "생성 시각·ID 순으로 상한 건수만" 읽는데, 만료하지 않고 건너뛰는 예약(BR2.3의 확정 결제 연결 건, 잠금 대기 초과·예외가 반복되는 건)은 PENDING으로 남아 다음 실행에서도 목록 맨 앞에 옵니다. 이런 건이 상한 개수 이상 쌓이면 뒤의 정상 만료 대상은 읽히지 않아 객실·재고가 영원히 풀리지 않습니다. 상한 값은 Code Generation으로 미뤄져 있어 이 문제가 설계에서 닫혀 있지 않습니다. BR2.3은 같은 WARN을 5분마다 무기한 반복하기도 합니다. | 대상 조회에서 BR2.3 해당 건을 제외하거나(연결 결제가 COMPLETED·CANCELED인 예약은 조회에서 뺌), 상한을 넘는 남은 건을 같은 실행 안에서 이어서 읽는 방식(마지막으로 읽은 생성 시각·ID 뒤에서 계속)으로 정한다. 상한 정도가 아니라 "건너뛴 건이 뒤 대상을 막지 않는다"를 규칙으로 적는다. 같은 예약의 반복 WARN은 실행 기록의 실패·건너뜀 수로 갈음할지도 함께 정한다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/rules.md > BR1.2, BR3.2 및 functional-spec.md > 3.1 1~2단계, 6절 "시간대" | 기존 예약 열 `created_at`은 V1에서 NULL을 허용합니다(`yeogi-migration/.../V1__baseline.sql`). 조회가 `created_at < 기준 시각`뿐이면 `created_at`이 NULL인 이전 PENDING 예약은 영원히 만료되지 않고 재고를 잡습니다(기존 코드는 `updated_at` 기준이라 같은 위험이 있었음). 또 엔티티 시각은 JVM 시간대 `LocalDateTime`이고 Hibernate(`jdbc.time_zone: UTC`)가 저장·바인딩 때 변환하므로, 기준 시각을 UTC `LocalDateTime`으로 만들어 넘기면 JVM이 KST일 때 9시간 어긋납니다. 명세의 "UTC로 비교"는 이 점을 흐립니다. | 기본값으로 "`created_at`이 NULL이면 `updated_at`을 대신 쓴다(둘 다 NULL이면 제외하고 WARN)"를 적거나 제외한다고 근거와 함께 명시한다. 기준 시각은 U5의 `entityTime(now)`처럼 JVM 시간대 `LocalDateTime`으로 바꿔 바인딩하라고 구현 메모에 적고, KST JVM에서 15분 경계를 확인하는 시험을 BR4.1 시험 목록에 넣는다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/entities.md > Reservation.updatedAt, rules.md > BR3.1, BR3.2 | `ReservationExpired.occurredAt`은 Clock에서 한 번 얻은 t이지만, 같은 트랜잭션의 `ReservationStatusChanged`는 `ReservationLifecycle.record`가 `clock.instant()`를 다시 부르고, 예약의 `updated_at`은 JPA 감사 기능이 flush 때 `now()`로 찍습니다(수 밀리초씩 다른 순간 세 개). U9 대사는 `reservation.updated_at`(KST 환산 날짜)과 사건 기록을 날짜별로 비교하므로, 한국 시간 자정 직전에 만료한 건은 날짜가 갈려 가끔 거짓 불일치가 날 수 있습니다. 돈에는 영향이 없고 U9 경고에만 나타납니다. | "세 시각은 같지 않으며 자정 경계에서 하루 어긋날 수 있다"를 알려진 한계로 적고 U9 대사의 허용(경계 ±수 초 또는 다음 실행에서 재대사)을 U9 쪽 확인 항목으로 남긴다. 또는 U6이 만료 한 건의 `updated_at`을 t로 맞출 수 있는지(예: 만료 UPDATE에서 직접 지정) Code Generation 결정으로 기록한다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/functional-spec.md > 3.2 1단계, rules.md > BR2.1 | "배타 잠금 대기 3초"와 "읽는 격리 수준"이 구현 방법 없이 적혀 있습니다. 현재 배치 앱에는 예약 행 잠금 조회가 없고, U5는 `SET SESSION innodb_lock_wait_timeout`을 걸었다 되돌리며 `READ_COMMITTED`를 씁니다. 배치가 기본 격리(REPEATABLE READ)에서 잠금 뒤 결제 상태를 일반 조회로 읽으면 스냅샷 시점에 따라 "다시 확인"이 오래된 값을 볼 여지가 있습니다. 연결 풀 연결에 세션 값이 남는 문제도 같습니다. | 구현 메모에 "U5와 같은 방식: 건별 트랜잭션 `READ_COMMITTED`, 세션 잠금 대기 3초 설정·복구, 예약 행은 `PESSIMISTIC_WRITE`로 읽고 영속성 컨텍스트에 이전에 읽은 엔티티를 재사용하지 않는다(ID만 읽음)"를 한 줄로 적는다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/traceability.json > upstream_ids, coverage | 명세와 규칙이 근거로 쓰는 FR14.4, NFR3, NFR8, ADR-010이 `upstream_ids`·`coverage`에 없고 BR2.3, BR4.1만 `reverse`에 N/A로 있습니다. 또 ADR-010의 "낙관적 잠금 충돌이면 건너뜀"을 예약 행 비관적 잠금으로 대체했는데(U5와 같은 순서라 타당) 그 대체가 어디에도 명시돼 있지 않아, 읽는 사람이 `@Version` 충돌 경로(BR2.5는 실패로 분류)를 ADR과 어긋난 것으로 오해할 수 있습니다. | `upstream_ids`에 FR14.4, NFR8을 추가하고 대상 규칙(BR2.3, BR4.1)을 매핑한다. BR2.1 근거에 "ADR-010의 낙관적 충돌 건너뜀은 비관적 잠금으로 대체되며, `@Version` 충돌은 결제 쪽 비관적 잠금 때문에 사실상 발생하지 않고 발생하면 실패로 재처리한다"를 한 줄 적는다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/functional-design/functional-spec.md > 2절, 3.1 4단계 | 5분마다 새 작업 실행을 만들면 `BATCH_JOB_EXECUTION`·`BATCH_STEP_EXECUTION`이 하루 288건씩 쌓이고 실행 기록(실패 ID `EXIT_MESSAGE`, 기본 약 2,500자)에 실패가 많으면 잘립니다. 또 현재 `CommandLineRunner`를 그대로 두고 스케줄러를 더하면 기동 직후 실행이 두 번 됩니다. FR9.3은 "다음 실행에서 재처리"가 주 수단이라 치명적이지는 않습니다. | 기본값으로 "기동 직후 첫 실행은 스케줄러의 초기 지연 0으로 하고 기존 Runner는 없앤다", "실패 ID는 잘려도 WARN 로그에 전부 남는다", "메타데이터 정리는 이번 범위 밖"을 기록한다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (단계 정의에 검증 도구 없음) | 실행 안 함 | 코드는 읽기로만 확인했습니다. `ReservationLifecycle.expireUnpaid`·`ReservationInventory.release`의 잠금 순서(예약 → 재고 날짜 오름차순 → 객실)가 U5 취소와 같고 결제와 교착 순환이 없음, `PaymentService.doPay`가 예약 행 잠금 뒤 PENDING 확인(409 r0002)·연결 PENDING 결제 확인(409 p0003)을 하므로 Q1 A와 U5 결정이 일관됨, 대사가 `reservation.updated_at`과 `cancel_type = UNPAID_EXPIRED`를 쓰고 `ReservationExpired`는 결제 원천 거래가 없으면 기록만 남기는 것(`handlers.py`)이 명세와 맞음, 기준선 BA1이 `created_at`·`updated_at`을 함께 20분 당겨 새 기준에서도 PASS 가능함을 확인했습니다. |

### Summary

Q1 A(결제·환불 기록을 만들지 않음)와 U5 결정, 계약 C2, U9 처리 규칙은 서로 맞고, 잠금 순서와 경합 처리도 구현 가능한 수준입니다. 설계에서 닫아야 할 항목은 상한 조회가 건너뛴 건에 막히는 문제(Major 1건)이며 나머지 5건은 Minor라 구현 단계 기본값으로 처리해도 되므로 READY로 판정합니다.
