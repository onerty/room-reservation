# U9 비즈니스 규칙: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서:
> - `inception/contract-design/contract-summary.md`(1.1~1.4절, C2 처리 규칙, C7, C9, 5절)
> - `inception/domain-design/decisions.md`(ADR-003, ADR-012, ADR-013, ADR-015)
> - `inception/requirements-analysis/requirements.md`(FR13.1, FR14.4, FR22.1, FR23.3, NFR3, NFR5, NFR7)
>
> 대부분의 규칙은 계약에서 이미 정해졌고, 이 문서는 그것을 시험할 수 있는 단위로 나눕니다. 계약에 없던 기본값은 `rationale`에 "기본값"으로 적었습니다(project.md Corrections).

```yaml
rules:
  # ---------- BR1: 수집과 확정 위치 (계약 1.1절) ----------
  - id: BR1.1
    statement: 수집은 한 번에 하나만 실행합니다. 확정 위치 다음 순번부터 순번 순서로 최대 500건을 읽습니다.
    category: constraint
    applies_to: 수집 실행
    trigger: 주기(기본 60초) 또는 수동 실행
    logic: >
      이름 잠금 `source_ingestion`을 잡은 트랜잭션 안에서 `sequence > scannedPosition`인 사건을 순번 오름차순으로 500건까지 읽고 처리합니다.
      scannedPosition은 지금까지 읽은 가장 큰 순번이며, committedPosition 이상입니다. 그 사이의 순번은 이미 처리됐거나 빈틈으로 기록돼 있습니다.
      실행 하나가 하나의 트랜잭션입니다. 사건 하나의 예상하지 못한 오류는 BR3.5로 그 사건만 격리합니다.
    violation: "잠금을 이미 다른 실행이 잡고 있으면 기다립니다. 연결·잠금 같은 DB 운영 오류는 전체 롤백하고 다음 주기에 다시 합니다(계약 5절)."
    source: NFR7
    rationale: >
      여러 인스턴스가 떠도 같은 사건을 두 번 처리하지 않습니다. 실행 전체를 한 트랜잭션으로 두면 확정 위치와 반영 결과가 늘 함께 커밋됩니다.
      읽기 시작점을 확정 위치가 아니라 scannedPosition으로 두는 이유가 있습니다. 대기 빈틈에 확정 위치가 멈춰 있는 동안에도 같은 500건을 다시 읽지 않고 새 사건을 계속 처리하기 위해서입니다(리뷰 1차 지적).
  - id: BR1.2
    statement: 읽은 범위 안에서 비어 있는 순번은 대기 빈틈으로 기록합니다.
    category: policy
    applies_to: 수집 실행
    trigger: 읽은 사건의 순번 사이에 빠진 순번이 있을 때
    logic: (이전 scannedPosition, 읽은 최대 순번] 안에서 사건이 없는 순번마다, 아직 기록이 없으면 PENDING 빈틈을 firstSeenAt=DB 현재 시각으로 기록합니다.
    violation: 해당 없음
    source: NFR7
    rationale: 계약 1.1절 2.
  - id: BR1.3
    statement: 확정 위치는 그 아래 모든 순번이 처리됐거나 만료 빈틈 또는 해결된 빈틈인 가장 큰 순번까지만 올립니다.
    category: constraint
    applies_to: 수집 실행
    trigger: 실행 끝
    logic: committedPosition부터 한 칸씩 올리며, 다음 순번이 처리된 사건이거나 EXPIRED·RESOLVED 빈틈이면 계속하고, PENDING 빈틈이거나 읽지 않은 순번이면 멈춥니다.
    violation: 해당 없음
    source: NFR7
    rationale: 늦게 커밋된 낮은 순번 사건을 영구히 건너뛰지 않게 합니다(계약 1.1절 3).
  - id: BR1.4
    statement: 대기 빈틈이 대기 시간(기본 10분)을 넘기면 만료 빈틈이 됩니다.
    category: policy
    applies_to: 수집 실행
    trigger: 실행마다
    logic: IF PENDING이고 DB 현재 시각 − firstSeenAt ≥ 대기 시간 THEN EXPIRED, expiredAt=DB 현재 시각. 시각 비교는 UTC끼리입니다.
    violation: 해당 없음
    source: NFR7
    rationale: 계약 1.1절 4·7. 롤백된 순번 때문에 수집이 영구히 멈추지 않게 합니다. 대기 시간과 주기는 설정값이며 구현 중 측정해 조정합니다(NFR 단계).
  - id: BR1.5
    statement: 미해결 빈틈(대기·만료)은 실행마다 다시 조회하고, 사건이 나타나면 처리한 뒤 해결됨으로 바꿉니다.
    category: policy
    applies_to: 수집 실행
    trigger: 실행마다
    logic: PENDING·EXPIRED 빈틈의 순번으로 아웃박스를 조회합니다. 행이 있으면 그 사건을 일반 처리 규칙(BR2~BR7)대로 처리하고 빈틈을 RESOLVED(EVENT_ARRIVED)로 바꿉니다.
    violation: 해당 없음
    source: NFR7
    rationale: 계약 1.1절 4·5. 만료된 뒤 늦게 커밋된 사건도 반영합니다.
  - id: BR1.6
    statement: 만료 빈틈은 사건이 나타나거나, 관리자가 롤백으로 생긴 빈틈임을 사유와 함께 확인했을 때만 해결됩니다.
    category: authorization
    applies_to: POST /api/v1/admin/reconciliation/gaps/{sequence}/confirm-rollback
    trigger: 관리자 요청
    logic: ADMIN 토큰만 허용합니다. IF 빈틈이 EXPIRED THEN RESOLVED(ROLLBACK_CONFIRMED), resolvedBy=관리자 sub, reason 저장. IF 이미 RESOLVED THEN 409. IF PENDING이거나 없음 THEN 409·404.
    violation: "401/403, 404, 409, 사유가 비면 400"
    source: NFR7
    rationale: 계약 1.1절 6. 전체 건수가 맞는다는 이유만으로 해결하지 않습니다. PENDING을 확인 대상에서 뺀 것은 아직 커밋 중일 수 있기 때문입니다(기본값).

  # ---------- BR2: 멱등과 알 수 없는 사건 (C2 처리 규칙, NFR3) ----------
  - id: BR2.1
    statement: 같은 eventId는 한 번만 처리합니다.
    category: constraint
    applies_to: 모든 사건
    trigger: 사건 처리
    logic: IF processed_event에 eventId가 있으면 THEN 아무것도 바꾸지 않습니다. 없으면 처리하고 결과(outcome)와 함께 기록합니다.
    violation: 해당 없음
    source: NFR3
    rationale: 재실행·재처리에도 중복 반영이 없습니다.
  - id: BR2.2
    statement: 처음 보는 eventType은 무시하고 기록만 남깁니다.
    category: policy
    applies_to: 모든 사건
    trigger: 알 수 없는 eventType
    logic: outcome=IGNORED로 processed_event에 남기고, 확정 위치는 넘어갑니다.
    violation: 해당 없음
    source: NFR7
    rationale: C2 처리 규칙 1. 생산자가 사건 유형을 먼저 추가해도 수집이 깨지지 않습니다.
  - id: BR2.3
    statement: 알려진 eventType이라도 지원하지 않는 schemaVersion이면 형식 오류로 격리합니다.
    category: validation
    applies_to: 모든 사건
    trigger: schemaVersion ≠ 1
    logic: QuarantinedEvent(kind=MALFORMED, reasonCode=UNSUPPORTED_SCHEMA_VERSION)로 기록합니다.
    violation: 격리
    source: NFR7
    rationale: 계약 4절의 호환되지 않는 변경입니다. 뜻을 모르는 값을 금액에 쓰지 않습니다(기본값).

  # ---------- BR3: 형식 오류·보류와 재처리 (계약 1.4절) ----------
  - id: BR3.1
    statement: 필수 필드가 없거나 형식이 틀린 사건은 형식 오류로 격리하고, 수집은 계속합니다.
    category: validation
    applies_to: PaymentCompleted, PaymentRefunded, ReservationExpired, ReservationStatusChanged, SettlementBackfilled
    trigger: 사건 처리
    logic: >
      C2 메시지 스키마와 저장 열의 범위로 검사합니다.
      ID는 1 이상 2^63−1 이하 정수, 금액은 0 이상 2^31−1 이하 정수(환불은 1 이상), 시각은 시간대가 있는 ISO 8601, 날짜는 ISO 날짜입니다.
      열거(cancelType, attribution.status, issues, 상태값, cause)는 계약 값이고, 문자열은 저장 열 길이 이하입니다.
      틀리면 QuarantinedEvent(kind=MALFORMED, reasonCode=MISSING_FIELD|INVALID_FIELD, detail=필드 이름)이고, outcome=QUARANTINED입니다. 확정 위치는 그 순번을 넘어갑니다.
    violation: 격리
    source: NFR7
    rationale: 계약 1.4절. 한 사건 때문에 다른 예약의 수집이 멈추지 않습니다.
  - id: BR3.2
    statement: 같은 예약에 미해결 형식 오류·충돌 사건이 있으면, 그 예약의 이후 사건은 보류합니다.
    category: constraint
    applies_to: 예약 ID를 읽을 수 있는 모든 사건
    trigger: 사건 처리
    logic: IF quarantined_event에 같은 reservationId의 OPEN(MALFORMED 또는 CONFLICT) 행이 있으면 THEN QuarantinedEvent(kind=HELD, reasonCode=RESERVATION_HAS_OPEN_QUARANTINE)이고, outcome=HELD입니다.
    violation: 보류
    source: NFR7
    rationale: 계약 1.4절. 결제 없이 환불만 반영되는 등 순서가 뒤바뀌지 않게 합니다.
  - id: BR3.3
    statement: 관리자는 격리·충돌 사건을 재처리하거나 사유와 함께 반영 제외합니다. 해결되면 그 예약의 보류 사건을 순번 순서로 다시 처리합니다.
    category: authorization
    applies_to: POST /api/v1/admin/quarantined-events/{eventId}/resolution
    trigger: 관리자 요청
    logic: >
      ADMIN만 허용하고 reason은 필수입니다. 수집 잠금을 잡고 처리합니다. 대상은 status=OPEN인 모든 kind(MALFORMED, CONFLICT, HELD)입니다.
      RETRY: 아웃박스에서 같은 순번 행을 다시 읽어 처리 규칙을 다시 적용합니다. 원인을 고친 경우를 위한 것입니다.
      - NO_COMMISSION_RATE 충돌은 요청에 commissionRateVersionId(기존 버전)를 함께 받아 그 버전으로 원천 거래를 만듭니다(BR4.2).
      - 다시 격리·충돌이면 409이고 그대로 OPEN입니다.
      - 성공하면 RESOLVED이고 processed_event.outcome=APPLIED입니다.
      EXCLUDE: EXCLUDED이고 processed_event.outcome=EXCLUDED입니다.
      RETRY 성공이나 EXCLUDE 뒤에는 그 예약의 OPEN HELD 사건을 순번 순서로 다시 처리합니다.
    violation: "401/403, 404, 409(이미 처리됨 또는 재처리 실패), 400(사유 없음)"
    source: NFR7
    rationale: >
      계약 1.4절, C7. HELD는 보통 자동으로 풀리지만(BR3.4), 영영 풀리지 않는 경우를 위해 관리자 EXCLUDE도 받습니다.
      충돌(CONFLICT) 대부분은 RETRY해도 결과가 같으므로 관리자는 주로 EXCLUDE를 씁니다.
      잘못 만들어진 기존 원천 거래를 고치는 경로는 두지 않습니다. 원천 거래는 추가만 하고, 금액 정정은 U10의 조정 항목이 맡습니다(ADR-007, NFR5).
  - id: BR3.4
    statement: 보류(HELD) 사건은 실행마다 다시 시도하고, 반영되면 자동으로 해결됩니다.
    category: policy
    applies_to: HELD 사건
    trigger: 실행 끝
    logic: >
      status=OPEN이고 kind=HELD인 행만 순번 순서로 다시 처리합니다. MALFORMED·CONFLICT는 자동으로 다시 시도하지 않고, 관리자 처리(BR3.3)만 받습니다.
      반영되면 RESOLVED(resolvedBy=system)이고, 여전히 보류 조건이면 그대로 둡니다.
      다시 처리하다 형식 오류·충돌이 되면 그 HELD 행을 닫습니다(RESOLVED, 사유에 새 결과). 같은 사건의 새 OPEN 행(MALFORMED·CONFLICT)을 만들고, 처음 보류된 사유는 그 행의 detail에 남깁니다.
    violation: 해당 없음
    source: NFR7
    rationale: 보류는 순서 문제이므로 앞 사건이 해결되면 사람 개입 없이 풀려야 합니다(기본값).
  - id: BR3.5
    statement: 사건 하나를 처리하다 예상하지 못한 오류가 나면 그 사건만 되돌리고 형식 오류로 격리합니다. 수집은 멈추지 않습니다.
    category: policy
    applies_to: 모든 사건
    trigger: 사건 처리 중 DB 운영 오류(연결·잠금)가 아닌 예외, 또는 그 사건의 저장에서 난 무결성·데이터 오류
    logic: 사건마다 저장점을 두고, 오류가 나면 저장점까지 되돌린 뒤 QuarantinedEvent(kind=MALFORMED, reasonCode=UNEXPECTED_ERROR, detail=예외 종류 이름)로 기록합니다. 연결·잠금 오류는 BR1.1대로 실행 전체를 롤백합니다.
    violation: 격리
    source: NFR7
    rationale: 한 사건(독 사건) 때문에 수집 전체가 영구히 멈추지 않게 합니다(리뷰 1차 지적). 예외 메시지는 본문 값을 담을 수 있어 저장하지 않습니다.

  # ---------- BR4: 원천 거래 (PaymentCompleted, FR13.1, FR22.1) ----------
  - id: BR4.1
    statement: 확정 결제 사건 하나로 원천 거래 하나를 만듭니다. 귀속·금액·결제 시각은 사건 값 그대로입니다.
    category: constraint
    applies_to: PaymentCompleted
    trigger: 사건 처리
    logic: source_transaction(origin=EVENT)에 paymentId, reservationId, accommodationId, hostId, checkOutDate, amount, paidAt, sourceEventId를 저장합니다.
    violation: 해당 없음
    source: FR22.1
    rationale: C2 PaymentCompleted. 귀속은 예약 시점 스냅샷(U4)에서 옵니다.
  - id: BR4.2
    statement: 적용 수수료율은 결제 시각에 유효한 기본 수수료율 버전으로 고정합니다.
    category: calculation
    applies_to: 원천 거래 생성(EVENT, BACKFILL, ADMIN)
    trigger: 원천 거래 생성
    logic: >
      U8 `effective_rate_at(paidAt)`의 버전 ID와 basis points를 원천 거래에 저장합니다. 이후 수수료율이 바뀌어도 바꾸지 않습니다.
      유효한 버전이 없으면(결제 시각이 등록된 첫 버전보다 이름) QuarantinedEvent(kind=CONFLICT, reasonCode=NO_COMMISSION_RATE)입니다.
      관리자는 RETRY 요청에 기존 수수료율 버전 하나(commissionRateVersionId)와 사유를 지정합니다. 그러면 그 버전으로 원천 거래를 만들고, 원천 거래에 rateAssignedBy(관리자 sub)와 rateAssignmentReason을 남깁니다.
      없는 버전이면 400입니다. 관리자는 EXCLUDE도 할 수 있습니다.
    violation: 충돌로 격리
    source: FR13.1
    rationale: >
      FR13.1 Given/Then. 사람 결정(2026-11-29, 메시지 179f1a85): "관리자가 버전 지정"을 선택했습니다.
      U8은 첫 버전을 빼면 적용 시작 시각을 미래로만 등록하므로, 수수료율을 새로 등록해 RETRY하는 방법으로는 해결되지 않습니다.
      비교한 대안 두 가지를 거절했습니다. 가장 이른 버전 자동 적용은 결제 당시 요율이 아닌 값이 조용히 들어가 FR13.1과 다릅니다. 정산 제외만 허용하면 호스트에게 지급되지 않습니다.
  - id: BR4.3
    statement: 같은 결제나 같은 예약의 원천 거래가 이미 있으면 새로 만들지 않고 기존 값을 바꾸지 않습니다. 값이 다르면 충돌입니다.
    category: constraint
    applies_to: PaymentCompleted, SettlementBackfilled
    trigger: paymentId 또는 reservationId 중복
    logic: >
      IF 기존 원천 거래와 금액·결제 시각·귀속·체크아웃 날짜가 모두 같으면 THEN outcome=DUPLICATE입니다.
      다르면 QuarantinedEvent(kind=CONFLICT, reasonCode=SOURCE_TRANSACTION_MISMATCH, detail=다른 항목 이름)입니다.
    violation: 충돌로 격리
    source: FR22.1, NFR3
    rationale: 계약 1.3절 B안.

  # ---------- BR5: 원천 환불 (PaymentRefunded, ADR-012) ----------
  - id: BR5.1
    statement: 환불 기록 하나로 원천 환불 하나를 만듭니다. 같은 refundId는 다른 eventId로 와도 한 번만 반영합니다.
    category: constraint
    applies_to: PaymentRefunded
    trigger: 사건 처리
    logic: >
      IF refundId의 원천 환불이 이미 있고 값(금액·취소 시각·결제)이 같으면 THEN DUPLICATE입니다.
      값이 다르면 CONFLICT(REFUND_MISMATCH)입니다.
      없으면 source_refund에 저장합니다.
    violation: 충돌로 격리
    source: FR22.1, NFR3
    rationale: C2 처리 규칙 3, ADR-012.
  - id: BR5.2
    statement: 결제의 원천 거래가 아직 없으면 환불을 보류합니다.
    category: constraint
    applies_to: PaymentRefunded
    trigger: paymentId의 원천 거래 없음
    logic: >
      QuarantinedEvent(kind=HELD, reasonCode=PAYMENT_NOT_INGESTED)입니다. 결제 사건이 반영되면 BR3.4로 자동 반영됩니다.
      단, 그 예약에 결제가 없을 것이 확정된 경우에는 CONFLICT(REFUND_WITHOUT_PAYMENT)입니다. 결제 없는 초기 반영 기록(BR7.1)이 있거나 귀속 확인 건이 EXCLUDED인 경우이고, 관리자가 처리합니다.
      사건의 reservationId가 원천 거래의 reservationId와 다르면 CONFLICT(RESERVATION_MISMATCH)입니다.
    violation: 보류
    source: NFR7
    rationale: 늦게 커밋된 결제 사건보다 환불이 먼저 읽힐 수 있습니다(계약 1.1절). 결제 없는 환불은 정산에 쓸 수 없습니다.
  - id: BR5.3
    statement: 초기 반영에서 만들어진 원천 거래(BACKFILL, ADMIN)의 환불 중 운영 시작 시각 전에 취소된 것은 합산에 이미 들어갔으므로 반영하지 않고 충돌로 기록합니다.
    category: policy
    applies_to: PaymentRefunded
    trigger: 원천 거래의 origin이 EVENT가 아니고 canceledAt < 운영 시작 시각
    logic: 운영 시작 시각(설정, UTC)이 있을 때만 적용합니다. CONFLICT(REFUND_BEFORE_OPERATION_START)입니다. 운영 시작 시각이 없거나 원천 거래의 origin이 EVENT이면 이 검사를 하지 않습니다.
    violation: 충돌로 격리
    source: FR22.1
    rationale: 계약 1.3절. 운영 시작 시각은 B7 직전에 사람이 정합니다. 그 전에는 초기 반영이 없어 중복 차감도 생길 수 없습니다. EVENT 거래에는 합산 환불이 없으므로 검사하면 환불이 빠져 과다 지급될 수 있습니다(U7 BR6.2, 사람 결정 Q2 A).
  - id: BR5.4
    statement: 반영하면 누적 환불이 결제 금액을 넘는 환불은 반영하지 않고 충돌로 기록합니다.
    category: validation
    applies_to: PaymentRefunded
    trigger: backfilledRefundAmount + Σ 기존 환불 + 이번 환불 > amount
    logic: CONFLICT(REFUND_EXCEEDS_PAYMENT)입니다.
    violation: 충돌로 격리
    source: FR22.1
    rationale: 계약 1.3절.

  # ---------- BR6: 만료와 상태 이력 ----------
  - id: BR6.1
    statement: 미결제 만료 사건은 원천 거래를 만들지 않고 만료 기록만 남깁니다. 그 예약에 원천 거래가 있으면 충돌입니다.
    category: policy
    applies_to: ReservationExpired
    trigger: 사건 처리
    logic: >
      unpaid_expiry에 저장합니다. 같은 예약이 다시 오면 DUPLICATE입니다.
      IF 그 reservationId의 원천 거래가 있으면 THEN CONFLICT(EXPIRED_BUT_PAID)이고 원천 거래는 그대로입니다.
    violation: 충돌로 격리
    source: FR14.4
    rationale: FR14.4, C2 ReservationExpired. 결제된 예약은 만료될 수 없으므로(U6 경합 규칙) 이 조합은 데이터 이상입니다.
  - id: BR6.2
    statement: 예약 상태 변경 사건은 이력으로 저장만 하고 정산 계산에 쓰지 않습니다.
    category: policy
    applies_to: ReservationStatusChanged
    trigger: 사건 처리
    logic: reservation_status_history에 저장합니다. 보류 규칙(BR3.2)은 적용하지 않습니다.
    violation: 해당 없음
    source: FR22.1
    rationale: C2 ReservationStatusChanged. 계산에 쓰지 않으므로 순서가 바뀌어도 정산에 영향이 없고, 다른 사건을 막지도 않습니다(기본값).

  # ---------- BR7: 초기 반영 (SettlementBackfilled, ADR-013, 계약 1.2·1.3절) ----------
  - id: BR7.1
    statement: 귀속 확정 초기 반영 사건은 결제가 있으면 원천 거래(origin=BACKFILL)를, 결제가 없으면 기록만 남깁니다.
    category: policy
    applies_to: SettlementBackfilled(attribution.status=CONFIRMED)
    trigger: 사건 처리
    logic: >
      paymentId·amount·paidAt·accommodationId·hostId가 모두 있으면 원천 거래를 만듭니다. backfilledRefundAmount(없으면 0)도 저장하고, 수수료율은 BR4.2로 정합니다.
      결제 값이 모두 비어 있으면 backfill_marker(reservationId, hasPayment=false)에 기록하고 outcome=APPLIED이며, 정산 대상이 아닙니다.
      결제가 있는 경우도 backfill_marker(hasPayment=true)를 함께 남겨 BR7.3의 중복 판단에 씁니다.
      일부만 있으면 MALFORMED(INCOMPLETE_PAYMENT)입니다.
    violation: 격리
    source: FR23.3, FR22.1
    rationale: 계약 1.2·1.3절. 결제가 없던 예약(취소·만료)은 정산할 것이 없습니다.
  - id: BR7.2
    statement: 귀속 확인 필요 초기 반영 사건은 원천 거래를 만들지 않고 귀속 확인 목록에 넣습니다.
    category: policy
    applies_to: SettlementBackfilled(attribution.status=NEEDS_REVIEW)
    trigger: 사건 처리
    logic: attribution_review(status=OPEN)에 reservationId, checkOutDate, issues, 사건 값(proposed)을 저장합니다. issues가 비어 있으면 MALFORMED입니다.
    violation: 격리
    source: FR23.3
    rationale: FR23.3 Given/Then. 현재 호스트로 임의 귀속하지 않습니다.
  - id: BR7.3
    statement: 초기 반영은 예약 ID로 멱등입니다. 같은 예약이 다시 오면 새로 만들지 않고, 값이 다르면 충돌입니다.
    category: constraint
    applies_to: SettlementBackfilled
    trigger: 같은 reservationId의 backfill_marker, 원천 거래 또는 귀속 확인 건이 있음
    logic: 값(귀속 상태, 결제 값, 체크아웃 날짜, 합산 환불)이 같으면 DUPLICATE이고, 다르면 CONFLICT(BACKFILL_MISMATCH)입니다. 지정한 paymentId에 이미 원천 거래가 있으면 BR4.3을 따릅니다.
    violation: 충돌로 격리
    source: FR23.3, NFR3
    rationale: 계약 1.3절 B안.

  # ---------- BR8: 관리자 귀속 지정 (FR23.3, 계약 1.3절, C7) ----------
  - id: BR8.1
    statement: 관리자는 확인 대기 건을 필수 값을 모두 지정해 원천 거래로 반영하거나, 사유와 함께 정산 제외로 해결합니다.
    category: authorization
    applies_to: POST /api/v1/admin/attribution-reviews/{id}/resolve
    trigger: 관리자 요청
    logic: >
      ADMIN만 허용하고 reason은 필수입니다.
      ATTRIBUTE: hostId, accommodationId, paymentId, paidAmount, paidAt, checkOutDate, refundAmount(0 이상, paidAmount 이하)가 모두 필요합니다.
      원천 거래(origin=ADMIN, createdBy=관리자 sub, backfilledRefundAmount=refundAmount, 수수료율 BR4.2)를 만들고 review를 ATTRIBUTED로 바꿉니다(resolvedBy, resolvedAt, 원천 거래 ID).
      EXCLUDE: EXCLUDED이고 사유를 저장합니다.
      ATTRIBUTE·EXCLUDE 뒤에는 그 예약의 OPEN HELD 사건을 순번 순서로 다시 처리합니다(BR3.4, BR5.2).
      결제 시각에 유효한 수수료율이 없으면 요청의 commissionRateVersionId(선택)로 지정합니다(BR4.2). 그것도 없으면 409입니다.
    violation: "400(필수 값 누락·형식), 401/403, 404, 409(이미 해결됨, paymentId 또는 reservationId의 원천 거래가 이미 있음, 유효 수수료율 없음)"
    source: FR23.3
    rationale: 계약 1.3절 필수 정보, C7. 지정 내용과 지정자를 이력으로 남깁니다(행을 지우거나 덮어쓰지 않음).
  - id: BR8.2
    statement: 귀속 확인 목록은 관리자만 봅니다. 기본은 미해결 건이고, 상태로 거를 수 있습니다.
    category: authorization
    applies_to: GET /api/v1/admin/attribution-reviews
    trigger: 관리자 요청
    logic: status 필터(기본 OPEN)를 받고, 체크아웃 날짜와 ID 순으로 정렬합니다.
    violation: "401/403"
    source: FR23.3
    rationale: C7.

  # ---------- BR9: 대사 (계약 1.1절 대사, NFR7) ----------
  - id: BR9.1
    statement: 대사 결과는 네 범주(정상 수집, 초기 반영, 확인 대기, 미처리)의 원천 쪽·정산 쪽 건수와 불일치 목록입니다.
    category: calculation
    applies_to: GET /api/v1/admin/reconciliation, 모듈 함수 reconciliation_status()
    trigger: 조회
    logic: >
      정상 수집은 KST 날짜별로 다음을 비교합니다.
      - 원천 쪽: 기존 스키마의 확정 결제 수(status가 COMPLETED 또는 CANCELED이고 paid_at이 있는 결제, paid_at 기준), 환불 기록 수(payment_cancel, canceled_at 기준), 미결제 만료 수(cancel_type=UNPAID_EXPIRED, updated_at 기준)
      - 정산 쪽: 사건 occurredAt 기준의 원천 거래(EVENT) 수, 원천 환불 수, 만료 기록 수
      원천 쪽은 운영 시작 시각이 있으면 그 이후만 셉니다.
      초기 반영은 원천 거래(BACKFILL) 수 + 귀속 확인 건 수입니다. 원천 쪽 대상 수는 운영 시작 시각이 있을 때만 계산하고, 결제 완료 사건(PAYMENT_COMPLETED)이 있는 결제는 뺍니다(U7 BR6.1).
      확인 대기는 OPEN 귀속 확인 건 수입니다.
      미처리는 PENDING 빈틈, EXPIRED 빈틈, OPEN 격리(MALFORMED·CONFLICT·HELD 각각) 수입니다.
      불일치 목록은 원천 쪽과 정산 쪽이 다른 (날짜, 유형)입니다.
    violation: 해당 없음
    source: NFR7
    rationale: >
      계약 1.1절 대사 표. 미처리 사건은 어느 경우에도 빼지 않습니다. 기존 표는 대사에만 읽고 계산에 쓰지 않습니다(ADR-002, ADR-003).
      환불된 결제도 PaymentCompleted 사건이 있으므로 CANCELED를 함께 셉니다(리뷰 1차 지적).
      만료 시각은 별도 열이 없어 updated_at을 씁니다. CANCELED는 최종 상태라 이후 갱신되지 않습니다. U6이 만료 시각 열을 두면 그 열로 바꿉니다.
      결제 표 구조는 U5에서 바뀌므로 U5가 이 질의도 함께 고칩니다.
  - id: BR9.2
    statement: 날짜별 집계는 UTC 시각을 KST 날짜로 바꿔 묶습니다.
    category: calculation
    applies_to: 대사
    trigger: 집계
    logic: KST 날짜 D = [D 00:00 KST, D+1 00:00 KST)를 UTC로 바꾼 범위의 시각입니다.
    violation: 해당 없음
    source: NFR7
    rationale: ADR-015, 이슈 #6 시각 기준. KST 자정 직전·직후 사건은 서로 다른 날짜입니다.

  # ---------- BR10: 정산서 쪽 조회 (C9) ----------
  - id: BR10.1
    statement: 정산서 쪽(U10)은 원천 거래와 원천 환불을 모듈 함수로만 조회합니다.
    category: policy
    applies_to: find_source_transactions, find_refunds_since, reconciliation_status
    trigger: 호출
    logic: >
      find_source_transactions(accommodation_id, host_id, checkout_month)는 체크아웃 날짜가 그 달(KST)인 원천 거래와 누적 환불을 돌려줍니다.
      find_refunds_since(position)는 원천 환불 ID > position인 환불을 ID 순으로 돌려줍니다.
      U9는 정산서를 만들지 않습니다.
    violation: 해당 없음
    source: FR22.1, FR14.4
    rationale: C9, unit-of-work U9 경계. 원천 환불 ID는 단조 증가하는 자동 증가 값이라 위치로 쓸 수 있습니다(같은 트랜잭션에서만 쓰기, BR1.1).
```

