# U10 기능 명세: 정산서 (u10-settlement-statement)

> 흐름과 상태 기계의 기준 문서입니다. 데이터 모양은 `entities.md`, 판단 규칙은 `rules.md`의 YAML이 기준이고, 아래 9·10절은 거기서 옮긴 보기입니다.
> 사용자 스토리 단계는 실행하지 않았으므로 요구사항(FR)과 업무 규칙(BR)으로 추적합니다.

## 1. 범위

- 이 단위가 만드는 것
  - (숙소, 귀속 호스트, 월) 정산서의 초안 생성·갱신, 금액 계산, 확정, 부호 기반 상태 전이(FR14~FR17, FR19.1)
  - 확정 후 환불 조정, 늦게 발견된 거래 조정(사람 결정 Q2), 이월 대기 조정과 조정만 있는 정산서(FR18)
  - 지급·회수 완료 기록(FR19.2~FR19.5)
  - 관리자·운영자 조회 API와 정산 근거(FR20, FR22, 계약 C7·C8)
  - 확정 전 대사 점검(사람 결정 Q1)과 확정 기한 초과 표시(사람 결정 Q3)
  - U11이 부를 조정 추가·상태 조회 함수(계약 C9)
- 이 단위가 만들지 않는 것
  - 이의 제기 API(U11)
  - 원천 거래 수집(U9)
  - 실제 결제·환불·만료 사건(U5·U6). 이 단위는 U5·U6보다 먼저 만들어지므로 시험용 원천 거래·원천 환불로 검증합니다(bolt-plan B6).
- 계약 문서(contract-summary C7) 갱신: 2절의 추가 경로·필드·오류 코드는 계약 4절의 "추가 변경"입니다. U11이 알 수 있도록 이 문서 2절을 기준으로 삼고, 계약 문서 반영은 PR에서 Main에 요청합니다(사람의 문서 변경 절차).
- 쓰는 기존 기능
  - U9: 원천 거래·원천 환불 표, `reconciliation_status()`, 격리 사건·귀속 확인 표(읽기)
  - U8: 인증(`require_admin`, 호스트 토큰), 이름 잠금 `settlement_lock`, DB 시각

## 2. API (계약 C7·C8, 추가 경로 포함)

| 경로 | 권한 | 규칙 | 비고 |
|---|---|---|---|
| `GET /api/v1/admin/statements?targetMonth=&status=&overdue=` | ADMIN | BR7.5, BR9.1 | `overdue` 필터는 추가 |
| `GET /api/v1/admin/statements/{id}` | ADMIN | BR7.3~BR7.5, BR8 | 응답에 `reconciliationWarnings`(관련·전역), `overdue` |
| `POST /api/v1/admin/statements/drafts` `{targetMonth}` | ADMIN | BR3.1~BR3.4 | **추가 경로**(계약 4절 추가 변경). 끝난 달의 초안 생성·재생성 |
| `POST /api/v1/admin/statements/{id}/confirm` + `If-Match` | ADMIN | BR4, BR8.3 | 본문 `{overrideReason?}` 추가(선택) |
| `POST /api/v1/admin/statements/{id}/payout-records` + `If-Match` `{recordType, memo?}` | ADMIN | BR6.2 | 201, 처리 금액 = 기록 시점 합계 |
| `GET /api/v1/host/statements` | HOST | BR7.1, BR7.2 | 초안 제외 |
| `GET /api/v1/host/statements/{id}` | HOST | BR7.1~BR7.4 | 남의 것·초안은 404 |

- 응답 공통
  - 금액은 정수 원, 수수료율은 `"10.50"` 문자열, 시각은 UTC `Z`, 날짜는 `YYYY-MM-DD`, 대상 월은 `YYYY-MM`입니다.
  - 응답 헤더 `ETag`에 version을 줍니다.
