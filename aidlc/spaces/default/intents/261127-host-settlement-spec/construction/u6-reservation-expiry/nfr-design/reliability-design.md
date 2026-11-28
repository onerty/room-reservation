# U6 신뢰성 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

## 1. 건별 트랜잭션 (NFR7.63, NFR7.64)

`ReservationExpiry.expireOne`의 순서는 다음과 같습니다.

1. `TransactionTemplate`(REQUIRES_NEW, READ COMMITTED)를 엽니다.
2. 트랜잭션 안의 `try`에서 다음을 합니다.
   1. 잠금 대기 3초를 겁니다.
   2. 예약을 잠가 읽습니다. 없거나 PENDING이 아니면 NOT_PENDING입니다.
   3. `COALESCE(createdAt, updatedAt)`이 기준 시각보다 이르지 않으면 NOT_DUE입니다.
   4. 연결된 결제가 COMPLETED·CANCELED이면 NEEDS_REVIEW입니다.
   5. Clock으로 시각 t를 얻습니다.
   6. `expireUnpaid`를 부릅니다.
   7. `ReservationExpired`를 기록합니다(occurredAt t).
   8. `flush`합니다.
3. `finally`에서 잠금 대기를 되돌립니다.

- 예외는 트랜잭션을 되돌린 뒤 호출자에게 그대로 올라갑니다.
- 태스크릿은 `expireOne`을 건마다 `try/catch(RuntimeException)`로 감쌉니다. 예외가 나면 그 건을 실패로 세고 다음 건으로 갑니다.
- 단계 트랜잭션은 리소스 없는 관리자라 DB 작업을 묶지 않습니다. 그래서 한 건의 실패가 다른 건을 되돌리지 않습니다.
- 실패한 예약은 PENDING 그대로이므로 다음 실행이 다시 읽습니다.
- 실패 주입 시험(`ReservationExpiryFailureInjectionTest`, yeogi-batch)은 `@MockitoSpyBean`을 씁니다. U4·U5와 같이 대역은 트랜잭션 안에서 설정합니다.
  - 실패시키는 곳: `ReservationInventory.release`, 상태 변경 사건 기록, 만료 사건 기록
  - 확인하는 것: 그 건이 만료 전 상태 그대로인지, 세 건 중 가운데만 실패하면 나머지 두 건은 만료되는지, 대역을 풀고 다음 실행에서 남은 건이 만료되는지

## 2. 시각 (NFR7.65)

- s와 t는 `clock.instant()`를 마이크로초로 자른 값입니다.
- 질의 인자 기준 시각은 `LocalDateTime.ofInstant(s − grace, ZoneId.systemDefault())`입니다. 엔티티 값과 같은 JVM 시간대 값이고, Hibernate가 UTC로 바꿉니다(U5 `entityTime`과 같음).
- 경계는 엄격히 이른 것만입니다(`<`). 시험은 고정 Clock(batch 시험 설정의 `@Primary Clock`)으로 정확히 15분 전과 15분 1마이크로초 전을 만들어 확인합니다.
- 이 PC의 시험 JVM은 KST입니다. 또 `BatchTimeZoneTest` 방식으로 시간대를 바꿔 한 번 더 확인합니다.

## 3. 이전 데이터 (NFR7.67, NFR7.68)

- 이전 PENDING 결제가 연결된 예약은 EXPIRED이고, 결과에 결제 ID가 담깁니다. 결제 행과 `payment_cancel`은 바꾸지 않습니다. 시험은 전후 행 수와 값을 비교합니다.
- 만료 뒤 결제가 409 r0002인지는 yeogi-customer 시험(`PaymentFlowTest`에 1건 추가)이 확인합니다. 이 시험은 `expireOne`을 직접 부릅니다. common 구성 요소라 customer 앱에도 있습니다.
- 확정 결제가 연결된 PENDING 예약은 NEEDS_REVIEW이고, 아무것도 바꾸지 않습니다.

## 4. 끝단 간 (NFR7.66)

- `SettlementE2eProducerTest` 1단계에서 R6을 실제 예약 API로 만들고, `created_at`·`updated_at`을 20분 당깁니다. 그다음 `expireOne(R6, now − 15분)`을 불러 EXPIRED를 확인합니다. 결과는 `fixture.json`의 `expiredReservation`에 적습니다.
  - 순번은 R4·R5 결제 뒤, R1 사건 앞입니다. 그래서 기존 순번 단정을 바꾸지 않습니다.
- Python 시험 `test_expiry_becomes_unpaid_expiry_without_source_transaction`(1건 추가, 최소 건수 8 → 9)이 다음을 확인합니다.
  - R6의 `unpaid_expiry` 1건, `source_transaction` 0건
  - 정산서 항목 0건, 격리 사건 0건

## 5. 기준선 (NFR8.20)

- 첫 실행은 `ApplicationReadyEvent` 뒤에 시작하므로 `RoomGenerationJob2`(기동 러너)와 겹치지 않습니다(F-1). 검증 때 기준선 키트 `run-batch.sh`를 세 번 연속 돌려 BA1·BA2가 매번 PASS인지 확인합니다.

- 기준선 키트 `run-batch.sh`는 기동 직후 `ReservationExpireJob]] completed` 로그와 COMPLETED 상태를 봅니다. 스케줄러의 첫 실행이 이것을 만듭니다.
- 대상 예약은 생성·수정 시각을 함께 20분 당기므로 새 기준에서도 만료됩니다.
