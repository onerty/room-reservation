# U10 비즈니스 규칙: 정산서 (u10-settlement-statement)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR11.1, FR11.3, FR14~FR20, FR22, FR23.1, NFR1~NFR7, OQ7)
> - `inception/domain-design/decisions.md`(ADR-007, ADR-011, ADR-012, ADR-014, ADR-015)
> - `inception/domain-design/components.md`(SettlementStatement, PayoutRecord, 정산서 상태)
> - `inception/contract-design/contract-summary.md`(1.1절 확정 전 점검, 1.3절, C7·C8, C9)
> - `functional-design-questions.md`(Q1~Q4, 사람 결정 2026-11-29, 메시지 ec4b1de3: 모두 A)
>
> 대부분의 규칙은 요구사항과 ADR에서 이미 정해졌고, 이 문서는 그것을 시험할 수 있는 단위로 나눕니다. 사람이 정한 정책은 `rationale`에 "사람 결정 Qn"으로, 이 단계가 정한 기본값은 "기본값"으로 적었습니다(project.md Corrections).
> 날짜·월은 KST 달력, 시각은 UTC입니다(ADR-015). 금액은 정수 원이고, 부동소수점을 쓰지 않습니다(NFR2).

```yaml
rules:
  # ---------- BR1: 정산 대상 (FR14, FR23.1) ----------
  - id: BR1.1
    statement: 정산서는 (숙소, 귀속 호스트, 대상 월)로 유일합니다. 귀속 호스트는 원천 거래의 호스트 ID입니다.
    category: constraint
    applies_to: 초안 생성
    trigger: 원천 거래를 정산서에 묶을 때
    logic: 원천 거래의 (accommodationId, hostId, checkOutDate가 속한 월)이 정산서 키입니다. 숙소의 현재 소유자는 보지 않습니다.
    violation: 같은 키의 정산서를 두 번 만들지 않습니다(유일 제약, 충돌하면 기존 정산서를 씀).
    source: FR14.1
    rationale: ADR-011. 소유가 바뀐 달에는 같은 숙소에 호스트별 정산서가 나뉩니다.
  - id: BR1.2
    statement: M월 정산 대상은 체크아웃 날짜가 M월이고 M이 운영 시작 월 이후인 원천 거래입니다.
    category: policy
    applies_to: 초안 생성, 확정 후 반영
    trigger: 대상 선정
    logic: >
      원천 거래(U9)는 결제가 완료된 적이 있는 예약만 있으므로(미결제 만료·실패 시도는 원천 거래가 없음, FR14.4) 원천 거래 전체가 후보입니다.
      origin(EVENT, BACKFILL, ADMIN)은 가리지 않습니다. 운영 시작 시각(SETTLEMENT_OPERATION_STARTED_AT)이 있으면 그 시각의 KST 월보다 이른 달은 대상이 아닙니다.
    violation: 대상 밖 원천 거래는 정산 항목도 조정도 만들지 않습니다.
    source: FR14.2
    rationale: FR14.2, FR14.4, FR23.1. 운영 시작 시각 설정은 U9와 같은 환경 변수를 씁니다.
  - id: BR1.3
    statement: 초안 생성 전에 취소·환불된 거래도 정산 항목에 넣고, 결제와 환불을 함께 적습니다.
    category: policy
    applies_to: 초안 생성
    trigger: 대상 거래에 누적 환불이 있을 때
    logic: 전액 환불이면 수수료 0원, 지급액 0원 항목이 됩니다(BR2.1, BR2.2).
    violation: 해당 없음
    source: FR14.3
    rationale: FR14.3.
  - id: BR1.4
    statement: 원천 거래 하나는 정산 항목으로 많아야 한 번 들어가고, 대상 거래는 반드시 정산 항목이나 늦은 거래 조정 중 한 곳에 한 번 반영됩니다.
    category: constraint
    applies_to: 초안 생성, 확정 후 반영
    trigger: 항목·조정 만들기
    logic: >
      정산 항목은 원천 거래 ID로 유일합니다. 확정된 정산서에 늦게 나타난 대상 거래는 정산 항목이 아니라 LATE_TRANSACTION 조정으로 한 번 반영합니다(BR5.3).
      확정 후 반영 작업은 매 주기 "정산 항목도 늦은 거래 조정(조정 표 또는 PENDING·APPLIED 이월 대기 조정, 원인 키 (TRANSACTION, 원천 거래 ID))도 없는 대상 거래"를 찾아 빠짐없이 처리합니다(BR5.5).
    violation: 같은 거래를 두 번 넣으려 하면 유일 제약으로 거부되고 기존 반영을 유지합니다.
    source: FR14.5
    rationale: FR14.5의 "중복 없음"은 유일 제약으로, "누락 없음"은 확정 후 반영 작업의 미반영 거래 찾기로 지킵니다. 늦은 거래를 조정으로 넣는 것은 사람 결정 Q2(A)입니다.

  # ---------- BR2: 금액 계산 (FR15, NFR2, NFR4) ----------
  - id: BR2.1
    statement: 수수료는 floor((결제 금액 − 누적 환불) × 적용 수수료율)입니다.
    category: calculation
    applies_to: 정산 항목, 환불·늦은 거래 조정
    trigger: 계산
    logic: >
      누적 환불 = 초기 반영 합산 환불(backfilledRefundAmount) + 반영된 원천 환불 합.
      수수료율은 basis points 정수 b(10.50% = 1050)이므로 수수료 = ((결제 − 누적 환불) × b) // 10000(정수 나눗셈, 원 미만 버림)입니다.
    violation: 해당 없음
    source: FR15.1
    rationale: FR15.1, NFR2. 결제 − 누적 환불은 0 이상이므로(U9가 초과 환불을 막음) 버림과 내림이 같습니다.
  - id: BR2.2
    statement: 지급액은 (결제 금액 − 누적 환불) − 수수료입니다.
    category: calculation
    applies_to: 정산 항목, 환불·늦은 거래 조정
    trigger: 계산
    logic: 전액 환불이면 0원입니다. 부분 환불도 같은 식입니다.
    violation: 해당 없음
    source: FR15.2
    rationale: "FR15.2. FR15 계산 예시(10.5%: 100,000 → 10,500·89,500, 33,333 → 3,499·29,834, 전액 환불 → 0·0, 합계 13,999·119,334)를 시험으로 재현합니다."
  - id: BR2.3
    statement: 정산서 합계는 정산 항목 지급액 합 + 조정 금액 합이고, 저장된 합계는 늘 항목에서 다시 계산한 값과 같습니다.
    category: constraint
    applies_to: 정산서
    trigger: 항목·조정이 바뀔 때마다
    logic: >
      lineTotal = Σ 항목 payoutAmount, adjustmentTotal = Σ 조정 amount, totalAmount = lineTotal + adjustmentTotal.
      같은 트랜잭션 안에서 다시 계산해 저장합니다. 점검 함수는 모든 정산서에 대해 Σ결제 − Σ환불 − Σ수수료 + Σ조정 = 합계를 확인하고 불일치 목록을 돌려줍니다.
    violation: 점검에서 불일치가 나오면 결함입니다(시험 실패, 운영에서는 ERROR 로그).
    source: FR15.3
    rationale: FR15.3, NFR4.
  - id: BR2.4
    statement: 확정된 정산서는 저장된 항목·조정·수수료율로 다시 계산하면 같은 금액이 나옵니다.
    category: constraint
    applies_to: 확정 이후 정산서
    trigger: 재계산 점검
    logic: 항목에는 계산 입력(결제, 누적 환불, 수수료율 basis points·버전)을 모두 저장하므로 원천 쪽을 다시 읽지 않고 계산할 수 있습니다.
    violation: 해당 없음
    source: FR17.3
    rationale: FR17.3.

  # ---------- BR3: 초안 생성과 갱신 (FR16) ----------
  - id: BR3.1
    statement: 매월 1일(KST)에 전월분 초안을 만듭니다. 관리자도 끝난 달의 초안 생성을 요청할 수 있습니다.
    category: policy
    applies_to: 정산서 작업
    trigger: 주기 작업이 KST 날짜가 바뀐 것을 볼 때, 관리자 요청
    logic: >
      주기 작업은 "끝난 달 M 중 M ≥ 하한이고 생성 실행 기록이 COMPLETED가 아닌 달"을 이른 달부터 모두 시도합니다. 하한은 운영 시작 월이고, 운영 시작 시각이 없으면 원천 거래의 가장 이른 체크아웃 월입니다.
      한 달의 실행이 실패해도 그다음 달 시도는 계속합니다. 실패한 달은 RUNNING으로 남아 다음 주기에 다시 시도합니다. 이월 대기 조정은 처리 완료 정산서에서만 생기므로 달마다 독립입니다.
      관리자 요청(POST /admin/statements/drafts, targetMonth)은 끝난 달만 받습니다. 지금 달·미래 달·운영 시작 전 달이면 400입니다.
      생성은 대상 거래가 있거나 이월 대기 조정이 있는 (숙소, 호스트)마다 정산서를 만들거나 갱신합니다(BR3.2, BR5.6).
    violation: 끝나지 않은 달은 만들지 않습니다.
    source: FR16.1
    rationale: FR16.1. 관리자 요청 API는 계약 C7에 없는 추가 경로입니다(계약 4절 "추가 변경"). 재생성(FR16.4)과 실패 뒤 재실행(FR16.3)에 씁니다. 기본값.
  - id: BR3.2
    statement: 초안 생성은 멱등입니다. 같은 달을 여러 번 실행해도 한 번 실행한 결과와 같습니다.
    category: constraint
    applies_to: 초안 생성
    trigger: 생성 실행
    logic: >
      정산서마다 한 트랜잭션입니다. 정산서가 없으면 DRAFT로 만들고, DRAFT이면 갱신합니다.
      갱신은 새 대상 거래의 항목을 추가하고, 기존 항목의 누적 환불·수수료·지급액을 다시 계산하고, 아직 반영되지 않은 원천 환불을 그 항목에 반영 기록합니다(RefundReflection).
      계산과 반영 기록은 같은 트랜잭션에서 한 번 읽은 원천 환불 목록으로 합니다. 그래서 반영 기록된 환불과 누적 환불 계산에 들어간 환불이 늘 같습니다.
      바뀐 것이 있을 때만 version을 올립니다. 항목은 지우지 않습니다. 원천 거래와 원천 환불은 추가만 되기 때문입니다.
      이미 확정된 정산서는 건드리지 않고, 그 정산서에 새로 나타난 대상 거래는 BR5.3으로 처리합니다.
    violation: 해당 없음
    source: FR16.2
    rationale: FR16.2, NFR3. 항목을 지우지 않으므로 NFR5(삭제 없음)를 지킵니다.
  - id: BR3.3
    statement: 생성이 도중에 실패해도 다시 실행하면 누락 없이 끝나고, 일부만 만든 정산서가 확정 가능한 상태로 남지 않습니다.
    category: constraint
    applies_to: 초안 생성
    trigger: 실패와 재실행
    logic: >
      정산서 하나의 항목·합계·이력은 한 트랜잭션으로 함께 커밋되므로 정산서는 "전부 반영"이거나 "반영 전"입니다.
      월 실행 기록은 RUNNING으로 시작해 모든 대상이 끝나야 COMPLETED가 됩니다. RUNNING인 달은 다음 주기에 처음부터 다시 실행합니다(BR3.2로 멱등).
      확정은 BR4.2의 최신 확인을 통과해야 하므로, 생성이 덜 끝난 초안도 확정하기 전에 최신 상태가 됩니다.
    violation: 해당 없음
    source: FR16.3
    rationale: FR16.3, NFR3.
  - id: BR3.4
    statement: 초안은 확정 전까지 다시 만들어 최신 취소·환불을 반영할 수 있습니다.
    category: policy
    applies_to: DRAFT 정산서
    trigger: 관리자 재생성 요청, 확정 후 반영 작업이 그 초안의 새 환불·거래를 볼 때
    logic: BR3.2의 갱신을 그 정산서에 적용합니다. 확정 후 반영 작업(BR5.5)도 DRAFT 정산서의 미반영 환불·거래를 보면 같은 갱신을 합니다.
    violation: DRAFT가 아닌 정산서의 재생성 요청은 그 정산서를 바꾸지 않습니다(관리자 단건 요청이면 409 INVALID_STATUS).
    source: FR16.4
    rationale: FR16.4.
  - id: BR3.5
    statement: 정산서의 지급 예정일은 대상 월 다음 달 10일입니다.
    category: calculation
    applies_to: 정산서 생성
    trigger: 생성
    logic: targetMonth가 2026-10이면 payoutDueDate는 2026-11-10입니다.
    violation: 해당 없음
    source: FR17.4
    rationale: FR17.4.

  # ---------- BR4: 확정 (FR17) ----------
  - id: BR4.1
    statement: 관리자만 DRAFT 정산서를 확정하고, 확정하면 합계의 부호로 상태가 정해집니다.
    category: policy
    applies_to: POST /admin/statements/{id}/confirm
    trigger: 확정 요청
    logic: >
      If-Match의 version이 지금 version과 같고 상태가 DRAFT여야 합니다. 합계 > 0이면 PAYOUT_PENDING, < 0이면 RECOVERY_PENDING, = 0이면 NO_ACTION_REQUIRED입니다.
      confirmedAt(DB 시각), confirmedBy(토큰 sub)를 남기고 상태 이력(cause CONFIRMED, 합계, 경고 요약)을 씁니다.
    violation: version 불일치 409 STATEMENT_VERSION_CONFLICT, DRAFT가 아니면 409 INVALID_STATUS, 관리자 아님 401·403.
    source: FR17.1
    rationale: FR17.1, FR19.1, FR19.4(음수도 그대로 확정).
  - id: BR4.2
    statement: 확정할 때 초안이 최신이어야 합니다. 반영되지 않은 대상 거래나 원천 환불이 있으면 확정하지 않습니다.
    category: validation
    applies_to: 확정
    trigger: 확정 요청
    logic: >
      잠근 정산서의 (숙소, 호스트, 월)에 대해 정산 항목이 없는 대상 거래, 또는 그 항목들의 원천 거래에 반영 기록이 없는 원천 환불이 있으면 409 STATEMENT_STALE입니다.
      관리자는 재생성(또는 다음 주기의 자동 갱신) 뒤 바뀐 금액을 보고 다시 확정합니다.
    violation: 409 STATEMENT_STALE
    source: FR17.1
    rationale: >
      기본값. 확정 요청 안에서 자동으로 갱신하면, 관리자가 검토한 금액과 다른 금액이 확정될 수 있습니다. 검토(FR17.1)한 금액만 확정되게 하려고 둡니다.
      확인과 커밋 사이에 들어온 환불은 확정 뒤의 환불로 처리되므로(BR5.2) 빠지지 않습니다.
  - id: BR4.3
    statement: 확정된 정산서의 정산 항목은 바뀌지 않습니다. 이후 변경은 조정 항목으로만 반영합니다.
    category: constraint
    applies_to: DRAFT가 아닌 정산서
    trigger: 모든 변경
    logic: 항목 추가·갱신은 정산서가 DRAFT일 때만 합니다. 확정 뒤에는 조정 추가(BR5)와 상태 전이(BR6)만 있습니다. 확정을 되돌리는 경로는 없습니다.
    violation: 해당 없음(경로가 없음)
    source: FR17.2
    rationale: FR17.2, ADR-007.

  # ---------- BR5: 확정 후 반영 (FR18, Q2) ----------
  - id: BR5.1
    statement: 확정 후 환불·늦은 거래 조정은 원인 키로 한 번만 만듭니다.
    category: constraint
    applies_to: 조정, 이월 대기 조정
    trigger: 조정 만들기
    logic: >
      원인 키는 환불이면 (REFUND, 환불 기록 ID), 늦은 거래면 (TRANSACTION, 원천 거래 ID), 이의면 (DISPUTE, 이의 ID)입니다.
      조정 표와 이월 대기 조정 표 어디에든 같은 키가 있으면 새로 만들지 않고 기존 것을 돌려줍니다. 원천 환불 한 건은 RefundReflection에 한 번만 기록됩니다.
    violation: 해당 없음(멱등)
    source: FR18.4
    rationale: FR18.4, ADR-012. 사건 ID 멱등(U9)과 원인 키 멱등의 이중 보장입니다.
  - id: BR5.2
    statement: 확정된 정산서에 포함된 거래가 환불되면, 환불 한 건마다 "재계산 지급액 − 직전 반영 지급액"의 환불 조정을 만듭니다.
    category: calculation
    applies_to: 확정 후 반영 작업
    trigger: 반영 기록이 없는 원천 환불의 원천 거래가 확정된 정산서의 항목이거나 늦은 거래 조정으로 반영돼 있을 때
    logic: >
      같은 거래의 미반영 환불은 원천 환불 ID 순서로 하나씩 처리합니다.
      직전 반영 지급액은 그 거래의 가장 최근 반영 결과입니다. 그 거래의 REFUND·TRANSACTION 원인 조정 중 가장 최근 것(조정 표와 이월 대기 조정 표를 함께 보고, PENDING 이월 대기 조정도 포함, 같은 원인 키는 한 번만)의 recalculatedPayoutAmount이고, 그런 조정이 없으면 항목 payoutAmount입니다.
      이월 대기 조정이 나중에 붙어 조정 표에 같은 원인 키의 행이 생겨도 값이 같으므로 두 번 세지 않습니다.
      재계산 지급액은 이번 환불까지 포함한 누적 환불로 BR2.1·BR2.2를 다시 계산한 값입니다. 조정에 두 값을 함께 남깁니다.
      붙일 곳은 BR5.4입니다.
    violation: 해당 없음
    source: FR18.3
    rationale: >
      FR18.1, FR18.3, ADR-012. 예시: 결제 100,000원·10%·지급 90,000원, 전액 환불 → −90,000원. 30,000원과 20,000원 부분 환불 → −27,000원, −18,000원.
  - id: BR5.3
    statement: 확정된 정산서의 (숙소, 호스트, 월)에 늦게 나타난 대상 거래는 그 거래의 지급액 전체를 늦은 거래 조정 하나로 반영합니다.
    category: policy
    applies_to: 확정 후 반영 작업
    trigger: 정산 항목도 늦은 거래 조정도 없는 대상 거래의 (숙소, 호스트, 월) 정산서가 DRAFT가 아닐 때
    logic: >
      조정 유형 LATE_TRANSACTION, 원인 키 (TRANSACTION, 원천 거래 ID), 금액 = 그때까지의 누적 환불(초기 반영 합산 + 지금 있는 원천 환불)로 계산한 지급액입니다. 계산과 반영 기록은 같은 트랜잭션에서 한 번 읽은 원천 환불 목록으로 합니다.
      previousPayoutAmount는 0, recalculatedPayoutAmount는 그 지급액입니다. 그때 있던 원천 환불은 이 조정에 반영 기록합니다.
      이후 그 거래의 환불은 BR5.2로 이 금액을 직전 반영 지급액으로 봅니다. 붙일 곳은 BR5.4입니다.
    violation: 해당 없음
    source: FR14.5
    rationale: >
      사람 결정 Q2(A). 확정 항목을 바꾸지 않고(FR17.2) 누락 없이(FR14.5) 반영합니다. 예: 늦게 커밋된 사건, 격리 해결, 귀속 지정, 경고를 넘기고 확정한 뒤 들어온 거래.
      그 달의 정산서가 아직 없으면(그 숙소·호스트의 그 달 첫 거래) 늦은 거래가 아니라 BR5.5에 따라 초안을 만듭니다.
  - id: BR5.4
    statement: 조정은 원인 정산서가 처리 전이면 그 정산서에, 처리가 끝났으면 같은 (숙소, 호스트)의 다음 처리 전 정산서에 붙이고, 없으면 이월 대기로 둡니다.
    category: policy
    applies_to: 환불 조정, 늦은 거래 조정
    trigger: 조정을 붙일 때
    logic: >
      원인 정산서 = 그 거래의 (숙소, 호스트, 체크아웃 월) 정산서입니다.
      붙일 정산서는 행을 잠근 뒤 상태를 다시 읽어 정합니다. 잠그기 전에 읽은 상태와 다르면(예: 그 사이 지급 완료 기록) 잠근 뒤의 상태로 다시 판단합니다.
      원인 정산서가 PAYOUT_PENDING·RECOVERY_PENDING·NO_ACTION_REQUIRED이면 그 정산서에 붙입니다(유형 REFUND 또는 LATE_TRANSACTION).
      PAID·RECOVERED이면, 같은 (숙소, 호스트)에서 대상 월이 원인 정산서보다 늦고 상태가 DRAFT·PAYOUT_PENDING·RECOVERY_PENDING·NO_ACTION_REQUIRED인 정산서 중 가장 이른 것에 유형 CARRYOVER로 붙입니다(originStatementId = 원인 정산서).
      그런 정산서가 없으면 이월 대기 조정(PENDING)으로 저장합니다.
    violation: 해당 없음
    source: FR18.2
    rationale: FR18.2, ADR-014. 원인 정산서가 DRAFT인 경우는 조정이 아니라 초안 갱신(BR3.4)입니다.
  - id: BR5.5
    statement: 확정 후 반영 작업은 주기적으로 미반영 원천 환불과 미반영 대상 거래를 모두 찾아 처리합니다.
    category: policy
    applies_to: 정산서 작업
    trigger: 주기(기본 5분), 초안 생성 끝
    logic: >
      (1) 반영 기록이 없는 원천 환불, (2) 정산 항목도 늦은 거래 조정도 없는 대상 거래(BR1.2)를 찾습니다. 늦은 거래 조정은 조정 표와 이월 대기 조정 표(PENDING·APPLIED) 어느 쪽에 있어도 반영된 것으로 봅니다.
      거래의 (숙소, 호스트, 월) 정산서가 DRAFT이면 초안 갱신(BR3.4), 확정 이후면 BR5.2·BR5.3, 정산서가 없고 그 달의 생성 실행이 COMPLETED이면 BR3.2로 그 (숙소, 호스트)의 초안을 만듭니다.
      생성 실행이 아직 없는 달의 거래·환불은 건드리지 않습니다(그 달 초안 생성 때 들어감).
      정산서마다 한 트랜잭션이고, 한 정산서의 실패는 그 정산서만 롤백하고 다음 정산서를 계속합니다.
    violation: 해당 없음
    source: FR18.1
    rationale: FR18.1, FR14.5, NFR3. 계약 C9의 find_refunds_since(위치) 대신 "반영 기록 없음"으로 찾습니다. 위치가 없어도 빠짐없고 다시 실행해도 같습니다. 기본값(주기 5분).
  - id: BR5.6
    statement: 다음 달 초안 생성 때 이월 대기 조정을 그 (숙소, 호스트)의 정산서에 붙이고, 대상 거래가 없으면 조정만 있는 정산서를 만듭니다.
    category: policy
    applies_to: 초안 생성
    trigger: M월 생성 실행
    logic: >
      원인 정산서의 대상 월이 M보다 이른 PENDING 이월 대기 조정마다, (숙소, 호스트, M) 정산서를 만들거나 찾아 CARRYOVER 조정으로 붙이고 APPLIED로 바꿉니다.
      대상 거래가 없으면 정산서는 조정만 가집니다. 합계가 음수면 확정 때 회수 대기가 됩니다. 숙소 운영 종료·호스트 탈퇴도 같습니다.
      주기 작업이 그 달 생성 실행 뒤에 생긴 이월 대기 조정을 보면, 가장 이른 처리 전 정산서가 생길 때까지 기다립니다. 다음 달 생성 때 붙습니다.
    violation: 해당 없음
    source: FR18.5
    rationale: "FR18.5, ADR-014, AS3(대상도 조정도 없으면 정산서 없음). 예: 10월 지급 완료, 11월 거래 없음, 10월 예약 11월 전액 환불 → 11월 정산서 −90,000원 하나, 확정 시 회수 대기."

  # ---------- BR6: 상태 전이와 지급·회수 기록 (FR19) ----------
  - id: BR6.1
    statement: 처리 전 상태(PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED)에서 조정으로 합계의 부호가 바뀌면 부호에 맞는 상태로 바뀝니다.
    category: policy
    applies_to: 조정 추가
    trigger: 처리 전 정산서에 조정이 붙을 때
    logic: 조정 후 합계 > 0이면 PAYOUT_PENDING, < 0이면 RECOVERY_PENDING, = 0이면 NO_ACTION_REQUIRED입니다. 상태가 바뀌면 이력(cause ADJUSTED, 원인 키)을 남깁니다. DRAFT에 붙은 조정은 상태를 바꾸지 않습니다.
    violation: 해당 없음
    source: FR19.1
    rationale: "FR19.1, ADR-014. 예: PAYOUT_PENDING 50,000원 + (−50,000) → NO_ACTION_REQUIRED, 다시 + (−10,000) → RECOVERY_PENDING."
  - id: BR6.2
    statement: 지급 완료는 PAYOUT_PENDING에서만, 회수 완료는 RECOVERY_PENDING에서만 관리자가 기록하고, 정산서마다 한 번만 기록합니다.
    category: validation
    applies_to: POST /admin/statements/{id}/payout-records
    trigger: 기록 요청
    logic: >
      If-Match version이 같고, recordType PAID는 PAYOUT_PENDING, RECOVERED는 RECOVERY_PENDING이어야 합니다.
      같은 트랜잭션에서 PayoutRecord(processedAmount = 지금 합계, recordedAt = DB 시각, recordedBy = sub, memo)를 만들고, 상태를 PAID 또는 RECOVERED로 바꾸고, 이력(cause PAID·RECOVERED)을 남깁니다.
    violation: version 불일치 409 STATEMENT_VERSION_CONFLICT, 상태가 맞지 않으면 409 INVALID_STATUS, 이미 기록됨 409 INVALID_STATUS.
    source: FR19.2
    rationale: FR19.2, FR19.5, ADR-014. 실제 송금은 하지 않습니다.
  - id: BR6.3
    statement: 정산서의 모든 상태 변경은 변경 전후 상태, 시각, 수행자, 그때 합계와 함께 이력으로 남깁니다.
    category: constraint
    applies_to: 정산서
    trigger: 생성, 확정, 부호 전이, 완료 기록
    logic: 상태를 바꾸는 트랜잭션 안에서 이력 행을 씁니다. 이력은 고치거나 지우지 않습니다.
    violation: 해당 없음
    source: FR19.3
    rationale: FR19.3, ADR-014 보안.
  - id: BR6.4
    statement: 합계가 음수인 정산서는 0원으로 바꾸거나 이월하지 않고 음수 그대로 확정해 회수 대기로 둡니다.
    category: policy
    applies_to: 확정
    trigger: 합계 < 0
    logic: BR4.1의 부호 규칙 그대로입니다.
    violation: 해당 없음
    source: FR19.4
    rationale: "FR19.4. 예: 항목 합계 30,000원 + 이월 조정 −90,000원 → −60,000원, 확정 시 RECOVERY_PENDING."
  - id: BR6.5
    statement: 완료 기록과 조정 추가가 같은 정산서에 동시에 오면 하나만 먼저 반영되고, 나중 처리는 바뀐 상태로 다시 판단합니다.
    category: constraint
    applies_to: 정산서 변경
    trigger: 동시 요청
    logic: >
      모든 변경은 정산서 행을 잠근 뒤 상태를 다시 읽고 판단합니다. 지급 완료가 먼저면, 나중의 환불 조정은 BR5.4에 따라 다음 정산서로 갑니다.
      조정이 먼저면 version이 바뀌므로, 이전 version을 가진 지급 기록 요청은 409를 받고 관리자가 바뀐 합계를 보고 다시 요청합니다. 처리 중 상태는 없습니다.
    violation: 409 STATEMENT_VERSION_CONFLICT(API 요청)
    source: FR19.5
    rationale: FR19.5, ADR-014.

  # ---------- BR7: 조회와 권한 (FR11, FR20, FR22, Q4) ----------
  - id: BR7.1
    statement: 운영자는 귀속 호스트가 자기인 확정 이후 정산서만 봅니다. 다른 호스트의 정산서나 초안은 없는 것처럼 404입니다.
    category: authorization
    applies_to: GET /host/statements, GET /host/statements/{id}
    trigger: 호스트 조회
    logic: 토큰 typ=HOST의 hostId와 정산서 hostId가 같고 상태가 DRAFT가 아니어야 합니다. 숙소의 현재 소유자는 보지 않습니다.
    violation: 404 NOT_FOUND(목록에서는 빠짐). 토큰 없음 401, HOST가 아니면 403.
    source: FR11.1
    rationale: FR11.1, FR11.3, FR20.3, 계약 공통 규칙(403이 아니라 404).
  - id: BR7.2
    statement: 운영자 목록은 숙소, 대상 월, 합계, 상태, 지급 예정일을 보여 주고, 상세는 정산 항목과 조정 항목을 보여 줍니다.
    category: policy
    applies_to: 호스트 조회
    trigger: 조회
    logic: 목록은 대상 월 내림차순입니다. 상세 항목은 예약, 체크아웃 날짜, 결제 금액, 환불 금액, 적용 수수료율, 수수료, 지급액, 조정은 유형·사유·금액·원인입니다.
    violation: 해당 없음
    source: FR20.1
    rationale: FR20.1, FR20.2.
  - id: BR7.3
    statement: 정산 항목과 조정 항목은 원천 거래와 수수료율 버전까지 근거를 보여 줍니다.
    category: policy
    applies_to: 관리자·호스트 상세
    trigger: 조회
    logic: >
      항목: 원천 거래 ID, 예약 ID, 결제 ID, 반영된 원천 환불(환불 기록 ID·금액·시각) 목록, 수수료율 버전 ID와 값.
      조정: 원인 유형·ID, 원천 거래 ID, 직전·재계산 지급액, 원인 정산서.
    violation: 해당 없음
    source: FR22.1
    rationale: FR22.1, FR22.2.
  - id: BR7.4
    statement: 초기 반영 합산 환불이 있는 항목은 환불 합계에 그 금액을 넣고, 내역으로 합산 금액과 원천 환불 목록을 따로 보여 줍니다.
    category: policy
    applies_to: 항목 표시
    trigger: 조회
    logic: >
      refundAmountTotal = backfilledRefundAmount + Σ 반영된 원천 환불. 응답의 환불 내역에 backfilledRefundAmount("운영 시작 전 환불 합산")와 원천 환불 목록을 함께 줍니다.
      합산 부분의 근거는 원천 거래(origin BACKFILL)입니다. 관리자·운영자 응답이 같습니다.
    violation: 해당 없음
    source: FR22.2
    rationale: 사람 결정 Q4(A). 계산은 BR2.1 그대로입니다(계약 1.3절).
  - id: BR7.5
    statement: 관리자는 모든 정산서를 대상 월·상태로 조회하고, 상세에서 대사 경고와 기한 초과 여부를 봅니다.
    category: authorization
    applies_to: GET /admin/statements, GET /admin/statements/{id}
    trigger: 관리자 조회
    logic: ADMIN 토큰만 받습니다. 상세에는 BR8의 경고(관련·전역)와 BR9.1의 기한 초과 표시가 들어갑니다.
    violation: 401, 403
    source: FR17.1
    rationale: FR11.2, FR17.1, 계약 C7.

  # ---------- BR8: 확정 전 대사 점검 (NFR7, Q1) ----------
  - id: BR8.1
    statement: 초안 생성 실행과 확정 요청 때 대사 결과를 조회해 경고를 만듭니다.
    category: policy
    applies_to: 초안 생성, 확정, 관리자 상세
    trigger: 실행·요청
    logic: >
      U9 reconciliation_status()와 격리 사건·귀속 확인 목록을 읽습니다. 생성 실행은 전역 경고 건수를 로그와 실행 기록에 남기고 막지 않습니다.
    violation: 해당 없음
    source: FR17.1
    rationale: NFR7, 계약 1.1절 확정 전 점검.
  - id: BR8.2
    statement: 경고는 관련 경고와 전역 경고로 나눕니다.
    category: calculation
    applies_to: 경고
    trigger: 경고 만들기
    logic: >
      관련 경고: 숙소가 그 정산서의 숙소이고 호스트가 그 정산서의 호스트로 판단되는 미해결 격리 사건(MALFORMED·CONFLICT·HELD), 그리고 그 숙소의 미해결 귀속 확인 건입니다.
      숙소·호스트는 사건 본문의 accommodationId·hostId, 없으면 예약 ID로 찾은 원천 거래에서 판단합니다.
      전역 경고: 대기·만료 빈틈, 날짜별 불일치, 숙소를 판단할 수 없는 격리 사건·귀속 확인 건입니다.
      경고에는 유형, 건수, 관련 ID(사건 ID·순번·확인 건 ID)만 담고 사건 본문은 담지 않습니다.
    violation: 해당 없음
    source: FR17.1
    rationale: 사람 결정 Q1(A)의 구분. 계약 1.1절 "해당 정산서의 숙소·호스트와 관련되는지".
  - id: BR8.3
    statement: 관련 경고가 있으면 기본으로 확정을 막고, 관리자가 사유를 넣으면 확정합니다. 전역 경고는 막지 않습니다.
    category: validation
    applies_to: 확정
    trigger: 확정 요청
    logic: >
      관련 경고가 1건 이상이고 요청에 overrideReason(1~500자)이 없으면 409 RECONCILIATION_WARNING(경고 목록 포함)입니다.
      사유가 있으면 확정하고, confirmOverrideReason과 이력(reason, warnings 요약)에 남깁니다. 전역 경고는 이력의 warnings 요약에만 남깁니다.
      확정 뒤 반영되는 거래·환불은 BR5로 들어가므로 빠지지 않습니다.
    violation: 409 RECONCILIATION_WARNING
    source: FR17.1
    rationale: 사람 결정 Q1(A).

  # ---------- BR9: 확정 기한 (OQ7, Q3) ----------
  - id: BR9.1
    statement: 지급 예정일(KST) 0시가 지나도록 DRAFT인 정산서는 기한 초과로 표시하고, 자동으로 확정하지 않습니다.
    category: policy
    applies_to: DRAFT 정산서
    trigger: 조회, 주기 작업
    logic: >
      overdue = (status = DRAFT) 그리고 (오늘 KST 날짜 ≥ payoutDueDate). 관리자 목록·상세 응답에 overdue를 넣고, 목록은 overdue로 거를 수 있습니다.
      주기 작업은 기한 초과 초안이 있으면 그 건수를 WARN 한 줄로 남깁니다. 지급 예정일은 바꾸지 않고, 확정은 계속 할 수 있습니다.
    violation: 해당 없음
    source: FR17.1
    rationale: 사람 결정 Q3(A). 금전 의무를 사람 확인 없이 확정하지 않습니다.

  # ---------- BR10: 다른 단위가 쓰는 정산서 기능 (C9, U11) ----------
  - id: BR10.1
    statement: 이의 승인 조정은 그 정산서가 처리 전일 때만 붙이고, 원인 키 (DISPUTE, 이의 ID)로 한 번만 만듭니다.
    category: constraint
    applies_to: add_adjustment(statement_id, DISPUTE, …) (U11이 부름)
    trigger: U11 이의 승인
    logic: >
      정산서를 잠그고 상태가 PAYOUT_PENDING·RECOVERY_PENDING·NO_ACTION_REQUIRED인지 확인합니다. 맞으면 조정(유형 DISPUTE, 금액·사유·관리자)을 붙이고 BR6.1을 적용합니다.
      같은 키가 이미 있으면 기존 조정을 돌려줍니다. 처리 완료·DRAFT이면 예외(STATEMENT_ALREADY_PROCESSED 또는 INVALID_STATUS)로 거부합니다. 이월하지 않습니다.
    violation: 예외. U11이 409로 바꿉니다.
    source: FR19.1
    rationale: 계약 C9, FR21.1(승인 시점에 처리가 끝났으면 거부), ADR-014. U10은 함수와 시험만 만들고, 이의 API는 U11입니다.
  - id: BR10.2
    statement: 다른 단위는 정산서 상태와 합계를 읽기 함수로만 봅니다.
    category: constraint
    applies_to: get_statement_state(statement_id)
    trigger: U11 조회
    logic: (id, accommodationId, hostId, targetMonth, status, totalAmount, version)을 돌려줍니다.
    violation: 없으면 None
    source: FR21.1
    rationale: 계약 C9.
```

