# U6 비즈니스 규칙: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8)
> - `inception/domain-design/decisions.md`(ADR-010, ADR-015)
> - `inception/contract-design/contract-summary.md`(C2, C3)
> - `functional-design-questions.md`(Q1, 사람 결정 2026-11-29)
> - U4 공통 기능 `ReservationLifecycle.expireUnpaid`·`ReservationInventory.release`, U5 결제 흐름(예약 행 잠금)
>
> 사람이 정한 정책은 `rationale`에 "사람 결정 Qn"으로, 이 단계가 정한 기본값은 "기본값"으로 적었습니다(project.md Corrections).

```yaml
rules:
  # ---------- BR1: 실행과 대상 선정 (FR9.1, FR9.2) ----------
  - id: BR1.1
    statement: 만료 작업은 앱 기동과 무관하게 5분마다 반복 실행됩니다.
    category: constraint
    applies_to: 배치 앱
    trigger: 주기
    logic: "배치 앱이 떠 있는 동안 직전 실행이 끝난 뒤 5분마다 실행합니다. 기동 직후 첫 실행도 합니다. 같은 프로세스 안에서 실행이 겹치지 않습니다."
    violation: 해당 없음
    source: FR9.1
    rationale: FR9.1, ADR-010(사람 Q9: 5분). 기동 직후 첫 실행은 기존 동작(기동 시 1회)과 기준선 BA1을 지키려는 기본값.
  - id: BR1.2
    statement: 실행할 때마다 "PENDING이고 생성 후 15분이 지난" 예약을 새로 조회합니다.
    category: validation
    applies_to: 대상 조회
    trigger: 실행 시작
    logic: "기준 시각은 실행 시작 시각 − 15분이고, 예약의 생성 시각(created_at)과 엄격히 이른 것만 고릅니다. 생성 시각이 없는 이전 행(V1은 NULL 허용)은 수정 시각(updated_at)으로 대신 판단하고, 둘 다 없으면 대상에서 빼고 실행 요약에 그 수를 남깁니다. 조회는 잠그지 않고 ID만 읽습니다. 한 번에 읽는 건수(페이지)에 상한을 두되, (생성 시각, ID) 순서의 마지막 위치 다음부터 이어 읽어(키셋 방식) 한 실행 안에서 대상 끝까지 처리합니다. 그래서 건너뛰거나 실패한 건이 앞에 쌓여도 뒤의 정상 대상이 막히지 않습니다(리뷰 1차 Major). 한 실행의 전체 처리 건수 상한을 넘으면 거기서 멈추고 남은 건은 다음 실행이 읽습니다."
    violation: 해당 없음
    source: FR9.2
    rationale: FR9.2, ADR-010. 15분은 기존 값. 페이지·전체 상한과 NULL 대체는 기본값(정확한 값은 Code Generation).

  # ---------- BR2: 건별 만료 (FR9.3, FR3.1, ADR-010) ----------
  - id: BR2.1
    statement: 예약 한 건마다 독립 트랜잭션으로 만료합니다.
    category: constraint
    applies_to: 만료 처리
    trigger: 대상 한 건
    logic: "트랜잭션 안에서 예약 행을 배타 잠금으로 다시 읽고(대기 3초), 다시 확인한 뒤 만료합니다. 만료는 U4 expireUnpaid(예약 CANCELED, cancel_type UNPAID_EXPIRED, 객실 해제, 재고 반환, 상태 변경 사건)와 ReservationExpired 사건 기록을 같은 커밋으로 합니다. 한 건의 실패는 그 건만 되돌립니다."
    violation: 해당 없음
    source: FR9.3
    rationale: FR9.3, ADR-010. 잠금 순서는 예약 행 → 재고 행(날짜 오름차순) → 객실로 U5 취소와 같아, 결제·취소와 교착 순환이 없습니다. ADR-010의 "낙관적 잠금 충돌이면 건너뜀"은 예약 행 비관적 잠금 후 재확인(BR2.2)으로 대신합니다. 그래도 낙관적 충돌이 나면 실패로 다루고 다음 실행이 다시 확인해 건너뜁니다. 기본값.
  - id: BR2.2
    statement: 잠근 뒤 다시 확인해 조건이 바뀌었으면 건너뜁니다.
    category: validation
    applies_to: 만료 처리
    trigger: 잠금 획득 뒤
    logic: "예약이 PENDING이 아니면(결제가 먼저 커밋됨, 이미 만료됨) 아무것도 바꾸지 않고 건너뜁니다. 생성 시각 조건도 다시 확인합니다."
    violation: 건너뜀(skip)
    source: FR9.2
    rationale: ADR-010 "결제가 먼저 반영되면 건너뜀". 잠금으로 결제와 차례로 처리되므로 재고 이중 반환이 없습니다.
  - id: BR2.3
    statement: 확정 결제가 연결된 PENDING 예약은 만료하지 않습니다.
    category: validation
    applies_to: 만료 처리
    trigger: 잠금 획득 뒤
    logic: "연결된 결제가 COMPLETED·CANCELED이면 예약 상태와 결제가 어긋난 이전 데이터입니다. 만료하지 않고 WARN 로그로 남겨 사람이 확인하게 합니다. 이런 건은 키셋 조회(BR1.2) 덕분에 뒤 대상을 막지 않습니다. 사람이 정리하기 전까지 실행마다 같은 WARN이 한 줄씩 남는 것은 알면서 둡니다."
    violation: 건너뜀(skip, needs review)
    source: FR14.4
    rationale: 만료하면 U9가 EXPIRED_BUT_PAID 충돌로 기록하고, 결제를 받은 예약의 재고를 돌려주게 됩니다. 데이터를 바꾸지 않는 쪽이 안전한 기본값.
  - id: BR2.4
    statement: 예약에 연결된 이전 PENDING 결제 행은 바꾸지 않습니다.
    category: constraint
    applies_to: 만료 처리
    trigger: 연결된 결제가 PENDING
    logic: "예약은 만료하고, 결제 행은 그대로 둡니다. 환불 기록(payment_cancel)을 만들지 않습니다. 만료 로그에 legacyPendingPaymentId를 남깁니다. 만료된 예약은 PENDING이 아니므로 그 뒤 결제 요청은 409 r0002입니다."
    violation: 해당 없음
    source: FR3.1
    rationale: 사람 결정 Q1 A(메시지 aa4f3967). Main 지시의 payment_cancel.cancel_type은 철회됨(메시지 ced32bce). C2 PaymentRefunded는 CUSTOMER_CANCEL만, U9 대사는 payment_cancel 수를 원천 환불 수와 비교하고, FR14.4는 만료를 정산에서 뺍니다.
  - id: BR2.5
    statement: 실패한 건은 다음 실행에서 다시 대상이 되고, 실패 수를 확인할 수 있습니다.
    category: constraint
    applies_to: 만료 처리
    trigger: 건별 예외(잠금 대기 초과·교착 포함)
    logic: "그 건의 트랜잭션만 되돌리고 WARN 로그(예약 ID, 오류 분류)를 남긴 뒤 다음 건으로 갑니다. 예약은 PENDING 그대로라 다음 실행이 다시 읽습니다. 실행 기록에 대상·만료·건너뜀·실패 수와 실패 예약 ID를 남깁니다."
    violation: 해당 없음
    source: FR9.3
    rationale: FR9.3, ADR-010. 실패 목록은 새 표 대신 기존 Spring Batch 실행 기록을 씁니다(기본값). 재처리의 주 수단은 PENDING으로 남은 예약을 다음 실행이 다시 읽는 것이라, 실패 ID 목록이 길이 제한으로 잘려도(앞부분 ID와 전체 수만 남김) 재처리는 막히지 않습니다.
  - id: BR2.6
    statement: 귀속 스냅샷이 없는 예약도 만료합니다.
    category: validation
    applies_to: 만료 처리
    trigger: 숙소·호스트 스냅샷 없음
    logic: "ReservationExpired 본문에는 귀속이 필요 없으므로 그대로 만료합니다."
    violation: 해당 없음
    source: FR9.2
    rationale: U5 사람 결정 Q2는 귀속 없는 예약의 결제를 막고 "미결제 만료로 정리"하기로 했습니다.

  # ---------- BR3: 사건과 시각 (FR4.1, C2, ADR-015) ----------
  - id: BR3.1
    statement: 만료 한 건마다 사건 두 건(상태 변경, 만료)을 같은 트랜잭션에 기록합니다.
    category: constraint
    applies_to: 만료 처리
    trigger: 만료
    logic: "ReservationStatusChanged(PENDING→CANCELED, cause UNPAID_EXPIRED)는 U4 expireUnpaid가, ReservationExpired(reservationId, cancelType UNPAID_EXPIRED)는 U6이 기록합니다. 트랜잭션이 되돌아가면 사건도 남지 않습니다(C3)."
    violation: 해당 없음
    source: FR4.1
    rationale: 계약 C2·C3. U9는 ReservationExpired를 받으면 원천 거래 없이 만료 기록만 남깁니다(FR14.4).
  - id: BR3.2
    statement: 만료 시각은 Clock에서 한 번 얻은 UTC 순간입니다.
    category: calculation
    applies_to: 사건 시각
    trigger: 만료
    logic: "ReservationExpired의 occurredAt은 그 시각 t입니다. 대상 조회 기준 시각도 같은 Clock으로 계산합니다."
    violation: 해당 없음
    source: FR4.1
    rationale: ADR-015. U5와 같은 방식(마이크로초로 자름). 기본값.

  # ---------- BR4: 회귀 안전망 (NFR8) ----------
  - id: BR4.1
    statement: 바꾸기 전에 기존 만료 배치의 동작을 고정하는 특성 시험을 먼저 만듭니다.
    category: constraint
    applies_to: 구현 순서
    trigger: 구현 시작
    logic: "정상 1건(15분 지난 PENDING 예약 만료, 객실·재고 반환), 오류·경합 2건 이상(최근 예약은 남김, 이미 결제된 예약은 남김). 의도해서 바꾸는 동작(수정 시각 기준 → 생성 시각 기준, 사건 기록, 건별 트랜잭션)은 'U6에서 바뀜'으로 표시합니다."
    violation: 해당 없음
    source: NFR8
    rationale: NFR8, unit-of-work U6 구현 메모(결제와의 경합 시나리오 포함).
```

## 규칙 요약

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 실행·대상 | BR1.1~BR1.2 | 5분 주기(기동 직후 포함), 생성 후 15분 지난 PENDING을 매번 새로 조회 |
| BR2 건별 만료 | BR2.1~BR2.6 | 건별 트랜잭션·예약 행 잠금, 다시 확인 후 건너뜀, 확정 결제 연결 시 만료 안 함, PENDING 결제 행은 그대로(Q1 A), 실패는 다음 실행에서 재처리 |
| BR3 사건·시각 | BR3.1~BR3.2 | 상태 변경·만료 사건 두 건, Clock 한 번 |
| BR4 회귀 | BR4.1 | 변경 전 특성 시험 |