## 규칙 요약

| 묶음 | 규칙 | 근거 |
|---|---|---|
| BR1 수집·확정 위치 | 직렬 실행, 500건, 대기 빈틈, 확정 위치, 10분 만료, 미해결 빈틈 재조회, 관리자 롤백 확인 | 계약 1.1절, NFR7 |
| BR2 멱등 | eventId 한 번, 모르는 유형 무시, 모르는 스키마 버전 격리 | C2, NFR3 |
| BR3 격리·보류 | 형식 오류 격리(열 범위 포함), 같은 예약 보류, 관리자 재처리·제외, 보류 자동 재시도, 독 사건 격리 | 계약 1.4절 |
| BR4 원천 거래 | 결제 1건 = 원천 거래 1건, 결제 시각 수수료율 고정, 중복·충돌 | FR13.1, FR22.1 |
| BR5 원천 환불 | refundId 1번, 결제 전 환불 보류, 운영 시작 전 환불 충돌, 초과 환불 충돌 | ADR-012, 계약 1.3절 |
| BR6 만료·이력 | 만료는 원천 거래 없음, 상태 이력 저장만 | FR14.4, C2 |
| BR7 초기 반영 | CONFIRMED → 원천 거래, NEEDS_REVIEW → 귀속 확인, 예약 ID 멱등 | FR23.3, ADR-013 |
| BR8 귀속 지정 | 필수 값 지정·제외, 이력, 중복 결제 거부 | FR23.3 |
| BR9 대사 | 네 범주, KST 날짜별 | NFR7, ADR-015 |
| BR10 조회 | U10용 모듈 함수 | C9 |
