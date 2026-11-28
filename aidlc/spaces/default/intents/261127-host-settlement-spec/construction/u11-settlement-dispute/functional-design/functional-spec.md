# U11 기능 명세: 정산 이의 제기 (u11-settlement-dispute)

> 흐름의 기준 문서입니다. 데이터 모양은 `entities.md`, 판단 규칙은 `rules.md`의 YAML이 기준입니다.
> 사용자 스토리 단계는 실행하지 않았으므로 요구사항(FR)과 업무 규칙(BR)으로 추적합니다.

## 1. 범위

- 이 단위가 만드는 것
  - 호스트의 이의 제기(FR21.1)
  - 관리자의 승인·반려(FR21.2), 승인 시 조정 요청(FR21.3)
  - 이의 이력(FR21.4)
  - 관리자 이의 목록
- 쓰는 기존 기능
  - U10 `add_adjustment`·`get_statement_state`(C9): 정산서 잠금, 조정 붙이기, 합계·상태 재계산
  - U3 토큰(HOST·ADMIN), 정산 서비스 인증 `require_host`·`require_admin`
- 이 단위가 만들지 않는 것
  - 조정의 실제 반영 규칙(U10)
  - 호스트용 이의 조회 API(계약에 없음, 승인 결과는 호스트 정산서 상세의 조정 항목으로 보임, FR20.2)
  - 기존 서비스(Spring) 변경
  - 호스트가 자기 이의의 결과(특히 반려 사유)를 보는 API. 계약 C8에 없고 FR21.4는 기록 요건이라 범위 밖입니다. 승인 결과는 정산서 상세의 조정으로 보이고, 반려 결과 조회는 알려진 한계로 둡니다.

## 2. API (계약 C7·C8, 경로 `/api/v1`)

| 경로 | 권한 | 요청 | 성공 | 오류 |
|---|---|---|---|---|
| `POST /host/statements/{id}/disputes` | HOST | `{content}` | 201 `{id, statementId, status, submittedAt}` | 400, 401, 403, 404, 409 `DISPUTE_NOT_ALLOWED`·`DISPUTE_ALREADY_OPEN` |
| `GET /admin/disputes` | ADMIN | 쿼리 `status?`, `statementId?`, `limit`, `offset` | 200 목록 | 400, 401, 403 |
| `POST /admin/disputes/{id}/decision` | ADMIN | `{decision, reason, adjustmentAmount?}` | 200 이의(결정 필드 포함) | 400, 401, 403, 404, 409 `DISPUTE_ALREADY_DECIDED`·`STATEMENT_ALREADY_PROCESSED` |

- 오류 본문과 시각 표기(ISO 8601 UTC `Z`)는 U10 API와 같습니다.
- 409 사유 두 개(`DISPUTE_ALREADY_OPEN`, `DISPUTE_ALREADY_DECIDED`)와 목록 필터는 계약에 더하는 항목입니다(계약 4절의 추가 변경). 계약 문서 반영은 Main에 요청합니다.

## 3. 흐름

### 3.1 이의 제기 (BR1)

1. 토큰을 확인합니다. HOST가 아니면 403입니다.
2. 본문을 검사합니다(1~2,000자, 공백만 아님). 어기면 400입니다.
3. 트랜잭션을 시작하고 정산서 행을 잠가 읽습니다. 없거나, 남의 것이거나, 초안이면 404입니다. 세션은 U10의 정산서 세션 팩토리(`app.state.statement_session_factory`, READ COMMITTED)로 열고 `session.begin()` 안에서 처리합니다. 기본 요청 세션은 READ COMMITTED가 아니므로 쓰지 않습니다.
4. PAID·RECOVERED이면 409 `DISPUTE_NOT_ALLOWED`입니다.
5. 같은 정산서에 SUBMITTED 이의가 있으면 409 `DISPUTE_ALREADY_OPEN`입니다.
6. SUBMITTED 이의와 접수 이력(HOST, 호스트 ID)을 저장하고 커밋합니다. 201입니다.

### 3.2 결정 (BR2)

