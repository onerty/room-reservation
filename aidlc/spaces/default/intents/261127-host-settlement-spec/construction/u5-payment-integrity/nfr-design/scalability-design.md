# U5 확장성 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

## 1. 직렬화 (NFR3.14, NFR3.15, NFR3.17)

- 결제·취소는 트랜잭션 첫 조회로 예약 행을 `PESSIMISTIC_WRITE`(`SELECT … FOR UPDATE`)로 읽습니다. 같은 예약의 결제·취소 요청은 차례로 처리되고, 나중 요청은 잠근 뒤 상태로 판단합니다.
- 잠금 상태는 DB에만 있습니다. 앱 메모리·Redis 잠금은 쓰지 않습니다.

## 2. 기존 만료 배치와의 경합 (NFR3.16)

- 결제 성공은 U4 `markPaid`로 예약 상태를 바꾸므로 `@Version`이 올라갑니다.
- 결제가 먼저 커밋되면, 오래된 예약을 읽어 둔 배치의 저장은 `ObjectOptimisticLockingFailureException`으로 실패합니다. 배치 트랜잭션(재고 증가 포함)이 되돌아가므로 재고가 두 번 반환되지 않습니다. 배치 쪽 수정은 U6 범위이고, U5는 이 동작을 시험으로 고정합니다.
- 배치가 먼저 커밋되면 결제는 잠근 뒤 CANCELED를 보고 409 r0002입니다.
- 결정적 시험
  - 시험 트랜잭션 A는 배치와 같은 방식으로 예약을 읽고 재고를 더하되, 아직 커밋하지 않습니다.
  - 그사이 결제를 실행해 커밋합니다.
  - A가 저장·커밋하면 충돌이 나야 하고, 그 뒤 재고와 예약 상태를 확인합니다.
  - 반대 순서도 같은 방식으로 확인합니다.
  - A는 잠금 없이 읽으므로 결제를 막지 않습니다.

## 3. 취소의 잠금 순서와 교착 (NFR3.18)

- 잠금 순서는 예약 행 → 재고 행(날짜 오름차순, `ReservationInventory`)입니다.
- 교착(1213)이나 대기 초과(1205)는 `LockFailures`로 판정해 409 l0001이고, 트랜잭션 전체가 되돌아갑니다.
- 시험(NFR 설계 리뷰 1차 Major: InnoDB가 고르는 희생자에 기대지 않음)
  - **결정적 경로(1205)**: 시험 트랜잭션이 재고 행 하나를 `FOR UPDATE`로 잡고 커밋하지 않습니다. 그동안 취소를 보내면 3초대에 409 l0001이고, 결제·환불 기록·예약·재고·객실·사건이 하나도 바뀌지 않습니다. 시험 트랜잭션을 놓은 뒤 같은 취소를 다시 보내면 성공합니다.
  - **교착 경로(1213)**: 시험 트랜잭션이 재고 행 둘을 반대 순서로 잡아 교착을 만듭니다. 어느 쪽이 지든 성립하는 불변식을 확인합니다. 취소가 이기면 환불 기록 1건과 숙박일마다 재고 +1이고, 지면 409 l0001과 변경 0건입니다. 어느 경우든 부분 상태(환불 기록만 있거나 재고만 바뀜)가 없고 500이 없습니다. 이긴 쪽을 시험 결과에 출력합니다.

## 4. 잠금 조회 방법 (NFR 설계 리뷰 1차 Minor)

- `ReservationRepository`에 JPQL 조회 `@Lock(PESSIMISTIC_WRITE) @Query("select r from Reservation r where r.id = :id")`를 둡니다. `findById`·`em.find`는 쓰지 않습니다. 둘 다 EAGER 관계(`user`, `roomType`)를 결합해 그 행까지 잠글 수 있기 때문입니다.
- 시험에서 실행된 SQL(p6spy 또는 Hibernate 로그)이 `reservation` 표에만 `FOR UPDATE`를 거는지 확인합니다.