## 규칙 요약

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 정산 대상 | BR1.1~BR1.4 | (숙소, 귀속 호스트, 월) 단위, 체크아웃 월·운영 시작 월, 취소 거래도 0원 항목, 거래마다 정확히 한 번 |
| BR2 금액 | BR2.1~BR2.4 | 정수 basis points로 버림, 지급액 = 순결제 − 수수료, 합계 = 항목 + 조정, 확정 후 재계산 동일 |
| BR3 초안 | BR3.1~BR3.5 | 매월 1일 전월분과 관리자 요청, 멱등 갱신(지우지 않음), 실패 뒤 재실행, 재생성, 지급 예정일 다음 달 10일 |
| BR4 확정 | BR4.1~BR4.3 | 관리자·If-Match, 부호로 상태, 최신이 아니면 409 STATEMENT_STALE, 확정 후 항목 불변 |
| BR5 확정 후 반영 | BR5.1~BR5.6 | 원인 키 한 번, 환불 조정 = 재계산 − 직전, 늦은 거래 조정(Q2), 처리 전 정산서 → 다음 처리 전 정산서 → 이월 대기, 주기 작업, 조정만 있는 정산서 |
| BR6 상태·지급 | BR6.1~BR6.5 | 부호 전이, 지급·회수 완료 한 번, 이력, 음수 그대로, 동시 요청은 잠금과 version |
| BR7 조회 | BR7.1~BR7.5 | 귀속 호스트·확정 이후만(아니면 404), 목록·상세 필드, 근거, 합산 환불 내역(Q4), 관리자 조회 |
| BR8 대사 점검 | BR8.1~BR8.3 | 생성·확정 때 조회, 관련·전역 구분, 관련 경고는 사유로만 넘김(Q1) |
| BR9 기한 | BR9.1 | 기한 초과 표시와 WARN, 자동 확정 없음(Q3) |
| BR10 다른 단위 | BR10.1~BR10.2 | 이의 조정은 처리 전 정산서에만, 상태 읽기 함수 |
