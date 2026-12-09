# U7 인프라 명세: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-design/`(performance-design, security-design, scalability-design, reliability-design, observability-design, logical-components, reviews/review-01.md), `functional-design/functional-spec.md`(functional-spec), `inception/domain-design/components.md`(components, SettlementBackfill), `inception/contract-design/contract-summary.md`(contract-summary), `scripts/verify.sh`, `scripts/e2e/run-e2e.sh`

## 1. 저장소

- Flyway V8과 Alembic 0005를 만들지 않습니다. `verify.sh`의 스키마 비교와 이력 기대값은 그대로입니다.
- 배치는 `reservation`, `payment`, `payment_cancel`, `room_type`, `accommodation`, `settlement_event`를 읽고, `settlement_event`와 `BATCH_*`에만 씁니다.

## 2. 배치 설정

| 설정 키 | 기본값 | 뜻 |
|---|---|---|
| `yeogi.batch.settlement-backfill.enabled` | `false` | 켜면 기동 뒤 한 번 실행 |
| `….operation-started-at` | 없음 | T. 시간대 있는 ISO 8601. 정산 서비스 `SETTLEMENT_OPERATION_STARTED_AT`과 같은 값 |
| `….page-size` | `200` | 키셋 한 페이지 |

- 모두 비밀이 아니며 실행 인자로 줍니다. `.env.sample`과 `application.yaml`은 바꾸지 않습니다.
- 실행 전제(하나라도 어긋나면 사건 없이 FAILED): T 있음(MISSING_START), T ≤ 지금(START_IN_FUTURE).
- T의 형식이 틀리거나 시간대가 없으면 설정 바인딩이 실패해 앱이 기동하지 않습니다(조용히 잘못된 T로 실행되지 않음).
- 사람 결정 Q3 A로 실행 전 취소 확인 설정은 두지 않습니다. 취소 여부는 관리자 지정 때 확인합니다.

## 3. 실행 방식

- `java -jar yeogi-batch.jar --yeogi.batch.settlement-backfill.enabled=true --…` 형태로 인스턴스 하나에서만 켭니다. 끝나면 설정 없이 다시 띄웁니다.
- 작업 결과가 FAILED여도 배치 앱은 종료하지 않습니다. Runner가 결과를 ERROR로 남깁니다.
- 단계 실패 처리: 전제 거부는 Tasklet이 예외를 던져 FAILED가 됩니다. 건별 실패는 Tasklet이 정상 종료하고, 단계 리스너 `afterStep`이 `processSkipCount > 0`이면 `setStatus(BatchStatus.FAILED)`와 `ExitStatus.FAILED`(failedIds 설명)를 정합니다.
- 관련 행은 잠긴 트랜잭션 안에서 읽습니다. 결제는 예약 엔티티에서, 환불 기록은 JPQL(`SELECT c FROM PaymentCancel c WHERE c.payment.id = :id`)로, 사건 유무는 `SettlementEventReader.findByAggregate`로 읽습니다. 새 저장소는 만들지 않습니다.
- 잠금 조회는 U6과 같은 JPQL(`SELECT r FROM Reservation r WHERE r.id = :id`, PESSIMISTIC_WRITE)만 씁니다.

## 4. 정산 서비스

- 바뀌는 질의는 원천 스키마 접두사 `{s}.`를 붙입니다(`{s}` 스키마의 `settlement_event`). 새 권한은 없습니다.
