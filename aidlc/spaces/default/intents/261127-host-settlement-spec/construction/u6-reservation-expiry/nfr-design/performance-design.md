# U6 성능 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

## 1. 처리 비용

- 건별 트랜잭션 하나는 다음 SQL로 이뤄집니다(U4 `release`).
  - 예약 행 잠금 읽기 1번, 결제 조회 1번(OneToOne)
  - 재고 UPDATE(숙박일마다), 객실 UPDATE 1번, 예약 UPDATE 1번
  - 사건 INSERT 2번
  - 잠금 대기 설정·복원 2번
- 2박 기준 약 10문장이고, 로컬에서 건당 수십 ms를 예상합니다. 1,000건이면 60초 안에 끝납니다(NFR8.17).
- 대상 조회는 페이지 200건씩, ID와 정렬 키만 읽습니다. 엔티티와 객실 목록을 미리 읽지 않습니다. 기존 `LEFT JOIN FETCH r.rooms`는 없앱니다.

## 2. 잠금 대기

- 건마다 `innodb_lock_wait_timeout = 3`을 걸고 끝나면 DEFAULT로 되돌립니다(`LockWaitScope`). 잠긴 한 건은 3초 뒤 실패로 세고 다음 건으로 갑니다(NFR8.18).
- 최악의 경우 한 건이 예약 행 1번과 숙박일만큼 재고 행을 기다리므로, 약 3초 × (숙박일 + 1)입니다.

## 3. 측정

- yeogi-batch 시험 `ReservationExpiryPerformanceTest`가 대상 1,000건(각 2박)을 만들고 실행 한 번의 시간을 출력합니다. 실패 조건은 600초입니다.
- 결과는 code-summary에 기록합니다.

## 4. 인덱스

- 대상 조회 조건은 `status`와 `COALESCE(created_at, updated_at)`입니다. 그래서 인덱스를 쓰지 못하고 표 전체를 읽습니다.
- 지금 규모(예약 수천 건 이하)에서는 문제없으므로 인덱스를 더하지 않습니다. 스키마 변경 없음이 entities.md의 결정입니다.
- 실행 시간이 늘면 그때 `(status, created_at)` 인덱스를 V8 이후로 검토합니다(알려진 한계).