- 상세 응답에는 계약의 `StatementDetail`에 다음을 더합니다(추가 필드).
  - 항목: `sourceTransactionId`, `appliedRateVersionId`, `refunds`(`backfilledRefundAmount`, `sourceRefunds[{refundId, amount, canceledAt}]`)
  - 조정: `sourceTransactionId`, `previousPayoutAmount`, `recalculatedPayoutAmount`, `originStatementId`, `createdAt`, `createdBy`
  - 관리자 상세만: `statusHistory`, `payoutRecord`, `overdue`
- `adjustmentType` 열거에 `LATE_TRANSACTION`을 더합니다(계약 4절: 소비자는 모르는 값을 무시). `sourceType`은 `REFUND`, `TRANSACTION`, `DISPUTE`입니다.
- 오류 코드(`{code, message}`)

| 코드 | HTTP | 언제 |
|---|---|---|
| `VALIDATION_ERROR` | 400 | 형식 오류, `If-Match` 없음, 끝나지 않은 달·운영 시작 전 달 생성 요청 |
| `NOT_FOUND` | 404 | 없음, 호스트에게 남의 것·초안 |
| `STATEMENT_VERSION_CONFLICT` | 409 | `If-Match` version 불일치 |
| `INVALID_STATUS` | 409 | 그 상태에서 할 수 없는 처리(초안이 아닌데 확정, 상태가 맞지 않는 지급·회수 기록) |
| `STATEMENT_STALE` | 409 | 초안이 최신이 아님(BR4.2) |
| `RECONCILIATION_WARNING` | 409 | 관련 경고가 있는데 사유 없음(BR8.3), 본문에 경고 목록 |
| `STATEMENT_JOBS_BUSY` | 409 | 생성 요청 때 정산서 작업이 실행 중(잠금 대기 초과) |
| `RECONCILIATION_UNAVAILABLE` | 503 | 확정 때 대사 결과를 읽지 못함(6절) |

## 3. 흐름

### 3.1 월 초안 생성 (BR3.1~BR3.3, BR5.6, BR8.1)

1. 이름 잠금 `statement_jobs`를 잡습니다. 대상 월 M의 생성 실행 기록을 RUNNING으로 만들거나(이미 있으면 다시 RUNNING) 시작 시각을 남깁니다.
2. 대상 묶음을 정합니다. 체크아웃 날짜가 M월인 원천 거래의 (숙소, 호스트)와, 원인 정산서의 대상 월이 M보다 이른 PENDING 이월 대기 조정의 (숙소, 호스트)를 합칩니다.
3. 묶음마다 한 트랜잭션으로 처리합니다.
   1. 정산서를 찾거나 DRAFT로 만듭니다. 새로 만들면 지급 예정일(BR3.5)을 넣고, 이력(없음 → DRAFT, CREATED)을 씁니다. 만든 뒤에는 정산서 행을 잠급니다.
   2. 정산서가 DRAFT가 아니면 이 단계에서는 건너뜁니다. 새 거래·환불은 3.3이 처리합니다.
   3. 항목이 없는 대상 거래의 항목을 추가합니다. 그 거래의 원천 환불은 이 항목에 반영 기록합니다.
   4. 기존 항목은 반영 기록이 없는 원천 환불을 반영 기록하고, 누적 환불·수수료·지급액을 다시 계산합니다.
   5. 대기 이월 조정을 CARRYOVER 조정으로 붙이고 APPLIED로 바꿉니다.
   6. 합계를 다시 계산하고, 바뀐 것이 있으면 version을 올립니다.
4. 모든 묶음이 끝나면 실행 기록을 COMPLETED로 바꾸고, 만든·갱신한 정산서 수를 남깁니다. 걸린 시간과 전역 경고 건수를 INFO 한 줄로 남깁니다.
5. 한 묶음이 실패하면 그 묶음만 롤백되고 실행 기록은 RUNNING에 남습니다. ERROR 로그를 남기고, 다음 주기에 같은 달을 다시 실행합니다.

