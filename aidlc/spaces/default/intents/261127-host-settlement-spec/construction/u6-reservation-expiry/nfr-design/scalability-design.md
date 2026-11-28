# U6 확장성·동시성 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

## 1. 잠금 순서 (NFR3.19, NFR3.20)

- 건별 트랜잭션은 다음 순서로 잠급니다. 순서는 U5 결제·취소와 같습니다.
  1. 예약 행(JPQL `PESSIMISTIC_WRITE`, 예약 표만, 조인 없음)
  2. 재고 행(날짜 오름차순, U4 `release`)
  3. 객실
- 예약 생성(U4)은 재고 → 객실 순서라 예약 행을 잡지 않습니다. 그래서 순환이 없습니다.
- 두 실행이 같은 예약을 보면 둘째는 첫째의 커밋을 기다린 뒤 CANCELED를 보고 NOT_PENDING으로 건너뜁니다. 사건과 재고 반환은 한 번만 일어납니다.

## 2. 결제와의 경합 시험 (NFR3.20)

- **(a) 만료가 먼저**: 시험 스레드가 `expireOne`을 부르고, 그 안에서 래치로 멈추게 합니다. 이때 `ReservationLifecycle.expireUnpaid`의 스파이를 써서 잠금을 잡은 상태에서 멈추고, 그 사이 결제를 보냅니다. 결제는 기다리고, 만료가 커밋되면 409 r0002를 받습니다.
  - 결제 API는 yeogi-customer에 있습니다. 그래서 이 경우는 batch 시험에서 결제 서비스와 같은 SQL(예약 행 잠금 후 상태 확인)을 하는 시험 트랜잭션으로 흉내 냅니다.
  - 실제 결제 API 쪽 확인은 U5 `PaymentConcurrencyTest`가 이미 합니다(만료 먼저 → 409 r0002).
- **(b) 결제가 먼저**: 시험 트랜잭션이 예약을 RESERVED로 바꾸고(결제 흉내) 커밋한 뒤 `expireOne`을 부릅니다. 결과는 NOT_PENDING이고, 재고는 그대로입니다.
- **결제 진행 중**: 시험 트랜잭션이 예약 행을 잡은 채 `expireOne`을 부릅니다. 3초 뒤 잠금 실패 예외가 나고, 시험은 아무것도 바뀌지 않았음을 확인합니다.

## 3. 키셋 조회 (NFR3.21)

```sql
SELECT id, COALESCE(created_at, updated_at) AS k FROM reservation
WHERE status = 'PENDING' AND COALESCE(created_at, updated_at) < :cutoff
  AND (COALESCE(created_at, updated_at) > :lastK OR (COALESCE(created_at, updated_at) = :lastK AND id > :lastId))
ORDER BY k, id LIMIT :pageSize
```

- 첫 페이지에는 위치 조건이 없습니다. 페이지가 비거나 처리 건수가 `max-per-run`에 닿으면 실행을 멈춥니다.
- 건너뛴 건과 실패한 건도 위치를 앞으로 옮기므로, 뒤 대상이 막히지 않습니다.
- 시험은 `page-size=2`로 두고, 앞에 NEEDS_REVIEW 대상 3건, 뒤에 정상 대상 1건을 둡니다. 한 실행에서 정상 대상이 만료되는지 확인합니다.
- 생성·수정 시각이 모두 NULL인 PENDING 수는 별도 COUNT로 셉니다(`noCreatedAt`).
- 키 `k`는 `LocalDateTime`(JVM 시간대, Hibernate가 UTC로 바꿈)으로 읽고 같은 타입으로 다시 묶습니다. JPQL `COALESCE(r.createdAt, r.updatedAt)`를 씁니다(F-4).
- 시험(F-4)은 다음 세 경우를 확인합니다.
  - 같은 `k`를 가진 예약 세 건이 페이지 경계에 걸린 경우
  - `created_at` NULL 행과 정상 행이 섞인 경우
  - JVM 시간대를 KST와 UTC로 바꾼 경우

## 3.1 추가 시험 (F-5)

- **같은 예약을 두 실행이 동시에 처리**(NFR3.19): 두 스레드가 같은 예약에 `expireOne`을 래치로 동시에 부릅니다. 결과가 EXPIRED 1건과 NOT_PENDING 1건이고, 사건·재고 반환이 1번씩인지 확인합니다.
- **잠금 범위**: 다른 트랜잭션이 회원·숙소·객실 유형·결제 행을 `FOR UPDATE`로 잡은 상태에서 `expireOne`을 부릅니다. 기다리지 않고(2.5초 미만) 만료되는지 확인합니다. 재고·객실 행은 만료가 바꾸는 행이라 잡지 않습니다. 시험의 잠금 질의는 예약 표를 조인하지 않습니다(U5에서 고친 결함).

## 4. 실행 겹침 (NFR3.22)

- 스케줄러는 고정 지연, 스레드 1개입니다. 같은 프로세스에서 다음 실행은 앞 실행이 끝난 뒤 시작합니다. 첫 실행은 기동 러너가 끝난 뒤입니다(logical-components).
- 프로세스가 둘이면 겹칠 수 있지만, 1절의 잠금으로 결과가 같습니다.
- 메모리·Redis 잠금은 쓰지 않습니다.
