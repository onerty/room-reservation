## Review

**Verdict:** NOT-READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/reliability-design.md > 1. 트랜잭션 경계 (커밋 시점의 `@Version` 충돌도 롤백 뒤 409 l0003) 와 performance-design.md > 2. 잠금 대기 | 커밋 시점 충돌을 409로 바꾸는 주체가 없습니다. 기존 `GlobalExceptionHandler`에는 `ObjectOptimisticLockingFailureException`·잠금 실패 처리가 없어(`Exception` → 500) 커밋 때 터진 예외는 500으로 나갑니다. 또 U4 `ReservationService`는 `try`/`finally` 안에서 `entityManager.flush()`를 한 뒤 잠금 대기를 `DEFAULT`로 되돌리는데, U5 설계는 flush 위치를 말하지 않습니다. flush가 `@Transactional` 프록시의 커밋 시점으로 밀리면 (a) 서비스 `catch`의 `LockFailures` 판정(1205·1213 → l0001)을 거치지 않고 (b) 마지막 UPDATE·INSERT가 3초가 아니라 복원된 기본 대기(50초)로 실행됩니다. 금액 불일치 경로는 `PayResult`를 돌려준 뒤 커밋하므로 커밋 실패가 컨트롤러 변환보다 먼저 올라옵니다. | 서비스 안에서 `try` 블록 끝에 `flush()`를 명시해 모든 쓰기가 잠금 대기 3초 안에서 실행되고 실패가 서비스 `catch`로 오게 합니다. 낙관적 잠금 충돌(`ObjectOptimisticLockingFailureException`)은 서비스에서 l0003으로, 잠금 실패는 l0001로 바꾸는 위치(서비스 `catch`)를 문서에 못 박습니다. 시험에 "커밋 시점/flush 시점 충돌이 500이 아니라 409"인 경우를 추가합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/scalability-design.md > 3. 취소의 잠금 순서와 교착 (시험) | 교착 시험이 결정적이지 않습니다. "시험 트랜잭션이 재고 행 둘을 반대 순서로 잡아 교착을 만들고, 진 쪽이 취소이면 409"라고 되어 있는데, InnoDB는 변경량이 적은 트랜잭션을 희생자로 고릅니다. 취소 트랜잭션은 예약 잠금, 환불 INSERT, 결제·예약 UPDATE 등으로 더 무겁고 시험 트랜잭션은 잠금만 잡으므로 희생자는 대개 시험 쪽이고, 그러면 취소가 성공해 "진 쪽이 취소이면"이라는 조건이 거짓이 되어 아무것도 검증하지 못한 채 통과합니다. NFR3.18(교착 시 변경 0건)을 증명하지 못합니다. | 희생자에 의존하지 않게 바꿉니다. (1) 결정적 경로: 시험 트랜잭션이 재고 행 하나를 잡고 커밋하지 않은 상태로 취소를 호출해 3초 뒤 1205 → 409 l0001과 DB 변경 0건을 확인합니다. (2) 교착 경로는 취소가 이기든 지든 성립하는 불변식(진 쪽이 취소면 변경 0건, 이긴 쪽이 취소면 정상 완료 한 번)을 단언하거나, 시험 트랜잭션을 먼저 많은 행을 바꿔 무겁게 만들어 취소가 희생자가 되게 하고 그 전제를 단언으로 확인합니다. | New |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/reliability-design.md > 4. 정산 흐름 재확인 (NFR7.56) | 끝단 간 확장이 기존 하네스에서 어떻게 돌아가는지 정해지지 않았습니다. (a) 현재 `SettlementE2eProducerTest`는 R1~R3의 결제를 직접 기록(`paymentId = 9_000_000 + 예약 ID`)하고 Python이 그 구성을 단언하므로, 실제 결제 API 시나리오는 별도 예약이어야 하고 기존 원천 거래 개수·`min 5건` 검증과 맞춰야 합니다. (b) "확정 뒤 취소가 들어오면 환불 조정"은 Python이 U10 생성·확정을 끝낸 뒤에 Spring이 취소를 호출해야 하는데, 지금 신호는 `phase1.ready`/`ingest1.done`/`phase2.ready`뿐이고 생산자 대기는 30초, `run-e2e.sh`의 생산자 종료 대기는 60초입니다. 세 번째 신호와 대기 시간이 없습니다. (c) 확정 전 취소와 확정 뒤 취소를 같은 예약으로 할지, U10 생성에 필요한 정산 기간·체크아웃일(과거 일자 필요 여부)이 어떻게 맞춰지는지 적혀 있지 않습니다. 이대로는 구현자가 추측해야 하고, 시간 초과로 e2e가 불안정해질 수 있습니다. | 신호 파일(예: `confirm.done`, `phase3.ready`)과 순서, 각 대기 시간(생산자 60초 상한 조정 포함), 사용할 예약·결제 구성(R4 결제만, R5 결제 후 취소 등), 기존 단언·최소 시험 수 변경 목록, U10 생성에 필요한 기간·시각 조건을 명시합니다. 또는 U10 연동 확인은 Python 쪽 시험으로 분리하고 e2e는 "실제 API 사건 → U9 수집"까지로 범위를 줄이고 그 근거를 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/logical-components.md > ReservationRepository 추가 메서드 | 잠금 조회 구현 방식이 없습니다. `Reservation`의 `roomType`·`user`는 `EAGER` `@ManyToOne`이라, `findById`를 `@Lock`으로 덮거나 `EntityManager.find(..., PESSIMISTIC_WRITE)`를 쓰면 조인과 함께 `FOR UPDATE`가 나가 MySQL이 회원·객실 유형 행까지 잠글 수 있습니다. 같은 회원·객실 유형의 다른 예약과 불필요하게 직렬화되고 교착 표면이 늘어납니다. | `@Lock(PESSIMISTIC_WRITE) @Query("select r from Reservation r where r.id = :id")` 형태의 JPQL로 명시하고, 발행 SQL에 조인이 없음을 확인하는 시험이나 코드 리뷰 항목을 둡니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/reliability-design.md > 3. V7 검증 (복사 SQL을 V7 파일에서 그대로 읽어 한 번 더 실행) | V7 파일에는 `ALTER TABLE ... ADD COLUMN`이 있어 파일 전체를 다시 실행하면 실패합니다. "복사 SQL만" 읽어 낼 방법(구분 주석, 문장 분리)이 없어 시험이 깨지기 쉽습니다. 기존 `MigrationTest`는 `migrationsExecuted == 7`, 표 25개, 이력 버전 목록을 고정값으로 단언하므로 V7 추가로 깨지는데 갱신 계획도 없습니다. | V7 안의 복사 INSERT에 표식 주석을 달아 시험이 그 문장만 추출한다고 적거나, 같은 SQL을 시험 쪽 상수로 두고 파일과 동일함을 비교합니다. 고정값(8건, 표 26개, 버전 7 추가) 갱신을 구현 항목에 넣습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/logical-components.md > LegacyPaymentCheck | `afterMigrate` 콜백은 `yeogi-migration`이 Spring Boot의 Flyway 자동 구성을 쓰므로 `Callback` 빈으로 등록하면 동작하고 가능합니다. 다만 (a) `MigrationTest.flyway()`는 직접 만든 Flyway라 콜백이 빠져 있어 "직접 실행" 방식이 필요하고, (b) 콜백이 예외를 던지면 마이그레이션 전체가 실패(종료 코드 1)합니다. 로그용 점검이 배포를 막으면 안 됩니다. | 콜백 안에서 예외를 잡아 ERROR 로그만 남기고 마이그레이션은 성공으로 두며, `MigrationApplication.run` 경유 시험으로 콜백이 실제 등록됐는지 한 번 확인한다고 적습니다. | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/reliability-design.md > 2. 시각 | "요청마다 `now`를 한 번 얻어 엔티티와 사건에 쓴다"고 했지만 U4 `ReservationLifecycle.markPaid`·`cancelByCustomer`는 `now`를 받지 않고 내부에서 `clock.instant()`를 다시 부릅니다. 예약 상태 변경 사건의 `occurredAt`은 `paidAt`과 다른 시각이 됩니다. 고정 `Clock` 시험에서는 가려져 운영에서만 어긋납니다. 예약 `updatedAt`은 Auditing이 JVM 기준 `LocalDateTime.now()`로 채운다는 점도 UTC 시험 범위 밖입니다. | `now` 일치 대상을 U5가 직접 만드는 결제 사건·`Payment`·`PaymentCancel` 시각으로 한정한다고 명시하거나, 예약 사건 시각까지 맞춰야 하면 U4 쪽 시그니처 변경을 별도 항목으로 올립니다. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-design/traceability.json > coverage NFR8.3, NFR8.4, NFR7.11, NFR7.17, NFR8.8 | U4의 요구사항 ID 다섯 개를 `upstream_ids`에 넣고 `N/A`로만 표시했습니다. 이 단계의 상위 입력(U5 nfr-requirements 추적)은 `NFR8`뿐이라 상위 ID 목록이 부풀고, 실제로는 NFR8.13·NFR3.16~18이 이들을 구현하는 근거입니다. | U4 ID는 `upstream_ids`에서 빼고 해당 NFR 행의 target 설명에 "U4 방식과 동일"로 적거나, 남기려면 어느 U5 항목이 같은 방식을 적용하는지 target에 연결합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 검증 도구 | 실행하지 않음 | 이 단계 정의가 지정한 검증 도구가 지시문에 없었습니다. 대신 기존 코드(`PaymentService`, `ReservationService`, `ReservationLifecycle`, `ReservationInventory`, `GlobalExceptionHandler`, `JwtAuthenticationFilter`, `SecurityConfig`, `MigrationApplication`, `MigrationTest`, `run-e2e.sh`, `SettlementE2eProducerTest`, `test_skeleton.py`)를 직접 읽어 교차 확인했습니다. 추적 파일의 NFR ID가 요구사항 파일과 맞는 것도 확인했습니다. |

