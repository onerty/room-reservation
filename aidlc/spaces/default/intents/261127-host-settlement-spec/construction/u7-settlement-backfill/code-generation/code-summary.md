# 코드 요약: U7 u7-settlement-backfill

## 만든 것

기존 예약을 정산에 넘기는 일회성 작업을 만들었습니다(Bolt B7, 이슈 #11, FR23.2). 설계는 functional-design의 functional-spec·rules·entities, nfr-design, infrastructure-design을 따랐고, 범위는 unit-of-work의 U7, 사건 형식은 contract-summary C2, 근거는 requirements FR23입니다.

- 작업 `SettlementBackfillJob`(yeogi-batch, 기본 꺼짐). 예약마다 초기 반영 사건 `SETTLEMENT_BACKFILLED`를 한 건 기록합니다.
- 결제가 COMPLETED인 대상은 모두 NEEDS_REVIEW(CANCEL_UNCERTAIN)입니다(사람 결정 Q3 A). CONFIRMED는 취소와 환불이 기록된 건뿐입니다.
- 귀속 값은 스냅샷, 없으면 예약 → 객실 유형 → 숙소 → 호스트 연결입니다(Q1 A). 끊기면 MISSING_HOST_LINK입니다.
- 결제 완료 사건이 있는 예약은 건너뜁니다(Q2 A). U9의 대사 대상 수와 운영 시작 전 환불 검사를 맞췄습니다.
- 운영 절차와 조회문: `yeogi-batch/README.md`
- 끝단 간 2단계: 실제 작업 → 수집 → 대사 → 관리자 지정 → 재수집

## 파일

### 새로 만듦

- yeogi-batch `backfill/`: `SettlementBackfillProperties`, `BackfillWindow`, `BackfillTargetQuery`, `BackfillIssue`, `AttributionSource`, `BackfillSource`, `BackfillRestorer`, `BackfillOutcome`, `SettlementBackfilledPayload`, `ReservationBackfill`, `SettlementBackfillTasklet`, `SettlementBackfillJobConfig`, `SettlementBackfillRunner`
- yeogi-batch 시험 `backfill/`: `BackfillFixture`, `BackfillRestorerTest`, `SettlementBackfillFlowTest`, `SettlementBackfillJobTest`, `SettlementBackfillEnabledTest`, `SettlementBackfillConcurrencyTest`, `SettlementBackfillFailureTest`, `SettlementBackfillPerformanceTest`, `SettlementBackfillRunbookTest`, `SettlementBackfillE2eProducerTest`
- `yeogi-batch/README.md`, `settlement-service/tests/backfill_e2e/`

### 바꿈

- `settlement-service/src/settlement/source_ingestion/source.py`(BR6.1), `handlers.py`(BR6.2)
- `settlement-service/tests/db/source_ingestion/test_handlers.py`, `test_reconciliation.py`, `settlement-service/pyproject.toml`(ruff 예외)
- `scripts/e2e/run-e2e.sh`(2단계)
- yeogi-batch `reservation/ReservationExpireTasklet.java`: `failedIds`·`classify`의 공개 범위만 넓힘(같은 형식을 다시 씀)

### 바꾸지 않음

- 스키마(Flyway V8·Alembic 0005 없음), yeogi-common, yeogi-customer, 사람의 파일, 계약·다른 단위 문서

## 주요 구현 결정

- **건별 트랜잭션**: REQUIRES_NEW·READ COMMITTED, U6과 같은 JPQL로 예약 행만 잠급니다(대기 3초). 사건 기록이 유일하고 마지막인 쓰기입니다.
- **작업 FAILED**: Tasklet이 실패 예약 ID를 남기고, 단계 리스너가 `processSkipCount > 0`이면 단계를 FAILED로 바꿉니다. 전제 거부는 예외입니다.
- **실행 순서**: Runner는 `ApplicationReadyEvent`에서 만료 스케줄러보다 먼저 동기로 실행합니다. 두 작업의 실행 생성이 겹치지 않습니다.
- **시각**: T는 `Instant`이고, 시간대 없는 값은 바인딩 실패로 앱이 기동하지 않습니다.

## 요구사항별 테스트와 결과

모두 통과했습니다.

| 요구사항 | 시험 |
|---|---|
| FR23.2, BR1.2, NFR7.82 | `SettlementBackfillFlowTest`: 결제 시각·체크아웃·환불 시각 경계, KST·UTC JVM, V7 이전 결제 제외 |
| BR1.1, NFR7.77, NFR7.80 | `SettlementBackfillJobTest`(전제 거부, 기본 꺼짐, 시간대 없는 T는 기동 실패, Runner), `SettlementBackfillEnabledTest`(켜면 한 번 실행, 거부돼도 앱 유지) |
| BR1.3, NFR7.85 | `SettlementBackfillFlowTest`: 결제 완료 사건이 있으면 건너뜀, 환불 사건만 있으면 기록 |
| BR1.4, NFR3.26, NFR3.28 | `SettlementBackfillConcurrencyTest`(두 실행), `SettlementBackfillJobTest`(재실행), `SettlementBackfillFlowTest`(두 번째 호출) |
| BR2, NFR7.81 | `BackfillRestorerTest`, `SettlementBackfillFlowTest`(연결 끊김 4종, 스냅샷 우선) |
| BR3, BR4.2, NFR7.79, NFR7.89 | `BackfillRestorerTest` 18건: 판정 표 전부, COMPLETED의 모든 조합에서 CONFIRMED 0건, 64비트 합, 본문 필드 |
| NFR3.27 | `SettlementBackfillConcurrencyTest`: 취소 먼저(CONFIRMED), 반영 먼저(NEEDS_REVIEW) |
| NFR3.29, NFR7.90~NFR7.92, BR5 | `SettlementBackfillJobTest`: 페이지 크기 2, 시작·요약 로그와 합계, 실패 한 건과 BATCH_* 기록 |
| NFR7.78, NFR5.8 | 로그 캡처(금액·닉네임·호스트 ID 없음), 예약·결제·환불 행 전후 비교 |
| NFR7.83, NFR7.84 | `SettlementBackfillFailureTest`(기록 전 실패는 빈틈 0, 기록 뒤 롤백은 1), `SettlementBackfillConcurrencyTest`(잠금 실패는 순번 불변) |
| NFR8.23 | `SettlementBackfillPerformanceTest`: 1,000건 5.88초(목표 60초) |
| NFR8.24 | 잠긴 예약 한 건만 3초 뒤 실패, 결제·숙소·객실 유형 행은 NOWAIT로 잡힘 |
| BR6.1, NFR7.87 | `test_reconciliation.py` 1건, 끝단 간 |
| BR6.2, NFR7.86 | `test_handlers.py`: BACKFILL 충돌, EVENT 반영, 누적 초과, 관리자 지정 뒤 보류 환불 3경우 |
| NFR7.88 | 끝단 간 2단계: 생산자 1건, Python 4건. 초기 반영 7건(확인 필요 5, 확정 2), 대사 7=7, 환불 0 지정 90,000원, 전액 지정 0원, T 이후 취소 0원, 정산 제외, 재수집 변화 0 |
| NFR7.93 | `SettlementBackfillRunbookTest` 2건, `test_handlers.py` 조회문 1건 |
| NFR7.76, NFR8.25 | 새 계정·설정 비밀값 없음. 아래 전체 검증 |

## 검증

- `VERIFY_DB_NAME=yeogi_verify_u7 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh`: 종료 코드 0
  - Java 시험 실패 0(yeogi-batch 85건, yeogi-customer 204건, yeogi-common 150건 등. 건너뜀 2건은 끝단 간 생산자이며 끝단 간 단계에서 실행됨)
  - 변경 Java 줄 커버리지 99.6%(236/237), Python 477건 통과, 커버리지 95.79%
  - 끝단 간: 기존 생산자 1·Python 9, 초기 반영 생산자 1·Python 4, 건너뜀·실패 0
- 기준선 키트: 37 PASS, 개선 0건, 회귀 0건

## 설계와 다른 점

- `SettlementBackfillEnabledTest`(1건)를 따로 두었습니다. 켠 상태는 별도 컨텍스트가 필요합니다.
- `test_refund_before_operation_start_is_conflict`는 EVENT 거래를 쓰던 시험이라 정책 변경(Q2 A)에 맞춰 BACKFILL 거래로 바꿨습니다.

## Main에 요청할 문서 반영

- 계약 1.1절 초기 반영 행: 원천 쪽 기준에 "결제 완료 사건이 없는 결제"를 더함
- 계약 1.3절 "중복 차감 방지 기준": T 전 환불 충돌은 초기 반영에서 만들어진 원천 거래(BACKFILL, ADMIN)에만 적용
- U9 rules: 운영 시작 전 환불 규칙과 대사 규칙(초기 반영 원천 수)의 같은 문구

## 알려진 한계

- 취소 여부 확인은 관리자의 시스템 밖 기록에 달려 있고, 잘못 지정한 값을 고치는 수단은 없습니다.
- 초기 반영 대상 대부분을 관리자가 한 건씩 지정해야 합니다(Q3 A를 받아들인 결과).
- 실제 개발·운영 DB에는 실행하지 않았습니다. 운영 시작 시각은 실행 직전에 사람이 정합니다.