### 3.2 확정 (BR4, BR8)

1. 관리자 토큰을 확인하고, 정산서 행을 잠급니다.
2. `If-Match`가 version과 다르면 409 STATEMENT_VERSION_CONFLICT, DRAFT가 아니면 409 INVALID_STATUS입니다.
3. 최신 확인(BR4.2)을 합니다. 미반영 대상 거래·원천 환불이 있으면 409 STATEMENT_STALE입니다.
4. 대사 경고를 만듭니다(BR8.2). 관련 경고가 있고 `overrideReason`이 없으면 409 RECONCILIATION_WARNING입니다.
5. 합계 부호로 상태를 정하고 확정 정보를 넣고, 이력(CONFIRMED, 합계, 사유, 경고 요약)을 씁니다. version을 올리고 커밋합니다.

### 3.3 확정 후 반영 작업 (BR5)

주기(기본 5분)와 초안 생성 끝에 실행합니다. 이름 잠금 `statement_jobs` 안에서 실행합니다.

1. 반영 기록이 없는 원천 환불과, 항목도 늦은 거래 조정(이월 대기 포함)도 없는 대상 거래를 찾습니다.
2. 거래의 원인 정산서(체크아웃 월)별로 묶습니다.
   - 원인 정산서가 DRAFT: 3.1의 3단계 갱신을 적용합니다.
   - 원인 정산서가 없고 그 달 생성 실행이 COMPLETED: 3.1의 3단계로 그 묶음의 초안을 만듭니다.
   - 원인 정산서가 없고 그 달 생성 실행이 없음·RUNNING: 건너뜁니다(그 달 생성이 넣음).
   - 원인 정산서가 확정 이후: 늦은 거래는 BR5.3, 환불은 BR5.2로 조정을 계산합니다. 원천 거래 하나의 미반영 환불은 원천 환불 ID 순서로 하나씩 처리합니다.
3. 조정을 붙일 정산서를 BR5.4로 정하고, 그 정산서 행을 잠근 트랜잭션에서 다음을 합니다. 잠근 뒤 상태를 다시 읽고, 잠그기 전과 다르면 BR5.4를 잠근 상태로 다시 적용합니다.
   - 직전 반영 지급액은 그 거래의 가장 최근 반영 결과(조정 표·이월 대기 조정 표의 최근 recalculatedPayoutAmount, 없으면 항목 지급액)입니다(BR5.2).
   - 조정을 추가하고, 환불 반영 기록을 남깁니다.
   - 합계를 다시 계산하고, 처리 전 상태면 부호 전이(BR6.1)를 하고 이력을 남깁니다. version을 올립니다.
   - 붙일 정산서가 없으면 같은 트랜잭션에서 이월 대기 조정과 반영 기록만 남깁니다.
4. 기한 초과 초안(BR9.1)이 있으면 건수를 WARN으로 남깁니다. 실행 결과(환불 조정 수, 늦은 거래 조정 수, 이월 수, 갱신한 초안 수)를 INFO 한 줄로 남깁니다.

### 3.4 지급·회수 완료 기록 (BR6.2, BR6.5)

1. 정산서 행을 잠그고 `If-Match`와 상태를 확인합니다.
2. PayoutRecord를 만들고 상태를 PAID 또는 RECOVERED로 바꾸고 이력을 남깁니다. 한 트랜잭션입니다.
3. 3.3이 같은 정산서에 조정을 붙이려고 기다리고 있었다면, 잠금이 풀린 뒤 바뀐 상태(처리 완료)를 보고 다음 정산서로 붙입니다.

### 3.5 다른 단위의 조정 추가 (BR10, U11)

`add_adjustment(statement_id, source_type="DISPUTE", source_id, amount, reason, actor)`는 정산서 행을 잠그고 처리 전 상태일 때만 조정을 붙입니다. 같은 원인 키면 기존 조정을 돌려줍니다. 처리 완료면 예외입니다. 3.3과 같은 트랜잭션 규칙을 씁니다.

