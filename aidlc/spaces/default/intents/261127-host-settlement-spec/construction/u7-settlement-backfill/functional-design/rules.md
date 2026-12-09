# U7 비즈니스 규칙: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR23.1~FR23.3, NFR3, NFR7)
> - `inception/domain-design/decisions.md`(ADR-012, ADR-013, ADR-015)
> - `inception/contract-design/contract-summary.md`(1.1~1.3절, C2, C3)
> - `inception/delivery-planning/bolt-plan.md`(B7 실행 절차, OQ6)
> - `functional-design-questions.md`(Q1 A, Q2 A, Q3 A, 사람 결정 2026-11-29)
>
> T는 운영 시작 시각(설정값, UTC 순간)이고, 운영 시작 월은 T가 속한 KST 달입니다(U9와 같은 계산).
> 사람이 정한 정책은 `rationale`에 "사람 결정 Qn"으로, 이 단계가 정한 기본값은 "기본값"으로 적었습니다.

```yaml
rules:
  # ---------- BR1: 실행과 대상 ----------
  - id: BR1.1
    statement: 초기 반영은 켠 경우에만 한 번 실행되고, 전제가 맞지 않으면 아무것도 쓰지 않고 실패합니다.
    category: constraint
    applies_to: 배치 앱
    trigger: 기동
    logic: "기본은 꺼짐입니다. 켜면 T 설정이 필수이고 T가 지금보다 미래이면 실패합니다. 운영 시작 월은 T에서 계산하며 따로 설정하지 않습니다."
    violation: 작업 FAILED, 사건 0건
    source: FR23.1
    rationale: OQ6, Main 지시(설정값). T 하나만 두면 U9의 SETTLEMENT_OPERATION_STARTED_AT과 어긋날 값이 줄어듭니다. 기본값. 두 설정이 같은지는 실행 절차에서 사람이 확인합니다.
  - id: BR1.2
    statement: 대상은 T 전에 결제되고 운영 시작 월 1일 이후에 체크아웃하는, 결제 완료 사건이 없는 예약입니다.
    category: validation
    applies_to: 대상 조회
    trigger: 실행
    logic: "payment.status가 COMPLETED·CANCELED, paid_at < T, reservation.check_out >= 운영 시작 월 1일, 그리고 그 결제의 (PAYMENT, 결제 ID, PAYMENT_COMPLETED) 사건이 아웃박스에 없음. 페이지 조회는 사건 조건 없이 예약 ID를 읽고 사건 유무는 건별로 확인합니다. T와 같은 결제 시각은 대상이 아닙니다. 예약 ID 오름차순 키셋으로 한 페이지(기본 200건)씩 끝까지 읽습니다."
    violation: 해당 없음
    source: FR23.1, FR23.2
    rationale: 사람 결정 Q2 A. 나머지는 U9 대사 대상 질의와 같음. V7 LEGACY_FAILED(예약 연결 없음)와 LEGACY_PENDING(PENDING)은 조건에서 빠집니다.
  - id: BR1.3
    statement: 예약 한 건마다 독립 트랜잭션으로 예약 행을 잠그고 대상 조건을 다시 확인합니다.
    category: constraint
    applies_to: 건별 처리
    trigger: 대상 한 건
    logic: "READ COMMITTED, 예약 행 배타 잠금(대기 3초). U5 결제·취소와 같은 첫 잠금입니다. 다시 확인해 조건이 맞지 않으면 건너뜁니다. 결제 사건이 있으면 '결제 사건 있음', 그 밖은 '대상 아님'으로 셉니다."
    violation: 건너뜀
    source: FR23.2
    rationale: 사람 결정 Q2 A, U6과 같은 잠금 방식. 기본값.
  - id: BR1.4
    statement: 같은 예약의 초기 반영 사건은 한 번만 기록합니다. 중단 뒤에는 처음부터 다시 실행합니다.
    category: constraint
    applies_to: 건별 처리
    trigger: 잠금 획득 뒤
    logic: "(RESERVATION, 예약 ID, SETTLEMENT_BACKFILLED) 사건이 이미 있으면 '이미 반영'으로 건너뜁니다. 확인과 기록이 예약 행 잠금 안에 있어 두 실행이 겹쳐도 한 건만 남습니다. 재시작 위치는 저장하지 않습니다."
    violation: 건너뜀
    source: FR23.2
    rationale: 계약 1.3절 멱등 키, B7 절차 5. U9의 예약 기준 멱등 처리가 두 번째 방어선입니다.

  # ---------- BR2: 귀속 복원 (FR23.2, FR23.3) ----------
  - id: BR2.1
    statement: 예약 시점 스냅샷이 있으면 그대로 씁니다.
    category: validation
    applies_to: 귀속
    trigger: accommodation_id와 host_id가 모두 있음
    logic: "현재 숙소의 호스트와 달라도 스냅샷을 씁니다. 귀속 출처는 SNAPSHOT입니다."
    violation: 해당 없음
    source: FR23.2
    rationale: U4 BR1.1(예약 시점 귀속).
  - id: BR2.2
    statement: 스냅샷이 둘 다 없으면 예약 → 객실 유형 → 숙소 → 호스트 연결로 복원합니다.
    category: validation
    applies_to: 귀속
    trigger: accommodation_id와 host_id가 모두 없음
    logic: "연결이 모두 있으면 그 값을 쓰고 귀속 출처는 RESTORED입니다."
    violation: BR2.3
    source: FR23.2
    rationale: 사람 결정 Q1 A. Q3에 따라 COMPLETED 건에서는 관리자에게 보여 줄 귀속 제안값이 됩니다. 코드에 숙소 소유를 바꾸는 경로가 없다는 ADR-013의 근거를 따릅니다.
  - id: BR2.3
    statement: 연결이 하나라도 없거나 스냅샷이 한쪽만 있으면 MISSING_HOST_LINK로 확인 필요입니다.
    category: validation
    applies_to: 귀속
    trigger: 귀속 미확정
    logic: "호스트 ID는 null입니다. 스냅샷이나 연결에서 찾은 숙소 ID는 담습니다. 스냅샷이 한쪽만 있으면 나머지를 현재 연결로 채우지 않습니다."
    violation: NEEDS_REVIEW
    source: FR23.3
    rationale: ADR-013(임의로 채우지 않음). 한쪽만 있는 경우는 기본값.

  # ---------- BR3: 금액과 취소 복원 ----------
  - id: BR3.1
    statement: 사유는 해당하는 것을 모두 담고, 하나라도 있으면 NEEDS_REVIEW입니다.
    category: calculation
    applies_to: 사건
    trigger: 복원
    logic: "사유가 없으면 CONFIRMED이고 귀속·결제 값이 모두 채워집니다."
    violation: 해당 없음
    source: FR23.3
    rationale: 계약 1.2절.
  - id: BR3.2
    statement: 예약과 결제의 상태 조합이 맞지 않으면 STATUS_MISMATCH입니다.
    category: validation
    applies_to: 복원
    trigger: 상태 확인
    logic: "맞는 조합은 (RESERVED, COMPLETED)와 (CANCELED, CANCELED)뿐입니다. (CANCELED, CANCELED)라도 cancel_type이 UNPAID_EXPIRED이면 맞지 않습니다."
    violation: NEEDS_REVIEW
    source: FR23.3
    rationale: ADR-013.
  - id: BR3.3
    statement: 결제가 COMPLETED이거나, 취소·환불을 기록으로 확인할 수 없으면 CANCEL_UNCERTAIN입니다.
    category: validation
    applies_to: 복원
    trigger: 환불 기록 확인
    logic: "다음 중 하나입니다. (1) 결제가 CANCELED인데 환불 기록이 없음 (2) 결제가 COMPLETED (3) 취소 시각이 없는 환불 기록이 있음"
    violation: NEEDS_REVIEW
    source: FR23.3
    rationale: 사람 결정 Q3 A. U5 이전의 취소는 저장되지 않아(갭 B1, PY2) 결제 완료 사건이 없는 COMPLETED 건은 정상인지 취소인지 구분할 수 없습니다. ADR-013 "취소 여부가 불확실함". 대상은 모두 결제 완료 사건이 없으므로 COMPLETED 대상은 예외 없이 해당합니다.
  - id: BR3.4
    statement: 금액이 서로 맞지 않으면 AMOUNT_MISMATCH입니다.
    category: validation
    applies_to: 복원
    trigger: 금액 확인
    logic: "다음 중 하나입니다. (1) 예약 총액과 결제 금액이 다름 (2) 결제 금액이 음수 (3) 환불 금액이 0 이하인 환불 기록이 있음 (4) 환불 기록 전체의 합이 결제 금액을 넘음. 합은 64비트로 계산합니다."
    violation: NEEDS_REVIEW
    source: FR23.3
    rationale: 계약 1.2절. (2)·(3)은 사건 형식(0 이상)을 지키는 기본값.
  - id: BR3.5
    statement: T 전에 취소된 환불 기록만 합산하고, 취소 여부도 T 시점 상태로 판단합니다.
    category: calculation
    applies_to: 복원
    trigger: 환불 합산
    logic: "backfilledRefundAmount = Σ refundAmount (canceledAt < T). canceled = 결제가 CANCELED이고 T 전 환불 기록이 있음. T 이후에 취소되어 이미 (CANCELED, CANCELED)이고 환불 기록이 있는 결제는 CONFIRMED, canceled=false, 합 0으로 보내고 환불은 PaymentRefunded 사건으로 들어갑니다(지급 0원이 됩니다). COMPLETED 건은 BR3.3에 따라 canceled와 합이 null입니다."
    violation: 해당 없음
    source: FR23.2
    rationale: 계약 1.3절(초기 반영 사건은 운영 시작 시각 이전의 상태만 담음). 작업은 T 이후에 실행되므로 현재 상태에서 T 이후 변화를 뺍니다.

  # ---------- BR4: 사건 ----------
  - id: BR4.1
    statement: 사건은 복원 결과와 같은 트랜잭션에서 기록합니다.
    category: constraint
    applies_to: 사건
    trigger: 건별 처리
    logic: "RESERVATION 집계, 예약 ID, occurredAt은 Clock의 지금입니다. 본문은 entities.md를 따릅니다."
    violation: 롤백
    source: FR23.2
    rationale: 계약 C2·C3.
  - id: BR4.2
    statement: 확실하지 않은 값만 null로 둡니다.
    category: calculation
    applies_to: 사건
    trigger: NEEDS_REVIEW
    logic: "MISSING_HOST_LINK는 hostId(숙소도 못 찾으면 accommodationId). STATUS_MISMATCH는 canceled. CANCEL_UNCERTAIN은 canceled와 backfilledRefundAmount. AMOUNT_MISMATCH는 amount와 backfilledRefundAmount. reservationId, checkOutDate, paymentId, paidAt은 늘 채웁니다."
    violation: 해당 없음
    source: FR23.3
    rationale: 계약 1.2절. 확실한 값은 관리자 확인에 제안값으로 쓰입니다(U9 proposed). 기본값.

  # ---------- BR5: 실행 결과 ----------
  - id: BR5.1
    statement: 한 건의 실패는 그 건만 되돌리고 다음 건을 계속합니다.
    category: constraint
    applies_to: 건별 처리
    trigger: 건별 예외
    logic: "WARN 로그에 예약 ID와 오류 분류만 남깁니다. 실패한 건은 사건이 없으므로 다시 실행하면 처리됩니다."
    violation: 실패로 셈
    source: FR23.2
    rationale: U6과 같은 방식. 기본값.
  - id: BR5.2
    statement: 실패가 한 건이라도 있으면 실행 결과는 FAILED이고, 요약에 건수와 실패 예약 ID를 남깁니다.
    category: constraint
    applies_to: 실행
    trigger: 실행 끝
    logic: "읽음 = 확정 + 확인 필요 + 이미 반영 + 결제 사건 있음 + 대상 아님 + 실패. 확정과 확인 필요는 각각 귀속 출처별(SNAPSHOT, RESTORED, 찾지 못함), 확인 필요는 사유별 건수를 함께 남깁니다. 금액과 개인 정보는 로그에 남기지 않습니다."
    violation: 작업 FAILED
    source: FR23.2
    rationale: 한 번 실행하고 사람이 결과를 확인하는 작업이라 누락을 놓치지 않게 합니다(Q1 A의 귀속 출처 로그 포함). 기본값.

  # ---------- BR6: U9 변경 (사람 결정 Q2 A) ----------
  - id: BR6.1
    statement: U9 대사의 초기 반영 원천 수에서 결제 완료 사건이 있는 결제를 뺍니다.
    category: calculation
    applies_to: U9 source_backfill_targets
    trigger: 대사 조회
    logic: "기존 조건에 '(PAYMENT, 결제 ID, PAYMENT_COMPLETED) 사건이 settlement_event에 없음'을 더합니다. 읽기 전용이고 잠금을 쓰지 않습니다."
    violation: 해당 없음
    source: NFR7
    rationale: 사람 결정 Q2 A. U9는 아웃박스를 이미 읽을 수 있습니다.
  - id: BR6.2
    statement: T 전 환불의 충돌 검사는 초기 반영에서 만들어진 원천 거래(BACKFILL, ADMIN)에만 적용합니다.
    category: policy
    applies_to: U9 PaymentRefunded
    trigger: canceledAt < T
    logic: "원천 거래의 origin이 EVENT이면 검사를 하지 않고 정상 반영합니다. BACKFILL과 ADMIN(귀속 확인 건을 관리자가 지정)은 T 전 환불이 이미 합산이나 관리자가 지정한 환불에 들어 있으므로 기존대로 CONFLICT(REFUND_BEFORE_OPERATION_START)입니다. 누적 환불 초과 검사는 그대로입니다."
    violation: 충돌로 격리
    source: FR23.2, NFR3
    rationale: 사람 결정 Q2 A. U9의 "운영 시작 전 환불" 규칙을 좁힙니다. 계약 1.3절 문구 반영은 Main에 요청합니다.
```

## 규칙 요약

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 실행·대상 | BR1.1~BR1.4 | 기본 꺼짐, T 하나로 계산, 결제 완료 사건이 있으면 제외(Q2 A), 예약 잠금 안에서 한 번만 기록 |
| BR2 귀속 | BR2.1~BR2.3 | 스냅샷 우선, 없으면 연결로 복원(Q1 A, 값의 기준), 끊기면 확인 필요 |
| BR3 금액·취소 | BR3.1~BR3.5 | COMPLETED는 모두 확인 필요(Q3 A), 상태·취소·금액 불일치도 확인 필요, T 전 환불만 합산 |
| BR4 사건 | BR4.1~BR4.2 | 예약마다 한 건, 확실하지 않은 값만 null |
| BR5 결과 | BR5.1~BR5.2 | 건별 실패 격리, 실패가 있으면 FAILED |
| BR6 U9 변경 | BR6.1~BR6.2 | 대사 대상 수와 T 전 환불 검사 범위 |