### 확인했고 문제가 없는 항목

- 금액 불일치 "저장 뒤 `PayResult` 반환, 커밋 뒤 컨트롤러가 400 r0003": 컨트롤러는 `@Transactional`이 아니므로 서비스 커밋 뒤에 예외를 던지는 방식은 Spring 의미상 성립합니다. 컨트롤러가 이 변환을 하는 한 시도 행은 남습니다. 단 위 첫 번째 Major의 커밋 실패 경로가 선행 조건입니다.
- 비관적 잠금 + `@Version`: 잠금을 쥔 채 읽으므로 결제·취소끼리는 `@Version` 충돌이 날 수 없고, 잠금 없이 읽는 만료 배치만 충돌합니다. 결제 대 만료 시험(트랜잭션 A가 읽고 재고를 더한 뒤 미커밋, 결제 커밋, A 저장 시 충돌, 반대 순서)은 결제가 재고 행을 건드리지 않으므로 결정적입니다.
- 잠금 대기 3초 설정·복원은 U4와 같은 `SET SESSION` + Hikari 연결 폐기 방식이라 실행 가능합니다(복원 값은 U4가 `DEFAULT`이므로 "원래 값"을 `DEFAULT`로 맞추면 됩니다).
- 인증 변경(`isProtectedPath`에 `/api/payment`, 메서드별 `authenticated()`)은 #63의 예약 경로 패턴과 같고, 토큰이 잘못되면 인증이 비어 진입점이 401을 돌려주는 현재 동작과 맞습니다.

### Summary

핵심 문제는 세 가지입니다. 커밋 시점 낙관적 잠금·잠금 실패를 409로 바꾸는 위치와 flush 위치가 정해지지 않아 현 `GlobalExceptionHandler`에서는 500이 될 수 있고, 교착 시험이 InnoDB 희생자 선택에 의존해 NFR3.18을 증명하지 못하며, 끝단 간 확장이 기존 하네스의 신호·대기·고정 시나리오와 어떻게 맞물리는지 비어 있습니다. 나머지(금액 불일치 커밋 뒤 400, 비관적 잠금과 `@Version` 조합, 결제 대 만료 시험, 인증 필터, afterMigrate 콜백)는 기존 코드와 맞아 구현 가능하며, Major 세 건을 고치면 READY로 볼 수 있습니다.