## 4. 상태 기계 (FR19.1, BR4.1, BR6)

```mermaid
stateDiagram-v2
    [*] --> DRAFT: 초안 생성
    DRAFT --> DRAFT: 갱신·이월 조정(상태 그대로)
    DRAFT --> PAYOUT_PENDING: 확정, 합계 > 0
    DRAFT --> RECOVERY_PENDING: 확정, 합계 < 0
    DRAFT --> NO_ACTION_REQUIRED: 확정, 합계 = 0
    PAYOUT_PENDING --> RECOVERY_PENDING: 조정 후 합계 < 0
    PAYOUT_PENDING --> NO_ACTION_REQUIRED: 조정 후 합계 = 0
    RECOVERY_PENDING --> PAYOUT_PENDING: 조정 후 합계 > 0
    RECOVERY_PENDING --> NO_ACTION_REQUIRED: 조정 후 합계 = 0
    NO_ACTION_REQUIRED --> PAYOUT_PENDING: 조정 후 합계 > 0
    NO_ACTION_REQUIRED --> RECOVERY_PENDING: 조정 후 합계 < 0
    PAYOUT_PENDING --> PAID: 지급 완료 기록
    RECOVERY_PENDING --> RECOVERED: 회수 완료 기록
    PAID --> [*]
    RECOVERED --> [*]
```

<!-- Text fallback: 초안(DRAFT)은 갱신해도 초안이다. 확정하면 합계가 양수면 PAYOUT_PENDING, 음수면 RECOVERY_PENDING, 0이면 NO_ACTION_REQUIRED가 된다. 이 세 상태는 조정으로 합계 부호가 바뀌면 서로 오간다. PAYOUT_PENDING에서만 PAID, RECOVERY_PENDING에서만 RECOVERED로 간다. PAID·RECOVERED는 끝 상태이고, 그 뒤의 조정은 다음 정산서로 간다. -->

이월 대기 조정: PENDING → APPLIED(다음 정산서에 붙을 때). 되돌리지 않습니다.

## 5. 예시 시나리오 (완료 조건, 시험으로 재현)

| 예시 | 입력 | 기대 결과 | 규칙 |
|---|---|---|---|
| FR15 | 수수료율 10.5%, R1 100,000, R2 33,333, R3 50,000(초안 전 전액 환불) | 수수료 10,500·3,499·0, 지급액 89,500·29,834·0, 합계 결제 183,333·환불 50,000·수수료 13,999·지급 119,334 | BR2.1~BR2.3, BR1.3 |
| FR18.3 전액 | 100,000·10%·지급 90,000, 확정·지급 완료 뒤 전액 환불 | 다음 정산서에 −90,000 CARRYOVER(원인 REFUND) | BR5.2, BR5.4 |
| FR18.3 부분 | 같은 예약, 30,000 → 20,000 부분 환불 | 조정 −27,000(63,000 − 90,000), −18,000(45,000 − 63,000) | BR5.2 |
| FR18.5 | 10월 지급 완료(H1), 11월 거래 없음, 10월 예약 11월 전액 환불 | 11월 생성 때 −90,000 조정 하나뿐인 정산서, 확정 시 RECOVERY_PENDING | BR5.4, BR5.6, BR6.4 |
| FR19.1 | PAYOUT_PENDING 50,000에 −50,000 조정, 이어서 −10,000 | NO_ACTION_REQUIRED, 이어서 RECOVERY_PENDING | BR6.1 |
| FR19.4 | 11월 항목 30,000 + 이월 −90,000 | 합계 −60,000, 확정 시 RECOVERY_PENDING | BR6.4 |
| FR14.5 | 10월 초안 두 번 생성 | 예약 R은 한 번만 | BR1.4, BR3.2 |
| FR11.3 | 숙소 X 소유가 H1 → H2로 바뀐 뒤 H1의 예전 정산서 | H1은 조회됨, H2는 404 | BR7.1 |
| Q2 | 10월 정산서 확정 뒤 체크아웃 10월 거래 등장 | 10월 정산서(처리 전)에 LATE_TRANSACTION 조정 = 그 거래 지급액. 이후 환불은 그 금액 기준 조정 | BR5.3 |
| Q1 | 관련 격리 사건이 있는 초안 확정 | 사유 없이 409 RECONCILIATION_WARNING, 사유 있으면 확정·이력 기록. 빈틈만 있으면 확정됨 | BR8.3 |
| Q3 | 11-10 KST 0시 이후 10월 초안 | `overdue: true`, WARN, 자동 확정 없음, 확정 가능 | BR9.1 |
| Q4 | 초기 반영 합산 환불 30,000 + 원천 환불 10,000 | refundAmountTotal 40,000, 내역에 합산 30,000과 원천 환불 1건 | BR7.4 |
| 동시성 | 지급 완료 기록과 환불 조정이 같은 정산서에 동시에 | 하나가 먼저, 지급 완료가 먼저면 조정은 다음 정산서로 | BR6.5 |

