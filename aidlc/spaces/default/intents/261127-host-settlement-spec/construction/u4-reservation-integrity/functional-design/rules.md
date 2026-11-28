# U4 비즈니스 규칙: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR3.2, FR4.1, FR5.1, FR8.1, FR8.2, NFR8)
> - `inception/domain-design/decisions.md`(ADR-006, ADR-010, ADR-013, ADR-015)
> - `inception/contract-design/contract-summary.md`(C2 ReservationStatusChanged, C3)
> - `inception/units-generation/unit-of-work.md`(U4, U5·U6 경계)
> - 이슈 #5(시각 기준)
>
> 프로젝트 원칙(project.md Corrections)에 따라 바꾸기 쉬운 세부 사항은 질문 없이 기본값으로 정하고, 근거를 `rationale`에 남겼습니다. 대기 시간 같은 값은 NFR 단계, 클래스 배치는 Code Generation에서 정합니다.

```yaml
rules:
  # ---------- BR1: 예약 시점 귀속 스냅샷 (FR5.1) ----------
  - id: BR1.1
    statement: 예약을 만들 때 객실 유형의 숙소 ID와 그 숙소의 현재 호스트 ID를 예약에 저장하고, 이후 바꾸지 않습니다.
    category: constraint
    applies_to: 예약 생성 (POST /api/reservation)
    trigger: 예약 생성
    logic: accommodationId = roomType.accommodation.id, hostId = accommodation.host.hostId. 이후 어떤 상태 전이도 두 값을 바꾸지 않습니다.
    violation: 해당 없음
    source: FR5.1
    rationale: 숙소의 호스트가 바뀌어도 기존 예약은 예약 시점 호스트의 정산에 남아야 합니다(FR5.1 Given/Then).
  - id: BR1.2
    statement: 숙소가 없거나 숙소에 호스트가 없는 객실 유형은 예약할 수 없습니다.
    category: validation
    applies_to: 예약 생성
    trigger: 예약 생성
    logic: IF roomType.accommodation이 없거나 accommodation.host가 없으면 THEN 예약을 거부합니다. 재고·객실은 바뀌지 않습니다.
    violation: "409, 새 오류 코드 r0006(\"숙소의 호스트 정보가 없어 예약할 수 없습니다\"), 공통 오류 형식"
    source: FR5.1
    rationale: >
      사람 확인(2026-11-29, 메시지 7b032e02): 예약 거부를 선택했습니다.
      비교한 대안은 "예약은 허용하고 hostId를 비워 둠"입니다. 이 경우 결제 완료 사건(C2 Attribution, hostId 필수)이 계약을 어겨
      정산 수집(U9)에서 격리되고, 관리자가 따로 처리해야 합니다. 그래서 거절했습니다.
      앱의 숙소 등록 API는 호스트 없이 숙소를 만들지 않으므로(없는 호스트는 HO2 4xx), 이런 숙소는 DB에 직접 넣은 데이터에서만 생깁니다.
      정상 흐름과 기준선 키트에는 영향이 없습니다.
  - id: BR1.3
    statement: U4 이전에 만들어진 예약의 스냅샷은 비워 둡니다.
    category: policy
    applies_to: 마이그레이션
    trigger: 마이그레이션 적용
    logic: 열을 추가할 때 기존 행의 값을 채우지 않습니다.
    violation: 해당 없음
    source: FR5.1
    rationale: 기존 예약의 귀속은 초기 반영(U7)이 "확인 필요" 표시와 함께 판단합니다(ADR-013). 현재 숙소 소유자로 채우면 확인되지 않은 귀속을 사실처럼 저장하게 됩니다.

  # ---------- BR2: 취소 유형 (FR3.1) ----------
  - id: BR2.1
    statement: 예약이 CANCELED로 바뀔 때 취소 유형을 함께 정합니다. 결제 후 고객 취소는 CUSTOMER_CANCEL, 미결제 만료는 UNPAID_EXPIRED입니다.
    category: constraint
    applies_to: 취소 상태 전이(BR4.1)
    trigger: RESERVED→CANCELED, PENDING→CANCELED
    logic: 취소 유형은 상태 전이 원인에서 정해지고, CANCELED가 아닌 예약에는 없습니다. 한 번 정하면 바꾸지 않습니다.
    violation: 허용되지 않은 전이는 BR4.1에 따라 거부
    source: FR3.1
    rationale: 정산 대상 선정(FR14)이 미결제 만료를 저장된 데이터만으로 제외할 수 있게 합니다.
  - id: BR2.2
    statement: U4 이전에 CANCELED가 된 예약의 취소 유형은 비워 둡니다.
    category: policy
    applies_to: 마이그레이션
    trigger: 마이그레이션 적용
    logic: 기존 행의 cancelType을 채우지 않습니다.
    violation: 해당 없음
    source: FR3.1
    rationale: 기존 취소가 만료인지 고객 취소인지는 데이터로 확정할 수 없습니다. 초기 반영(U7)이 CANCEL_UNCERTAIN으로 표시합니다(C2 SettlementBackfilled).

  # ---------- BR3: 숙박 완료 판단 (FR3.2) ----------
  - id: BR3.1
    statement: 결제 완료(RESERVED) 예약이고 체크아웃 날짜가 KST 오늘보다 앞이면 숙박 완료입니다.
    category: calculation
    applies_to: 숙박 완료 판단 기능
    trigger: 판단 요청
    logic: IF status = RESERVED AND checkOut < 오늘(KST, 주입한 Clock 기준) THEN 숙박 완료. 그 밖에는 숙박 완료가 아닙니다.
    violation: 해당 없음
    source: FR3.2
    rationale: >
      ADR-006은 상태값이 아닌 규칙으로 판단하고, 날짜는 KST로 봅니다. 체크아웃 당일은 아직 퇴실 전일 수 있어 다음 날 0시(KST)부터 완료로 봅니다.
      이 판단은 저장하지 않고 사건도 만들지 않습니다(ADR-006 결과).

  # ---------- BR4: 상태 전이와 상태 변경 사건 (FR4.1) ----------
  - id: BR4.1
    statement: 예약 상태는 정해진 전이만 허용합니다.
    category: constraint
    applies_to: 예약 상태 전이 기능
    trigger: 상태 전이 요청
    logic: >
      허용: (없음)→PENDING [CREATED], PENDING→RESERVED [PAID], RESERVED→CANCELED [CUSTOMER_CANCEL], PENDING→CANCELED [UNPAID_EXPIRED].
      IF 현재 상태가 허용 전이의 출발 상태가 아니면 THEN 거부하고 아무것도 바꾸지 않습니다.
    violation: "예외. 호출한 쪽 트랜잭션이 롤백됩니다"
    source: FR4.1
    rationale: 사건의 cause 열거(C2)와 같은 네 가지 원인입니다. 같은 예약의 재취소나 만료 뒤 결제 같은 잘못된 전이를 한 곳에서 막습니다.
  - id: BR4.2
    statement: 상태가 바뀔 때마다 같은 트랜잭션에서 ReservationStatusChanged 사건을 한 건 기록합니다.
    category: policy
    applies_to: 모든 상태 전이(예약 생성 포함)
    trigger: BR4.1의 허용 전이
    logic: >
      U2 기록 기능으로 eventType=RESERVATION_STATUS_CHANGED, 집합체 RESERVATION·예약 ID, occurredAt=Clock 현재 시각(UTC),
      본문 {reservationId, previousStatus(생성은 null), newStatus, cause}를 기록합니다. 상태 저장과 사건 기록 중 하나가 실패하면 둘 다 남지 않습니다.
    violation: 기록 실패는 예외 그대로 전파(전이도 롤백)
    source: FR4.1
    rationale: 계약 C2·C3입니다. 아웃박스는 호출한 쪽 트랜잭션에 참여합니다(U2 BR1.1).
  - id: BR4.3
    statement: 취소 전이는 같은 트랜잭션에서 배정된 객실을 해제하고, 숙박일마다 재고를 1씩 돌려줍니다.
    category: constraint
    applies_to: RESERVED→CANCELED, PENDING→CANCELED
    trigger: 취소 전이
    logic: >
      예약의 객실마다 status=AVAILABLE, reservation을 비웁니다. 숙박일마다 재고를 +1 합니다.
      재고 행은 BR5.1과 같은 순서(날짜 오름차순)로 잠근 뒤 바꿉니다.
    violation: 재고 행이 없으면 예외(롤백)
    source: FR8.2, FR3.1
    rationale: 재고 반환과 상태 전이가 따로 저장되면 재고가 사라지거나 두 번 돌아옵니다(ADR-010 "재고 이중 복구 없음"). 생성과 같은 잠금 순서로 교착을 피합니다.
  - id: BR4.4
    statement: 각 전이를 언제 부를지는 해당 흐름의 단위가 정합니다. U4는 생성 전이를 직접 쓰고, 나머지 전이 기능을 제공합니다.
    category: policy
    applies_to: 단위 경계
    trigger: 해당 없음
    logic: >
      CREATED는 U4 예약 생성. PAID와 CUSTOMER_CANCEL은 U5 결제·취소 흐름, UNPAID_EXPIRED는 U6 만료 배치가 부릅니다.
      PaymentCompleted·PaymentRefunded·ReservationExpired 사건은 그 단위가 따로 기록합니다.
      U4는 기존 결제·취소·만료 코드를 바꾸지 않습니다.
    violation: 해당 없음
    source: FR4.1, FR3.1
    rationale: unit-of-work 경계입니다("취소 시 예약 상태 전이와 재고 복구는 U4의 기능을 호출", "상태 전이와 재고 복구는 U4의 기능을 씀").

  # ---------- BR5: 동시 예약 잠금과 재고 (FR8, 이 단계 결정) ----------
  - id: BR5.1
    statement: 예약 생성은 DB 트랜잭션 하나이고, 먼저 그 객실 유형의 숙박일 재고 행을 날짜 오름차순으로 배타 잠금합니다.
    category: constraint
    applies_to: 예약 생성
    trigger: 예약 생성
    logic: >
      숙박일 [checkIn, checkOut)의 재고 행을 날짜 오름차순으로 배타 잠금으로 읽습니다.
      IF 한 날짜라도 재고 행이 없거나 stock < 1이면 THEN 기존처럼 "해당 날짜에 대한 재고가 없습니다"(404, r0002)로 거부합니다. 아무것도 바뀌지 않습니다.
    violation: "404 r0002(기존 응답 유지)"
    source: FR8.1, FR8.2
    rationale: >
      같은 날짜의 같은 객실 유형을 예약하는 요청은 이 잠금에서 차례로 처리됩니다. 날짜가 겹치지 않으면 동시에 처리됩니다.
      예약 생성과 U4 전이 기능은 모두 날짜 오름차순으로 잠그므로, 이 둘 사이에는 교착이 생기지 않습니다.
      다만 U5·U6이 전이 기능으로 바꾸기 전까지 도는 기존 코드는 잠금 순서가 보장되지 않습니다.
      기존 만료 배치는 예약 최대 100건을 한 트랜잭션에서 차례로 처리하고, 기존 결제 취소는 잠금 없이 읽은 재고를 저장합니다.
      그래서 예약 생성과 InnoDB 교착이 날 수 있습니다. 교착에서 진 쪽은 BR5.4에 따라 409로 끝나고 롤백되므로, 데이터는 어긋나지 않습니다.
  - id: BR5.2
    statement: 재고 잠금을 잡은 뒤 숙박일마다 그 날짜의 AVAILABLE 객실 중 ID가 가장 작은 것을 배정합니다.
    category: constraint
    applies_to: 예약 생성
    trigger: BR5.1 통과 후
    logic: >
      IF 그 날짜에 AVAILABLE이고 예약이 없는 객실이 없으면 THEN BR5.1과 같은 응답으로 거부하고 트랜잭션 전체를 롤백합니다.
      재고와 객실 수가 어긋난 데이터에서도 객실 없는 예약을 만들지 않습니다.
    violation: "404 r0002, 롤백"
    source: FR8.1
    rationale: 기존 RS3(객실 없는 예약 2건)을 막습니다. 객실 선택은 기존처럼 결정적입니다.
  - id: BR5.3
    statement: 재고 차감과 객실 배정은 조건부로만 바꿉니다. 재고는 0 미만이 되지 않고, 객실은 두 예약에 배정되지 않습니다.
    category: constraint
    applies_to: 예약 생성
    trigger: BR5.2 이후 저장
    logic: >
      재고는 stock ≥ 1일 때만 1을 뺍니다. 객실은 AVAILABLE이고 예약이 비어 있을 때만 RESERVED와 이 예약으로 바꿉니다.
      조건이 맞지 않아 바뀐 행이 없으면 BR5.1과 같은 응답으로 거부하고 롤백합니다.
    violation: "404 r0002, 롤백"
    source: FR8.1, FR8.2
    rationale: >
      BR5.1 잠금이 정상 경로를 막고, 조건부 갱신은 잠금을 거치지 않는 다른 쓰기(아직 U5·U6으로 바뀌기 전의 기존 결제 취소·만료 코드)가 있어도 음수와 이중 배정을 남기지 않는 두 번째 방어선입니다.
      DB 검사 제약(stock ≥ 0)은 두지 않습니다. 기존 데이터에 음수 재고가 있으면 마이그레이션이 실패하고, 그 보정은 사람이 정할 일이기 때문입니다.
  - id: BR5.4
    statement: 잠금을 정해진 시간 안에 얻지 못하거나 교착에서 지면 기존 잠금 실패 응답(409, l0001)으로 거부합니다. 자동 재시도는 하지 않습니다.
    category: policy
    applies_to: 예약 생성
    trigger: 재고·객실 행 잠금 대기 초과, InnoDB 교착 판정
    logic: >
      IF DB가 잠금 대기 초과(MySQL 1205)나 교착(MySQL 1213)을 알리면 THEN 409 l0001로 응답하고 롤백합니다.
      Spring이 두 오류를 비관적 잠금 실패 예외로 바꾸므로, 그 예외 한 종류를 변환합니다.
      대기 한도는 MySQL 세션 변수 innodb_lock_wait_timeout으로 겁니다. MySQL은 질의별 대기 시간 힌트를 지원하지 않습니다.
      한도 값과 거는 위치(예약 생성 트랜잭션 또는 customer 연결 전체)는 NFR 단계에서 정합니다.
    violation: "409 l0001"
    source: FR8.1
    rationale: 기존 API의 잠금 실패 응답을 그대로 씁니다. 고객이 다시 시도할 수 있습니다. 교착 패자가 500이 되지 않게 합니다.
  - id: BR5.5
    statement: 예약 생성은 Redis 분산 잠금을 쓰지 않고, DB 트랜잭션과 행 잠금을 잠금 범위로 씁니다.
    category: policy
    applies_to: 예약 생성
    trigger: 해당 없음
    logic: 객실별 Redis 잠금을 제거하고 BR5.1~BR5.3으로 대신합니다.
    violation: 해당 없음
    source: FR8.1, FR8.2
    rationale: >
      기존 결함의 원인은 잠금 범위입니다. 잠금은 객실 행 하나만 감쌌고, 트랜잭션 없이 잠금 밖에서 읽은 객체를 바꿨습니다.
      그래서 재고 차감이 유실되고(RS2), 매진 뒤에도 예약이 생겼습니다(RS3).
      DB 행 잠금은 재고·객실·예약·사건을 같은 커밋으로 묶고, 잠금이 커밋 전에 풀릴 수 없습니다.
      Redis 잠금은 임대 시간이 지나면 트랜잭션 중에 풀릴 수 있습니다. 대안 비교는 functional-spec.md 4절에 있습니다.
```

