# U5 신뢰성 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

## 1. 트랜잭션 경계 (NFR7.51~NFR7.53)

- `PaymentService.pay`·`cancel`은 `@Transactional(isolation = READ_COMMITTED)`입니다. U4 전이·U2 기록은 `MANDATORY`라 같은 트랜잭션에 들어갑니다.
- 금액 불일치는 예외를 던지지 않고 시도를 저장한 뒤 `PayResult.amountMismatch()`를 돌려줍니다. 트랜잭션이 커밋된 뒤 컨트롤러가 400 r0003 예외를 던집니다.
- 그 밖의 실패(검증 오류, 잠금, 저장 실패)는 예외로 전체 롤백입니다.
- **flush 위치와 오류 바꾸기(NFR 설계 리뷰 1차 Major)**
  - 결제·취소·금액 불일치 경로는 모두 서비스의 `try` 안에서 마지막 쓰기 뒤 `entityManager.flush()`를 부릅니다. 그래서 모든 쓰기(재고·예약 `@Version` 갱신 포함)는 잠금 대기 3초 설정 아래 실행됩니다. 커밋 시점에는 남은 쓰기가 없으므로 커밋 중 충돌이 생기지 않습니다.
  - 같은 `catch`에서 오류를 바꿉니다. `LockFailures.isLockFailure`(1205·1213 등)는 409 l0001이고, 낙관적 잠금 충돌(`ObjectOptimisticLockingFailureException`, `OptimisticLockException`)은 409 l0003입니다. 그다음 `finally`에서 대기 설정을 되돌립니다(U4 `ReservationService`와 같은 순서).
  - 시험: flush 시점의 버전 충돌(시험이 예약 `version`을 먼저 올려 둠)과 잠금 대기 초과가 500이 아니라 409이고 변경이 0건입니다. 금액 불일치 경로도 flush 뒤 커밋되어 시도 1건이 남습니다.
- 실패 주입 시험(`@MockitoSpyBean`, U4와 같은 방식)
  - 결제 쪽: 결제 저장, 시도 저장, 결제 완료 사건 기록에서 실패시킵니다.
  - 취소 쪽: 환불 기록 저장, 재고 반환, 환불 사건 기록에서 실패시킵니다.
  - 각 경우 DB가 요청 전과 같은지 확인합니다.

## 2. 시각 (NFR7.54)

- 요청마다 `Instant now = clock.instant().truncatedTo(MICROS)`를 한 번 얻어 결제·시도·환불 엔티티와 결제 완료·환불 사건에 씁니다. 예약 상태 변경 사건은 U4 `ReservationLifecycle`이 같은 Clock에서 따로 얻으므로 이 규칙의 대상이 아닙니다(U4 기능의 시그니처는 바꾸지 않음). 엔티티의 `LocalDateTime` 열은 UTC로 바꿔 저장합니다(기존 `paidAt` 타입 유지, U1 V1_1 이후 UTC).
- 시험은 고정 `Clock`(KST 자정 직전 등)으로 저장값과 사건 본문 시각을 비교하고, `testKst`(JVM Asia/Seoul)에서도 같은지 확인합니다.

## 3. V7 검증 (NFR7.55)

- 마이그레이션 시험(`yeogi-migration` `MigrationTest`에 추가)
  - V6까지 적용한 격리 스키마에 시험 행을 넣습니다: FAILED, PENDING, COMPLETED, CANCELED, paid_at NULL 행, 환불 행.
  - V7을 적용하고 (1)~(5)를 확인합니다.
  - V7 파일 안의 복사 SQL을 주석 표지(`-- legacy-copy:begin` ~ `-- legacy-copy:end`) 사이에 둡니다. 시험은 그 구간만 읽어 한 번 더 실행하고 (3)을 확인합니다. ALTER·CREATE는 다시 실행하지 않습니다.
  - `MigrationTest`의 기대값(이력 버전 목록, 표 수)에 V7과 `payment_attempt`를 더합니다. `verify.sh` 단계 1의 Flyway 이력 기대값에도 7을 더합니다.
- API 시험(yeogi-customer): V7이 적용된 스키마에서 (6) 재결제 멱등, (7) p0003을 확인합니다.
- (8) WARN: `MigrationTest`의 Flyway는 손으로 만든 것이라 콜백이 없습니다. 그래서 `LegacyPaymentCheck`를 시험 스키마에 직접 실행하고 로그를 캡처합니다. 콜백은 예외를 잡아 로그만 남기고 마이그레이션을 실패시키지 않습니다.

## 4. 정산 흐름 재확인 (NFR7.56)

- U9 끝단 간 단계(`scripts/e2e/run-e2e.sh`)를 넓힙니다. 신호 파일은 지금 것(`phase1.ready`, `ingest1.done`, `phase2.ready`, `producer.pid`)을 그대로 쓰고, 기다림 한도도 그대로입니다(생산자 30초, 전체 60초).
- Spring 생산자(`SettlementE2eProducerTest`)
  - 기존 R1~R3(직접 기록한 가짜 결제)은 바꾸지 않습니다.
  - 새 예약 R4·R5를 같은 숙소·체크아웃으로 만듭니다.
  - 1단계(`phase1.ready` 전): R4·R5를 고객 토큰으로 실제 결제 API(`POST /api/payment`)로 결제합니다.
  - 2단계(`ingest1.done` 뒤, `phase2.ready` 전): R5를 실제 취소 API(`DELETE /api/payment`)로 취소합니다. 기존 늦은 커밋 X와 같은 구간입니다.
  - `fixture.json`에 R4·R5의 예약·결제·환불 ID, 금액, paidAt, canceledAt을 더합니다.
- Python 끝단 간 시험(`test_skeleton.py`)
  - 1차 수집 뒤 확인하고 `ingest1.done`을 쓰기 전에 다음을 합니다.
    - R4·R5의 원천 거래 금액·paidAt이 API 응답과 같은지 확인합니다.
    - U10 `generate_month`로 그 체크아웃 월의 정산서를 만들고 확정합니다. 이 월은 끝난 달이 아니지만, 시험은 대상 월 검사(`check_target_month`, API·명령줄 전용)를 거치지 않고 생성 함수를 직접 부릅니다.
  - 2차 수집 뒤에는 다음을 확인합니다.
    - R5의 원천 환불(refundId = 환불 기록 ID, 금액 = 결제 금액)이 생겼는지 확인합니다.
    - U10 반영 작업을 실행해 그 정산서에 R5의 환불 조정(−지급액)이 붙는지 확인합니다.
  - 기존 6건은 그대로 둡니다. 새로 2건(실제 결제의 원천 거래, 확정 뒤 실제 환불의 조정)을 더하므로 pytest 최소 수 조건(5건 이상)은 그대로 만족합니다.
- U10 생성은 확정 전에 R5의 원천 환불이 없어야 의미가 있습니다. 그래서 확정은 `ingest1.done` 전에, 취소는 그 뒤에 합니다.
- 끝단 간 스키마와 정리는 U9 방식 그대로입니다.