## 6. 오류와 경계 사례

- **수수료율 경계(NFR2)**: 0%이면 수수료 0원입니다. 99.99%·1원 결제는 수수료 0원(버림), 지급액 1원입니다. 정수 연산만 쓰므로 오차가 없습니다.
- **한 달 합계 범위**: 합계·조정은 64비트입니다. 항목 금액은 원천 거래와 같은 32비트 범위입니다.
- **운영 시작 전 달**: 생성 요청은 400이고, 확정 후 반영 작업도 그 달 거래·환불은 무시합니다(FR23.1).
- **수수료율 버전**: 원천 거래에 고정된 값을 그대로 씁니다. 다시 조회하지 않습니다(FR13.1).
- **초기 반영 거래의 확정 후 환불**: 누적 환불 = 합산 + 원천 환불이므로 BR5.2 계산에 합산이 포함됩니다. 합산은 원천 환불이 아니므로 환불 조정의 원인이 되지 않습니다(계약 1.3절).
- **여러 처리 완료 정산서를 건너뛰는 이월**: 원인 정산서 다음 달들이 모두 PAID이면 그다음 처리 전 정산서를 찾고, 없으면 이월 대기입니다(BR5.4).
- **운영 종료·호스트 탈퇴**: 다음 달 생성 때 조정만 있는 정산서가 생깁니다. 회수 업무는 시스템 밖입니다(ADR-014).
- **같은 정산서에 생성·반영 작업·API가 겹침**: 정산서 행 잠금으로 직렬화합니다. 작업끼리는 이름 잠금으로 한 번에 하나만 실행합니다.
- **이월 대기 중 연속 부분 환불**: 10월 PAID, 11월 정산서 없음, 30,000원 환불 → 이월 대기 −27,000. 이어서 20,000원 환불 → 직전 반영 지급액은 이월 대기 조정의 63,000이므로 −18,000입니다(−45,000이 아님). 시험으로 재현합니다(리뷰 1차 Major).
- **늦은 거래 조정 뒤 환불**: 처리 완료 정산서의 늦은 거래가 이월 대기 중일 때 환불이 오면, 그 이월 대기 조정의 recalculatedPayoutAmount를 직전 값으로 씁니다.
- **호스트 토큰의 hostId 없음**: 401(U3 토큰 계약 위반)입니다.
- **확정 화면의 경고 계산 실패**(U9 조회 오류): 확정 요청은 500이 아니라 503 `RECONCILIATION_UNAVAILABLE`로 거부합니다. 경고를 확인할 수 없는 상태에서 확정하지 않습니다. 기본값(안전 쪽).

## 7. 규모와 측정 (NFR1)