## 규칙 요약

| ID | 규칙 | 유형 | 근거 |
|---|---|---|---|
| BR1.1 | 예약 시점 숙소·호스트 스냅샷, 이후 불변 | constraint | FR5.1 |
| BR1.2 | 숙소·호스트 없는 객실 유형 예약 거부 | validation | FR5.1 |
| BR1.3 | 기존 예약 스냅샷은 비워 둠(U7이 판단) | policy | FR5.1 |
| BR2.1 | CANCELED 전이 때 취소 유형 지정 | constraint | FR3.1 |
| BR2.2 | 기존 취소 예약의 취소 유형은 비워 둠 | policy | FR3.1 |
| BR3.1 | 숙박 완료 = RESERVED이고 체크아웃 < KST 오늘 | calculation | FR3.2 |
| BR4.1 | 허용 전이 네 가지만 | constraint | FR4.1 |
| BR4.2 | 전이마다 같은 트랜잭션에서 상태 변경 사건 기록 | policy | FR4.1 |
| BR4.3 | 취소 전이에서 객실 해제·재고 반환 | constraint | FR8.2, FR3.1 |
| BR4.4 | 생성은 U4, 나머지 전이 호출은 U5·U6 | policy | FR4.1, FR3.1 |
| BR5.1 | 한 트랜잭션, 재고 행을 날짜 순으로 배타 잠금, 재고 없으면 404 | constraint | FR8.1, FR8.2 |
| BR5.2 | 날짜마다 ID가 가장 작은 AVAILABLE 객실 배정, 없으면 롤백 | constraint | FR8.1 |
| BR5.3 | 조건부 차감·배정(음수·이중 배정 없음) | constraint | FR8.1, FR8.2 |
| BR5.4 | 잠금 대기 초과 시 409, 재시도 없음 | policy | FR8.1 |
| BR5.5 | Redis 잠금 대신 DB 트랜잭션·행 잠금 | policy | FR8.1, FR8.2 |
