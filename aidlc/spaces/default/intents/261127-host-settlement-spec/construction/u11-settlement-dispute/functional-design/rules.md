# U11 비즈니스 규칙: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR21.1~FR21.4, FR17.2, FR20.3, FR22.1, NFR3, NFR4, NFR6)
> - `inception/domain-design/decisions.md`(지급 기록·이의 경합, 조정 원인 유일성)
> - `inception/contract-design/contract-summary.md`(C7, C8, C9)
> - U10 Functional Design(이의 조정 규칙 `add_adjustment`, 정산서 상태)
>
> 이 단계에서 사람에게 묻지 않았습니다. 정책은 요구사항과 계약으로 정해지고, 나머지는 바꾸기 쉬운 기본값이라 근거만 남깁니다(project.md Corrections). `rationale`에 "기본값"으로 적었습니다.

```yaml
rules:
  # ---------- BR1: 이의 제기 (POST /host/statements/{id}/disputes) ----------
  - id: BR1.1
    statement: 이의는 인증된 호스트가 자기에게 귀속된 정산서에만 낼 수 있습니다.
    category: authorization
    applies_to: POST /host/statements/{id}/disputes
    trigger: 이의 제기 요청
    logic: "토큰이 HOST가 아니면 403입니다. 정산서가 없거나, 귀속 호스트가 토큰의 호스트가 아니거나, 초안이면 404입니다(남의 정산서·초안의 존재를 드러내지 않음, U10 호스트 상세와 같음)."
    violation: 401, 403, 404
    source: FR21.1
    rationale: FR21.1, FR20.3, U10 호스트 조회 규칙.
  - id: BR1.2
    statement: 확정 후 처리되지 않은 정산서(PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED)에만 이의를 낼 수 있습니다.
    category: validation
    applies_to: 이의 제기
    trigger: 이의 제기 요청
    logic: "정산서 행을 잠가 읽고 상태를 봅니다. PAID·RECOVERED이면 409 DISPUTE_NOT_ALLOWED입니다."
    violation: 409 DISPUTE_NOT_ALLOWED
    source: FR21.1
    rationale: FR21.1. 계약 C8의 "409 이의 제기 불가 상태"입니다.
  - id: BR1.3
    statement: 이의 내용은 1~2,000자이고 공백만은 안 됩니다.
    category: validation
    applies_to: 요청 본문 content
    trigger: 이의 제기 요청
    logic: "앞뒤 공백을 뺀 길이가 0이면 400입니다. 받은 원문의 길이(문자 수)가 2,000자를 넘으면 400입니다. 저장은 받은 원문 그대로 하므로 열 길이(2,000자)를 넘지 않습니다."
    violation: 400
    source: FR21.1
    rationale: 계약 C8 maxLength 2000. 기본값.
  - id: BR1.4
    statement: 한 정산서에 열린(SUBMITTED) 이의는 하나뿐입니다.
    category: constraint
    applies_to: 이의 제기
    trigger: 이의 제기 요청
    logic: "정산서 행을 잠근 상태에서 같은 정산서의 SUBMITTED 이의가 있으면 409 DISPUTE_ALREADY_OPEN입니다. 결정된 뒤에는 다시 낼 수 있습니다."
    violation: 409 DISPUTE_ALREADY_OPEN
    source: FR21.1
    rationale: 같은 정산서에 같은 이의가 여러 번 쌓여 관리자가 중복 조정을 하는 일을 막습니다. 바꾸기 쉬운 기본값(계약 C8 409에 사유 하나 추가).
  - id: BR1.5
    statement: 접수하면 SUBMITTED 이의와 접수 이력이 한 트랜잭션에 남습니다.
    category: constraint
    applies_to: 이의 제기
    trigger: 검사 통과
    logic: "201과 {id, statementId, status, submittedAt}를 돌려줍니다."
    violation: 해당 없음
    source: FR21.4
    rationale: FR21.4.

  # ---------- BR2: 결정 (POST /admin/disputes/{id}/decision) ----------
  - id: BR2.1
    statement: 결정은 관리자만 하고, 승인·반려 모두 사유가 필요합니다.
    category: authorization
    applies_to: POST /admin/disputes/{id}/decision
    trigger: 결정 요청
    logic: "토큰이 ADMIN이 아니면 403입니다. decision은 APPROVE·REJECT입니다. reason은 공백만이 아닌 1~500자입니다. 이의가 없으면 404입니다."
    violation: 401, 403, 400, 404
    source: FR21.2
    rationale: FR21.2, 계약 C7(reason 필수). 500자는 U10 조정 사유 열 길이. 기본값.
  - id: BR2.2
    statement: 승인에는 0이 아닌 정수 조정 금액이 필요하고, 반려에는 금액이 없어야 합니다.
    category: validation
    applies_to: 결정 요청 본문
    trigger: 결정 요청
    logic: "APPROVE에 adjustmentAmount가 없거나 0이거나 정수가 아니면 400입니다. 양수는 호스트에게 더 지급, 음수는 덜 지급(회수)입니다. 절댓값은 2^31−1 이하입니다. REJECT에 adjustmentAmount가 있으면 400입니다."
    violation: 400
    source: FR21.3
    rationale: FR21.3, 계약 C7. 0원 승인은 반려와 구별되지 않으므로 받지 않습니다. 부호 제한을 두지 않는 것은 FR19.4(음수 합계 → 회수 대기)와 맞습니다. 기본값.
  - id: BR2.3
    statement: 결정은 SUBMITTED 이의에 한 번만 할 수 있습니다.
    category: constraint
    applies_to: 결정
    trigger: 결정 요청
    logic: "이의 행을 잠가 읽고, SUBMITTED가 아니면 409 DISPUTE_ALREADY_DECIDED이고 아무것도 바꾸지 않습니다."
    violation: 409 DISPUTE_ALREADY_DECIDED
    source: FR21.2
    rationale: 같은 이의로 조정이 두 번 생기지 않게 합니다(U10 원인 유일 키와 이중 방어). 기본값.
  - id: BR2.4
    statement: 승인하면 U10 `add_adjustment`로 그 정산서에 DISPUTE 조정을 붙이고, 이의를 APPROVED로 바꿉니다. 둘은 같은 트랜잭션입니다.
    category: constraint
    applies_to: 승인
    trigger: APPROVE
    logic: "add_adjustment(statement_id, source_type='DISPUTE', source_id=이의 ID, amount, reason, actor)를 부릅니다. U10이 정산서 행을 잠그고 합계·상태를 다시 계산합니다(부호 기반 상태 전이, FR19.1). 이의에 조정 ID·금액·결정 필드를 채우고 이력을 남깁니다."
    violation: 해당 없음
    source: FR21.3
    rationale: FR21.3, C9, U10 이의 조정 규칙. 조정의 실제 반영과 트랜잭션 규칙은 U10 소유입니다.
  - id: BR2.5
    statement: 승인 시점에 정산서가 이미 처리 완료(PAID·RECOVERED)이면 승인을 거부합니다.
    category: validation
    applies_to: 승인
    trigger: APPROVE
    logic: "U10 add_adjustment가 StatementAlreadyProcessed를 내면 409 STATEMENT_ALREADY_PROCESSED이고 전부 되돌립니다. 이의는 SUBMITTED로 남고, 관리자는 반려할 수 있습니다. add_adjustment가 내는 그 밖의 오류(정산서 없음, 확정 전 상태)는 U10 오류 코드와 상태 그대로 돌려주고 전부 되돌립니다. 이의를 낼 때 확정 후 상태만 받으므로 정상 흐름에서는 나오지 않습니다."
    violation: 409 STATEMENT_ALREADY_PROCESSED
    source: FR21.1
    rationale: FR21.1 "이의 승인 시점에 이미 처리가 끝났다면 승인도 거부", 계약 C7 409. 이의를 자동 반려하지 않는 것은 반려 사유를 사람이 남기게 하려는 기본값입니다.
  - id: BR2.6
    statement: 반려하면 이의를 REJECTED로 바꾸고 사유와 이력을 남깁니다. 정산서는 바뀌지 않습니다.
    category: constraint
    applies_to: 반려
    trigger: REJECT
    logic: "정산서 상태와 관계없이 반려할 수 있습니다(처리 완료 뒤에도)."
    violation: 해당 없음
    source: FR21.2
    rationale: FR21.2.

  # ---------- BR3: 동시성·정합성 (NFR3, NFR4) ----------
  - id: BR3.1
    statement: 잠금 순서는 이의 행 → 정산서 행입니다.
    category: constraint
    applies_to: 결정
    trigger: 결정 요청
    logic: "결정은 이의 행을 먼저 잠그고, 승인이면 U10이 정산서 행을 잠급니다. 이의 제기는 정산서 행만 잠그고 이의 행은 잠그지 않으며(새 행 추가), 지급 기록·반영 작업도 정산서 행만 잠급니다. 그래서 순환이 없습니다."
    violation: 409(동시 결정은 잠금으로 차례 처리, 나중 요청은 BR2.3)
    source: NFR3
    rationale: U10 scalability-design의 "한 트랜잭션 = 정산서 행 하나"와 맞습니다.
  - id: BR3.2
    statement: 승인된 이의와 DISPUTE 조정은 1:1입니다.
    category: constraint
    applies_to: 정합성 점검
    trigger: 점검 실행
    logic: "APPROVED 이의마다 원인이 (DISPUTE, 이의 ID)인 조정이 정확히 하나 있고, 금액과 정산서 ID가 이의와 같습니다. DISPUTE 조정마다 APPROVED 이의가 있습니다. 어긋나면 점검 결과에 남깁니다. 이 점검은 U11 패키지의 별도 함수이고 U11 DB 시험 끝마다 실행됩니다. U10 자동 점검·반영 작업에는 넣지 않습니다(U10 시험은 이의 행 없이 DISPUTE 조정을 만들고, U10이 U11을 부르면 순환 의존이 생김, NFR 리뷰 1차)."
    violation: 점검 실패
    source: NFR4
    rationale: U10 정합성 점검(NFR4)에 이의 쪽 불변식을 더합니다.

  # ---------- BR4: 조회 (GET /admin/disputes) ----------
  - id: BR4.1
    statement: 관리자는 이의 목록을 상태별로 접수순으로 볼 수 있습니다.
    category: constraint
    applies_to: GET /admin/disputes
    trigger: 목록 요청
    logic: "필터 status(선택)·statementId(선택), 접수 시각·ID 순, U10 목록과 같은 limit·offset. 각 행은 이의 ID, 정산서 ID, 호스트 ID, 숙소 ID, 대상 월, 정산서 상태, 내용, 이의 상태, 결정 사유·금액·조정 ID, 접수·결정 시각, 결정자입니다."
    violation: 400(잘못된 필터)
    source: FR21.2
    rationale: 계약 C7. 이력 조회(FR21.4)는 목록 행의 결정 필드와 이력 표로 충분합니다. 기본값.
```

## 규칙 요약

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 이의 제기 | BR1.1~BR1.5 | 자기 정산서만(남의 것·초안 404), 처리 전 상태만, 1~2,000자, 열린 이의 하나, 접수 이력 |
| BR2 결정 | BR2.1~BR2.6 | 관리자, 사유 필수, 승인 금액 0 아님(부호 있음), 한 번만, 승인은 U10 조정과 같은 트랜잭션, 처리 완료면 승인 409, 반려는 언제나 |
| BR3 동시성·정합성 | BR3.1~BR3.2 | 이의 → 정산서 잠금 순서, 승인 이의와 조정 1:1 |
| BR4 조회 | BR4.1 | 관리자 목록(상태·정산서 필터) |