- 생성은 정산서 묶음마다 원천 거래를 한 번에 읽고, 항목은 일괄 추가합니다. 반영 기록이 없는 환불 찾기는 반대 결합 조회 한 번입니다.
- 시험: 호스트 1,000명, 원천 거래 10만 건(그중 일부 환불)으로 월 생성 시간을 측정해 기록하고, 10분(실패 상한)을 넘지 않는지 확인합니다. 측정값은 code-summary에 남깁니다. 세부 목표와 측정 방법은 NFR Requirements에서 정합니다.

## 8. 알려진 한계(범위 밖)

- 이의 제기 API와 이의 기록은 U11입니다. U10은 조정 추가 함수와 시험만 만듭니다.
- 실제 결제·환불·만료 사건으로 하는 확인은 U5·U6 확인 때 합니다. 이 단위는 시험용 원천 거래·원천 환불로 검증합니다.
- 회수 업무와 송금은 시스템 밖입니다.
- 관리자 화면은 없습니다. API만 만듭니다.

## 9. ER 보기 (entities.md에서 옮김)

```mermaid
erDiagram
    SETTLEMENT_STATEMENT ||--o{ SETTLEMENT_LINE_ITEM : has
    SETTLEMENT_STATEMENT ||--o{ SETTLEMENT_ADJUSTMENT : has
    SETTLEMENT_STATEMENT ||--|{ STATEMENT_STATUS_HISTORY : records
    SETTLEMENT_STATEMENT ||--o| PAYOUT_RECORD : completes
    SETTLEMENT_STATEMENT ||--o{ CARRYOVER_ADJUSTMENT : origin_or_applied
    SOURCE_TRANSACTION ||--o| SETTLEMENT_LINE_ITEM : source_of
    SOURCE_REFUND ||--o| REFUND_REFLECTION : reflected_by
    SETTLEMENT_LINE_ITEM ||--o{ REFUND_REFLECTION : includes
```

<!-- Text fallback: 정산서는 정산 항목, 조정, 상태 이력(1개 이상), 지급 기록(0~1)을 가진다. 이월 대기 조정은 원인 정산서와 붙은 정산서를 가리킨다. 원천 거래 하나는 정산 항목 많아야 하나의 근거다. 원천 환불 하나는 반영 기록 많아야 하나를 가지며, 반영 기록은 정산 항목이나 조정을 가리킨다. -->

## 10. 규칙 요약 (rules.md에서 옮김)

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 정산 대상 | BR1.1~BR1.4 | (숙소, 귀속 호스트, 월), 체크아웃 월·운영 시작 월, 취소 거래 0원 항목, 거래마다 정확히 한 번 |
| BR2 금액 | BR2.1~BR2.4 | 정수 버림, 지급액, 합계 = 항목 + 조정, 확정 후 재계산 동일 |
| BR3 초안 | BR3.1~BR3.5 | 매월 1일·관리자 요청, 멱등 갱신, 재실행, 재생성, 지급 예정일 |
| BR4 확정 | BR4.1~BR4.3 | If-Match, 부호 상태, 최신 확인, 항목 불변 |
| BR5 확정 후 반영 | BR5.1~BR5.6 | 원인 키, 환불 조정, 늦은 거래 조정(Q2), 반영 위치, 주기 작업, 조정만 있는 정산서 |
| BR6 상태·지급 | BR6.1~BR6.5 | 부호 전이, 완료 기록, 이력, 음수 확정, 동시성 |
| BR7 조회 | BR7.1~BR7.5 | 귀속 호스트·확정 이후, 필드, 근거, 합산 환불 내역(Q4), 관리자 조회 |
| BR8 대사 점검 | BR8.1~BR8.3 | 관련·전역 경고, 관련 경고는 사유로만 넘김(Q1) |
| BR9 기한 | BR9.1 | 기한 초과 표시, 자동 확정 없음(Q3) |
| BR10 다른 단위 | BR10.1~BR10.2 | 이의 조정, 상태 읽기 |