1. 토큰을 확인합니다. ADMIN이 아니면 403입니다.
2. 본문을 검사합니다(decision, reason, APPROVE면 0이 아닌 금액, REJECT면 금액 없음). 어기면 400입니다.
3. 같은 정산서 세션 팩토리로 트랜잭션을 시작하고, 이의 행을 잠가 읽습니다(그 트랜잭션의 첫 SQL). 없으면 404, SUBMITTED가 아니면 409 `DISPUTE_ALREADY_DECIDED`입니다.
4. APPROVE이면 다음을 합니다.
   - U10 `add_adjustment(statement, DISPUTE, 이의 ID, 금액, 사유, 관리자)`를 부릅니다. 정산서 행을 잠그고, 조정을 붙이고, 합계·상태를 다시 계산합니다.
   - 처리 완료이면 409 `STATEMENT_ALREADY_PROCESSED`이고 전부 되돌립니다.
   - 성공하면 이의를 APPROVED로 바꾸고 조정 ID·금액·결정 필드를 채웁니다. 이력을 남깁니다.
5. REJECT이면 이의를 REJECTED로 바꾸고 사유·결정 필드와 이력을 남깁니다.
6. 커밋하고 200으로 이의를 돌려줍니다.

### 3.3 관리자 목록 (BR4)

- 상태·정산서로 거르고 접수순으로 정렬합니다. U10 목록과 같은 `limit`(기본 50, 최대 200)·`offset`입니다.

## 4. 상태 기계

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED: 호스트 이의 제기
    SUBMITTED --> APPROVED: 관리자 승인(조정 추가)
    SUBMITTED --> REJECTED: 관리자 반려
```

<!-- Text fallback: 이의는 호스트가 내면 SUBMITTED이다. 관리자가 승인하면 APPROVED가 되고 정산서에 조정이 붙는다. 반려하면 REJECTED가 된다. APPROVED와 REJECTED는 끝 상태이다. -->

## 5. 오류와 경계 사례

- **지급과 승인의 경합**
  - 지급 기록이 먼저 커밋되면, 승인은 정산서 잠금을 기다린 뒤 PAID를 보고 409 `STATEMENT_ALREADY_PROCESSED`가 됩니다. 이의는 SUBMITTED로 남습니다.
  - 승인이 먼저면 지급 기록은 바뀐 합계·version을 보고 기존 U10 규칙대로 처리합니다(If-Match가 옛 version이면 409).
- **같은 이의를 두 관리자가 동시에 결정**: 이의 행 잠금으로 차례로 처리되고, 나중 요청은 409 `DISPUTE_ALREADY_DECIDED`입니다. 조정은 한 건입니다.
- **이의 제기와 결정이 동시에 같은 정산서에 옴**: 이의 제기는 정산서 행을 잠그고, 승인도 U10이 정산서 행을 잠그므로 차례로 처리됩니다.
- **음수 승인으로 합계가 음수**: U10 부호 기반 상태 전이로 회수 대기(RECOVERY_PENDING)가 됩니다(FR19.4).
- **처리 완료된 정산서의 이의 반려**: 됩니다. 정산서는 바뀌지 않습니다.
- **로그**: 이의 내용·사유·금액은 로그에 남기지 않습니다(ID·결과만).

## 6. 구현 순서와 검증

1. Alembic 0004(표 두 개)와 모델
2. 이의 제기·결정 서비스와 정합성 점검
3. API 세 개와 라우터 연결
4. 시험
   - 흐름
   - 권한(401·403·404)
   - 입력 검사
   - 경합: 지급 대 승인, 결정 둘, 이의 제기 둘
   - 정합성 점검
5. 기준선 키트 회귀 0건을 확인합니다. 기존 서비스는 바뀌지 않습니다.

## 7. 규칙 요약 (rules.md에서 옮김)

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 이의 제기 | BR1.1~BR1.5 | 자기 정산서·처리 전 상태만, 열린 이의 하나 |
| BR2 결정 | BR2.1~BR2.6 | 사유 필수, 승인 금액 0 아님, 한 번만, 처리 완료면 승인 409 |
| BR3 동시성·정합성 | BR3.1~BR3.2 | 이의 → 정산서 잠금, 승인 이의와 조정 1:1 |
| BR4 조회 | BR4.1 | 관리자 목록 |
