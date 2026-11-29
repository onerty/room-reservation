# 계약 설계 (Contract Summary): 숙소 운영자 정산 기능

> 근거 문서: `inception/units-generation/unit-of-work.md` (unit-of-work), `inception/units-generation/unit-of-work-dependency.md` (unit-of-work-dependency), `inception/domain-design/components.md` (components), `inception/domain-design/decisions.md`, `inception/requirements-analysis/requirements.md` (requirements)
>
> 프로젝트 원칙(project.md)에 따라 별도 질문 없이 기본값으로 정했습니다. 각 결정 옆에 근거를 남겼습니다. 금전 정합성에 직접 영향을 주는 두 필수 결정(아래 1절)은 대안까지 함께 적었습니다.

## 1. 필수 결정 사항

### 1.1 아웃박스 사건 누락 방지와 빈틈 감지 (ADR-003, NFR7)

**문제**: 순번은 MySQL `AUTO_INCREMENT`로 발급합니다. 이 순번은 커밋 순서와 일치하지 않습니다. 따라서 "마지막 순번 이후" 방식으로 읽으면, 늦게 커밋된 낮은 순번 사건을 영구히 건너뛸 수 있습니다. 또 롤백된 트랜잭션의 순번은 영구 빈틈으로 남습니다.

**결정: 빈틈 추적 방식의 소비자 체크포인트**
1. U9는 `sequence > 확정 위치(committedPosition)`인 사건을 순번 순서대로 최대 500건씩 읽습니다.
2. 읽은 범위 안에서 비어 있는 순번은 "대기 빈틈"으로 기록하고, 처음 발견한 시각을 남깁니다.
3. 확정 위치는 "그 아래의 모든 순번이 처리되었거나, 빈틈 대기 시간(10분)을 넘긴" 가장 큰 순번까지만 올립니다.
4. 대기 빈틈은 매 수집 때 다시 조회합니다. 사건이 나타나면 처리하고 그 빈틈을 "해결됨"으로 바꿉니다. 10분이 지나도 나타나지 않으면 "만료 빈틈"으로 표시해 확정 위치가 그 순번을 넘어갈 수 있게 합니다.
5. 만료 빈틈도 확정 위치와 별개로 계속 다시 조회합니다(예: 매 수집 때 미해결 만료 빈틈 전체를 조회). 늦게 커밋된 사건이 나타나면 정상 처리하고 "해결됨"으로 바꿉니다(Contract Design 리뷰 R-03 반영).
6. 만료 빈틈은 다음 두 경우에만 해결됩니다. 해당 순번의 사건이 실제로 나타나 처리된 경우, 또는 관리자가 롤백으로 생긴 빈틈임을 확인하고 사유를 남긴 경우입니다. 전체 건수가 일치한다는 이유만으로는 해결하지 않습니다.
7. 10분은 기존 서비스의 최대 트랜잭션 시간보다 충분히 긴 값입니다. 설정값이며, 구현하면서 검증해 조정합니다.

**대사 (U9 책임)**

대사는 원천 건수와 정산 서비스의 반영 상태를 아래 네 범주로 나누어 비교합니다(Contract Design 리뷰 R-06 반영). 미처리 사건(대기 빈틈, 만료 빈틈, 격리 사건, 확인 대기)은 어느 경우에도 대사에서 빼지 않습니다.

| 범주 | 원천 쪽 기준 | 정산 쪽 기준 |
|------|--------------|--------------|
| 정상 수집 | 운영 시작 시각 이후 원천 상태 변경 시각을 기준으로 한 날짜별 확정 결제 수, 환불 기록 수, 미결제 만료 수 | 같은 날짜(사건의 `occurredAt`을 KST로 바꾼 날짜, ADR-015) 기준 원천 거래 수, 원천 환불 수, 만료 처리 수 |
| 초기 반영 | 초기 반영 대상 예약 수(운영 시작 전 결제, 운영 시작 월 이후 체크아웃, 결제 완료 사건(`PAYMENT_COMPLETED`)이 없는 결제) | 초기 반영 사건 수 = 초기 반영으로 만든 원천 거래 수 + 확인 대기 수 |
| 확인 대기 | 위 초기 반영 대상 중 `NEEDS_REVIEW` 사건 수 | 미해결 귀속 확인 건 수(해결되면 초기 반영 원천 거래로 옮겨 감) |
| 미처리 | 해당 없음 | 대기 빈틈 수, 미해결 만료 빈틈 수, 미해결 격리 사건 수 |

- **확정 전 점검**: U10은 정산서 초안 생성과 확정 전에 대사 결과를 조회합니다. 불일치나 미처리·확인 대기 건이 있으면, 그 건이 해당 정산서의 숙소·호스트와 관련되는지를 함께 정산서 확정 화면에 경고로 보여 줍니다. 확정을 막을지는 Functional Design에서 정합니다.
- **조회 경로**: U9는 대사를 위해 기존 스키마의 결제·환불·예약 테이블을 읽기 전용으로 직접 조회합니다(ADR-002). 이 조회는 대사에만 쓰고 정산 계산에는 쓰지 않습니다.

**검토한 대안**
| 대안 | 거절 이유 |
|------|-----------|
| 단일 기록자 직렬화(테이블 잠금으로 순번 발급) | 결제·취소 트랜잭션이 서로 기다리게 되어 기존 흐름에 지연 위험이 생김 |
| 커밋 시각 + ID 기준 읽기 | MySQL에는 커밋 시각이 없음. 기록 시각은 커밋 순서와 다를 수 있어 같은 문제가 남음 |
| 바이너리 로그 기반 변경 수집(CDC, Debezium 등) | 정확하지만 운영 인프라가 늘어 사이드 프로젝트 규모에 맞지 않음(ADR-003의 브로커 거절 이유와 같음) |

### 1.2 초기 반영 사건의 "확인 필요" 표시 (ADR-013, Units Generation 리뷰 R-02)

**결정**
- 초기 반영 사건(`eventType: SETTLEMENT_BACKFILLED`)에 `attribution.status`를 둡니다. 값은 `CONFIRMED`(확정)와 `NEEDS_REVIEW`(확인 필요) 두 가지입니다.
- `NEEDS_REVIEW`이면 `attribution.issues`에 원인 코드를 하나 이상 담고, 확실하지 않은 값(호스트 ID, 숙소 ID, 금액)은 `null`로 둡니다.
- 원인 코드는 `MISSING_HOST_LINK`(숙소-호스트 연결 없음), `STATUS_MISMATCH`(예약·결제 상태 불일치), `CANCEL_UNCERTAIN`(취소 여부 불확실), `AMOUNT_MISMATCH`(예약 총액과 결제 금액 불일치)입니다.
- U9는 `CONFIRMED`이면 원천 거래로, `NEEDS_REVIEW`이면 귀속 확인 목록(AttributionReview)으로 보냅니다. U7은 현재 숙소 호스트를 추정해 채우지 않습니다(FR23.3).
- `reservationId`와 `checkOutDate`는 `NEEDS_REVIEW`여도 항상 채웁니다. 예약 행에서 항상 읽을 수 있는 값이기 때문입니다.

### 1.3 초기 반영 환불과 중복 방지 (ADR-012, ADR-013, Contract Design 리뷰 R-01·R-02 반영)

**초기 반영 환불의 관리**
- 기존 데이터에는 환불 기록이 생성되지 않았으므로(A1) 개별 환불 기록 ID를 복원할 수 없습니다.
- 초기 반영 시점까지 발생한 환불은 예약별 합산 금액 하나(`backfilledRefundAmount`)로 원천 거래에 기록합니다.
- 이 합산 환불은 원천 환불(SourceRefund)을 만들지 않습니다. 따라서 개별 환불 조정(원인 키 `(REFUND, 환불 기록 ID)`)의 대상도 아닙니다. 정산 항목 계산에서 누적 환불 금액에 그대로 포함됩니다.
- 운영 시작 후의 환불은 모두 U5가 환불 기록 ID와 함께 `PaymentRefunded` 사건으로 보냅니다. 초기 반영 사건은 운영 시작 시각 이전의 상태만 담습니다.

**중복 차감 방지 기준**
- 원천 거래의 누적 환불은 `backfilledRefundAmount + Σ(원천 환불 금액)`입니다.
- 원천 거래가 초기 반영에서 만들어진 것(`BACKFILL`, `ADMIN`)이면, U9는 `PaymentRefunded`를 반영하기 전에 그 환불 기록의 `canceledAt`이 운영 시작 시각 이후인지 확인합니다. 이전이면 이미 합산에 들어간 환불이므로 반영하지 않고 "충돌"로 기록합니다. 결제 완료 사건으로 만들어진 원천 거래(`EVENT`)에는 합산 환불이 없으므로 이 검사를 하지 않습니다(U7 사람 결정 Q2 A).
- U9는 `PaymentRefunded`를 반영한 결과 누적 환불이 결제 금액보다 커지는지도 확인합니다. 커지면 반영하지 않고 "충돌"로 기록합니다.
- 충돌 건은 격리 사건(1.4절)과 같은 방식으로 관리자 확인 대상이 되고, 대사의 미처리 범주에 남습니다.

**원천 거래 유일성과 충돌 규칙 (B안)**
- 초기 반영 사건은 `reservationId` 기준으로 멱등 처리합니다. 같은 예약의 `SETTLEMENT_BACKFILLED`가 다시 오면, `eventId`가 달라도 새 원천 거래나 귀속 확인 건을 만들지 않습니다.
- 원천 거래는 `paymentId`로도 유일합니다. 이미 원천 거래가 있는 결제에 대해 `PaymentCompleted`나 초기 반영 사건이 다시 오면 새로 만들지 않습니다. 기존 값도 덮어쓰지 않습니다.
- 다시 온 사건의 값(금액, 귀속, 체크아웃 날짜)이 기존과 다르면 "충돌"로 기록하고 관리자 확인 대상으로 둡니다. 먼저 반영된 값은 바꾸지 않습니다.

**관리자 귀속 지정 시 필수 정보**
- 관리자는 확인 대기 건을 해결할 때 다음 값을 모두 확정합니다: `hostId`, `accommodationId`, `paymentId`, `paidAmount`, `paidAt`, `checkOutDate`, `refundAmount`(없으면 0). 결제가 없었던 건이면 "정산 제외"로 해결하고 사유를 남깁니다.
- 지정한 `paymentId`로 이미 원천 거래가 있으면 거부합니다.

### 1.4 형식 오류 사건의 격리와 재처리 (Contract Design 리뷰 R-05 반영)

- 필수 필드가 없거나 스키마에 맞지 않는 사건은 "격리 사건"으로 기록합니다. 확정 위치는 그 순번을 넘어갈 수 있으므로 다른 사건의 수집은 계속됩니다.
- 같은 예약에 대한 이후 사건은 격리 사건이 해결될 때까지 반영을 보류합니다. 결제 없이 환불만 반영되는 등 순서가 뒤바뀌는 것을 막기 위해서입니다.
- 관리자는 격리 사건 목록을 확인하고 원인을 고친 뒤 재처리를 요청하거나, 반영 제외로 결정하고 사유를 남길 수 있습니다.
- 격리 사건과 보류 사건은 해결될 때까지 대사의 미처리 범주에 남습니다.

## 2. 계약 목록

| # | Provider Unit | Consumer | Mechanism | Owner |
|---|---|---|---|---|
| C1 | U2 u2-settlement-outbox | U9 u9-source-ingestion | 공유 스키마 (아웃박스 테이블, 읽기 전용) | U2 |
| C2 | U4·U5·U6·U7 (U2를 통해 기록) | U9 u9-source-ingestion | 비동기 사건 (아웃박스 폴링) | U2 |
| C3 | U2 u2-settlement-outbox | U4·U5·U6·U7 | Java 라이브러리 API (같은 트랜잭션) | U2 |
| C4 | U3 u3-identity-access | U5, U8, U9, U10, U11 | 토큰 계약 (JWT, 런타임 호출 없음) | U3 |
| C5 | U3 u3-identity-access | External: 호스트·관리자 클라이언트 | 동기 REST (로그인) | U3 |
| C6 | U5 u5-payment-integrity | External: 고객 클라이언트 | 동기 REST (기존 결제·취소 API 변경) | U5 |
| C7 | U8·U9·U10·U11 | External: 관리자 클라이언트 | 동기 REST (정산 관리 API) | U10 (API 공통 규칙), 각 경로는 해당 단위 |
| C8 | U10·U11 | External: 호스트 클라이언트 | 동기 REST (운영자 정산 API) | U10 |
| C9 | U8→U9, U9→U10, U11→U10 | 같은 정산 서비스 내부 | Python 모듈 인터페이스 | 제공하는 단위 |

## 3. 계약별 명세

### C1. 아웃박스 테이블 (공유 스키마)

```yaml
# shared-schema: settlement_event (기존 서비스 스키마, U1 마이그레이션으로 생성)
table: settlement_event
columns:
  sequence:      { type: BIGINT, auto_increment: true, primary_key: true }
  event_id:      { type: CHAR(36), unique: true, note: "UUID, 멱등 키" }
  event_type:    { type: VARCHAR(50), not_null: true }
  schema_version:{ type: INT, not_null: true, default: 1 }
  aggregate_type:{ type: VARCHAR(30), not_null: true, values: [RESERVATION, PAYMENT] }
  aggregate_id:  { type: BIGINT, not_null: true }
  occurred_at:   { type: DATETIME(6), not_null: true, note: "UTC, 원천 상태 변경 시각 (ADR-015, DB 세션 타임존 UTC)" }
  payload:       { type: JSON, not_null: true }
indexes:
  - { columns: [aggregate_type, aggregate_id] }
access:
  writer: "기존 서비스 DB 계정 (INSERT만, UPDATE·DELETE 금지)"
  reader: "정산 서비스 DB 계정 (SELECT만). 대사용으로 payment, payment_cancel, reservation 테이블 SELECT도 허용 (ADR-002, 1.1절). 그 밖의 기존 테이블 권한 없음"
retention: "삭제하지 않음 (NFR5, 상태 이력 겸용)"
```

### C2. 정산 사건 (비동기)

```yaml
asyncapi: 2.6.0
info:
  title: Settlement Events (outbox)
  version: 1.0.0
channels:
  settlement_event:
    description: 아웃박스 테이블 폴링. 순서는 sequence, 멱등 키는 event_id.
    subscribe:
      message:
        oneOf:
          - $ref: '#/components/messages/PaymentCompleted'
          - $ref: '#/components/messages/PaymentRefunded'
          - $ref: '#/components/messages/ReservationExpired'
          - $ref: '#/components/messages/ReservationStatusChanged'
          - $ref: '#/components/messages/SettlementBackfilled'
components:
  schemas:
    Envelope:
      type: object
      required: [eventId, eventType, schemaVersion, occurredAt]
      properties:
        eventId: { type: string, format: uuid }
        eventType: { type: string }
        schemaVersion: { type: integer, example: 1 }
        occurredAt: { type: string, format: date-time }
    Attribution:
      type: object
      required: [reservationId, accommodationId, hostId, checkOutDate]
      properties:
        reservationId: { type: integer }
        accommodationId: { type: integer, description: 예약 시점 숙소 (FR5.1) }
        hostId: { type: integer, description: 예약 시점 호스트 (FR5.1) }
        checkOutDate: { type: string, format: date }
  messages:
    PaymentCompleted:
      summary: 확정 결제 생성 (U5, FR1.2)
      payload:
        allOf:
          - $ref: '#/components/schemas/Envelope'
          - $ref: '#/components/schemas/Attribution'
          - type: object
            required: [paymentId, amount, paidAt]
            properties:
              paymentId: { type: integer }
              amount: { type: integer, description: 원 단위 정수 (NFR2) }
              paidAt: { type: string, format: date-time }
    PaymentRefunded:
      summary: 환불 기록 생성 (U5, FR2.1). 환불 기록 한 건당 사건 한 건
      payload:
        allOf:
          - $ref: '#/components/schemas/Envelope'
          - type: object
            required: [reservationId, paymentId, refundId, refundAmount, canceledAt, cancelType]
            properties:
              reservationId: { type: integer }
              paymentId: { type: integer }
              refundId: { type: integer, description: PaymentCancel ID, 조정 멱등 키 (ADR-012) }
              refundAmount: { type: integer }
              canceledAt: { type: string, format: date-time }
              cancelType: { type: string, enum: [CUSTOMER_CANCEL] }
    ReservationExpired:
      summary: 미결제 만료 (U6, FR3.1). 정산은 원천 거래를 만들지 않음 (FR14.4)
      payload:
        allOf:
          - $ref: '#/components/schemas/Envelope'
          - type: object
            required: [reservationId, cancelType]
            properties:
              reservationId: { type: integer }
              cancelType: { type: string, enum: [UNPAID_EXPIRED] }
    ReservationStatusChanged:
      summary: 예약 상태 변경 이력 (U4, FR4.1). 정산 서비스는 저장만 하고 계산에 쓰지 않음
      payload:
        allOf:
          - $ref: '#/components/schemas/Envelope'
          - type: object
            required: [reservationId, previousStatus, newStatus, cause]
            properties:
              reservationId: { type: integer }
              previousStatus: { type: string, nullable: true }
              newStatus: { type: string }
              cause: { type: string, enum: [CREATED, PAID, CUSTOMER_CANCEL, UNPAID_EXPIRED] }
    SettlementBackfilled:
      summary: 기존 데이터 초기 반영 (U7, FR23.2). 1.2절 참조
      payload:
        allOf:
          - $ref: '#/components/schemas/Envelope'
          - type: object
            required: [reservationId, checkOutDate, attribution]
            properties:
              reservationId: { type: integer, description: 초기 반영 멱등 키 (1.3절) }
              checkOutDate: { type: string, format: date }
              paymentId: { type: integer, nullable: true }
              amount: { type: integer, nullable: true }
              paidAt: { type: string, format: date-time, nullable: true }
              canceled: { type: boolean, nullable: true }
              backfilledRefundAmount: { type: integer, nullable: true, description: 운영 시작 전 환불 합산 (개별 환불 ID 없음, 1.3절) }
              attribution:
                type: object
                required: [status]
                properties:
                  status: { type: string, enum: [CONFIRMED, NEEDS_REVIEW] }
                  accommodationId: { type: integer, nullable: true }
                  hostId: { type: integer, nullable: true }
                  issues:
                    type: array
                    items: { type: string, enum: [MISSING_HOST_LINK, STATUS_MISMATCH, CANCEL_UNCERTAIN, AMOUNT_MISMATCH] }
```

**처리 규칙 (U9)**
- 처음 보는 `eventType`과 필드는 무시하고 기록만 남깁니다. 따라서 필드를 추가해도 정산 서비스는 깨지지 않습니다.
- 같은 `eventId`를 다시 받으면 아무것도 바꾸지 않습니다(NFR3).
- 같은 `refundId`가 다른 `eventId`로 들어와도 원천 환불은 한 건만 만듭니다(ADR-012).
- 초기 반영 사건은 `reservationId`로, 원천 거래는 `paymentId`로 중복을 막습니다. 충돌 시 기존 값을 덮어쓰지 않습니다(1.3절).
- 형식 오류 사건은 격리하고, 같은 예약의 이후 사건은 보류합니다(1.4절).
- 수집 주기 기본값은 1분입니다. 정산 반영 지연은 최대 "수집 주기 + 빈틈 대기 시간"입니다.

### C3. 아웃박스 기록 라이브러리 (Java)

```yaml
# shared-schema: yeogi-common 공개 인터페이스 (의사 시그니처)
interface: SettlementEventRecorder
methods:
  - name: record
    params: [eventType: String, aggregateType: String, aggregateId: long, occurredAt: Instant, payload: Object]   # occurredAt은 UTC 순간값 (ADR-015)
    returns: UUID   # eventId
    contract:
      - "호출한 쪽의 트랜잭션이 없으면 예외 (MANDATORY 전파)"
      - "호출한 쪽 트랜잭션이 롤백되면 사건도 기록되지 않음"
      - "payload는 C2의 해당 메시지 스키마를 따름"
```

### C4. 토큰 계약 (JWT)

```yaml
# shared-schema: access token claims
algorithm: RS256            # IdentityAccess가 개인 키로 서명, 다른 서비스는 공개 키로 검증
header:
  kid: "키 식별자 (교체 시 새 kid, 이전 공개 키는 만료 시간 동안 함께 유지)"
claims:
  iss: { value: "yeogi-identity", required: true }
  sub: { type: string, required: true, description: 주체 ID }
  typ: { type: string, enum: [CUSTOMER, HOST, ADMIN], required: true }
  hostId: { type: integer, required_when: "typ == HOST" }
  iat: { type: integer, required: true }
  exp: { type: integer, required: true, note: "발급 후 30분" }
  jti: { type: string, required: true }
verification:
  - "서명, iss, exp 검증 실패 시 401"
  - "typ가 엔드포인트 요구와 다르면 403"
  - "HOST 접근은 hostId == 대상 정산서 귀속 hostId일 때만 허용 (FR11.3)"
key_distribution: "공개 키는 환경 변수 또는 파일로 정산 서비스에 주입. 개인 키는 IdentityAccess에만 존재"
```

- **근거**: 대칭 키(HS256)를 쓰면 정산 서비스도 토큰을 발급할 수 있게 됩니다. 비대칭 키를 쓰면 검증만 가능합니다(ADR-005 보안 항목).
- **토큰 폐기**: 정산 서비스는 토큰 블랙리스트(Redis)를 확인하지 않습니다. 로그아웃이나 권한 회수가 반영되기까지 최대 30분이 걸립니다(ADR-005의 부정적 결과로 수용).

### C5. 호스트·관리자 로그인 (REST)

```yaml
openapi: 3.0.3
info: { title: Identity API (host/admin), version: 1.0.0 }
paths:
  /api/v1/host/auth/login:
    post:
      summary: 호스트 로그인 (yeogi-host)
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [loginId, password], properties: { loginId: { type: string }, password: { type: string } } }
      responses:
        '200': { description: 성공, content: { application/json: { schema: { $ref: '#/components/schemas/TokenResponse' } } } }
        '401': { description: 인증 실패 }
  /api/v1/admin/auth/login:
    post:
      summary: 관리자 로그인 (yeogi-admin)
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [loginId, password], properties: { loginId: { type: string }, password: { type: string } } }
      responses:
        '200': { description: 성공, content: { application/json: { schema: { $ref: '#/components/schemas/TokenResponse' } } } }
        '401': { description: 인증 실패 }
components:
  schemas:
    TokenResponse:
      type: object
      properties:
        accessToken: { type: string }
        expiresIn: { type: integer, example: 1800 }
```

호스트·관리자 계정의 생성 방법(가입 API 또는 관리자 등록)은 정산 범위 밖입니다. 이번 범위에서는 초기 데이터(시드)나 마이그레이션으로 만든다고 가정합니다.

### C6. 기존 결제·취소 API 변경 (REST, 하위 호환 깨짐)

```yaml
openapi: 3.0.3
info: { title: Customer Payment API, version: 1.1.0 }
paths:
  /api/payment:
    post:
      summary: 결제 (인증 필요로 변경, FR7.1)
      security: [{ bearerAuth: [] }]
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [reservationId, amount], properties: { reservationId: { type: integer }, amount: { type: integer } } }
      responses:
        '200': { description: 결제 완료 }
        '401': { description: 토큰 없음·만료 }
        '403': { description: 다른 고객의 예약 (p0002) }
        '409': { description: 확인이 필요한 이전 결제가 있음 (p0003, U5 추가), 귀속 없는 예약 (r0006) 등 }
    delete:
      summary: 결제 취소 (인증 필요로 변경, FR7.1)
      security: [{ bearerAuth: [] }]
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [reservationId], properties: { reservationId: { type: integer }, reason: { type: string, maxLength: 255, description: 선택 (U5) } } }
      responses:
        '200': { description: 취소·환불 완료 (환불 기록 생성) }
        '401': { description: 토큰 없음·만료 }
        '403': { description: 다른 고객의 예약 (p0002) }
components:
  securitySchemes:
    bearerAuth: { type: http, scheme: bearer, bearerFormat: JWT }
```

- **변경점**: 요청자는 본문의 `userId`가 아니라 토큰의 `sub`로 판단합니다. 인증이 없으면 401을 반환합니다.
- **U5 오류 코드**(2026-11-29 U5 구현에서 추가, 기준 `construction/u5-payment-integrity/functional-design/functional-spec.md` 2절): `p0002`(403) 다른 회원의 예약은 결제·취소할 수 없음, `p0003`(409) 확인이 필요한 이전 결제(PENDING)가 있어 결제할 수 없음. 결제는 귀속 스냅샷이 없는 예약이면 409 `r0006`(사람 결정 Q2).
- **호환성**: 경로와 성공 응답 형식은 유지합니다. 다만 기존 클라이언트는 토큰을 보내야 하므로, 하위 호환이 깨지는 변경입니다. 프론트엔드가 없는 사이드 프로젝트라 버전 경로를 따로 두지 않고 바로 바꿉니다.

### C7·C8. 정산 API (REST)

```yaml
openapi: 3.0.3
info: { title: Settlement API, version: 1.0.0 }
servers: [{ url: /api/v1 }]
security: [{ bearerAuth: [] }]
paths:
  /admin/commission-rates:
    get:  { summary: 수수료율 버전 목록 (U8, ADMIN), responses: { '200': { description: 목록 } } }
    post:
      summary: 수수료율 버전 등록 (U8, ADMIN, FR12)
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [rate, effectiveFrom], properties: { rate: { type: string, pattern: '^\d{1,2}(\.\d{1,2})?$', example: "10.50" }, effectiveFrom: { type: string, format: date-time } } }
      responses:
        '201': { description: 등록됨 }
        '409': { description: 이미 적용 시작된 시각과 겹침 }
  /admin/attribution-reviews:
    get: { summary: 귀속 확인 목록 (U9, ADMIN, FR23.3), responses: { '200': { description: 목록 } } }
  /admin/attribution-reviews/{id}/resolve:
    post:
      summary: 귀속 지정 (U9, ADMIN)
      requestBody:
        content:
          application/json:
            schema:
              type: object
              required: [resolution, reason]
              properties:
                resolution: { type: string, enum: [ATTRIBUTE, EXCLUDE], description: EXCLUDE는 결제가 없었던 건 등 정산 제외 }
                reason: { type: string }
                hostId: { type: integer, description: ATTRIBUTE일 때 필수 }
                accommodationId: { type: integer, description: ATTRIBUTE일 때 필수 }
                paymentId: { type: integer, description: ATTRIBUTE일 때 필수 }
                paidAmount: { type: integer, description: ATTRIBUTE일 때 필수 }
                paidAt: { type: string, format: date-time, description: ATTRIBUTE일 때 필수 }
                checkOutDate: { type: string, format: date, description: ATTRIBUTE일 때 필수 }
                refundAmount: { type: integer, description: ATTRIBUTE일 때 필수, 없으면 0 }
      responses: { '200': { description: 원천 거래로 반영됨 또는 제외됨 }, '409': { description: 이미 처리됨 또는 paymentId 중복 } }
  /admin/reconciliation:
    get: { summary: 대사 결과 (U9, ADMIN, NFR7), responses: { '200': { description: 범주별 건수(정상 수집, 초기 반영, 확인 대기, 미처리)와 불일치 목록 } } }
  /admin/reconciliation/gaps/{sequence}/confirm-rollback:
    post:
      summary: 만료 빈틈을 롤백으로 확인 (U9, ADMIN, 1.1절)
      requestBody: { content: { application/json: { schema: { type: object, required: [reason], properties: { reason: { type: string } } } } } }
      responses: { '200': { description: 해결됨 }, '409': { description: 이미 해결됨 } }
  /admin/quarantined-events:
    get: { summary: 격리·충돌 사건 목록 (U9, ADMIN, 1.3·1.4절), responses: { '200': { description: 목록 } } }
  /admin/quarantined-events/{eventId}/resolution:
    post:
      summary: 격리·충돌 사건 재처리 또는 제외 (U9, ADMIN)
      requestBody: { content: { application/json: { schema: { type: object, required: [action, reason], properties: { action: { type: string, enum: [RETRY, EXCLUDE] }, reason: { type: string } } } } } }
      responses: { '200': { description: 처리됨 }, '409': { description: 재처리 실패 (여전히 형식 오류 또는 충돌) } }
  /admin/statements:
    get:
      summary: 정산서 목록 (U10, ADMIN)
      parameters:
        - { name: targetMonth, in: query, schema: { type: string, example: "2026-10" } }
        - { name: status, in: query, schema: { $ref: '#/components/schemas/StatementStatus' } }
        - { name: overdue, in: query, schema: { type: boolean }, description: 확정 기한 초과만 (U10 추가) }
      responses: { '200': { description: 목록 } }
  /admin/statements/drafts:
    post:
      summary: 끝난 달의 초안 생성·재생성 (U10 추가 경로, ADMIN, FR14)
      requestBody: { content: { application/json: { schema: { type: object, required: [targetMonth], properties: { targetMonth: { type: string, example: "2026-10" } } } } } }
      responses: { '200': { description: 생성·갱신 결과 }, '400': { description: 끝나지 않은 달 또는 운영 시작 전 달 }, '409': { description: STATEMENT_JOBS_BUSY } }
  /admin/statements/{id}:
    get: { summary: 정산서 상세 (U10, ADMIN), responses: { '200': { description: 상세, content: { application/json: { schema: { $ref: '#/components/schemas/StatementDetail' } } } } } }
  /admin/statements/{id}/confirm:
    post:
      summary: 정산서 확정 (U10, ADMIN, FR17.1)
      parameters: [{ name: If-Match, in: header, required: true, schema: { type: string }, description: 정산서 version (낙관적 잠금) }]
      requestBody: { required: false, content: { application/json: { schema: { type: object, properties: { overrideReason: { type: string, description: 관련 대사 경고가 있을 때 필수 (U10 추가) } } } } } }
      responses: { '200': { description: 확정됨 }, '409': { description: 상태·버전 충돌, STATEMENT_STALE, RECONCILIATION_WARNING }, '503': { description: RECONCILIATION_UNAVAILABLE } }
  /admin/statements/{id}/payout-records:
    post:
      summary: 지급 완료·회수 완료 기록 (U10, ADMIN, FR19.2, FR19.5)
      parameters: [{ name: If-Match, in: header, required: true, schema: { type: string } }]
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [recordType], properties: { recordType: { type: string, enum: [PAID, RECOVERED] }, memo: { type: string } } }
      responses: { '201': { description: 기록됨 (처리 금액 = 기록 시점 합계) }, '409': { description: 상태·버전 충돌 } }
  /admin/disputes:
    get:
      summary: 이의 목록 (U11, ADMIN)
      parameters:
        - { name: status, in: query, schema: { type: string }, description: U11 추가 }
        - { name: statementId, in: query, schema: { type: integer }, description: U11 추가 }
        - { name: limit, in: query, schema: { type: integer }, description: U11 추가 }
        - { name: offset, in: query, schema: { type: integer }, description: U11 추가 }
      responses: { '200': { description: 목록 } }
  /admin/disputes/{id}/decision:
    post:
      summary: 이의 승인·반려 (U11, ADMIN, FR21.2, FR21.3)
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [decision, reason], properties: { decision: { type: string, enum: [APPROVE, REJECT] }, reason: { type: string }, adjustmentAmount: { type: integer, description: APPROVE일 때 필수 } } }
      responses: { '200': { description: 처리됨 }, '409': { description: 정산서가 이미 처리 완료 STATEMENT_ALREADY_PROCESSED (FR21.1), 이미 결정됨 DISPUTE_ALREADY_DECIDED (U11 추가) } }
  /host/statements:
    get: { summary: 내 정산서 목록 (U10, HOST, FR20.1). 초안 제외, responses: { '200': { description: 목록 } } }
  /host/statements/{id}:
    get: { summary: 내 정산서 상세 (U10, HOST, FR20.2), responses: { '200': { description: 상세 }, '404': { description: 없거나 귀속 호스트가 아님 } } }
  /host/statements/{id}/disputes:
    post:
      summary: 이의 제기 (U11, HOST, FR21.1)
      requestBody:
        content:
          application/json:
            schema: { type: object, required: [content], properties: { content: { type: string, maxLength: 2000 } } }
      responses: { '201': { description: 접수됨 }, '409': { description: 이의 제기 불가 상태 DISPUTE_NOT_ALLOWED, 처리 중인 이의가 이미 있음 DISPUTE_ALREADY_OPEN (U11 추가) } }
components:
  securitySchemes:
    bearerAuth: { type: http, scheme: bearer, bearerFormat: JWT }
  schemas:
    StatementStatus:
      type: string
      enum: [DRAFT, PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED, PAID, RECOVERED]
    Money: { type: integer, description: 원 단위 정수 (NFR2) }
    StatementDetail:
      type: object
      properties:
        id: { type: integer }
        accommodationId: { type: integer }
        hostId: { type: integer }
        targetMonth: { type: string }
        status: { $ref: '#/components/schemas/StatementStatus' }
        lineTotal: { $ref: '#/components/schemas/Money' }
        adjustmentTotal: { $ref: '#/components/schemas/Money' }
        totalAmount: { $ref: '#/components/schemas/Money' }
        payoutDueDate: { type: string, format: date }
        version: { type: integer }
        lineItems:
          type: array
          items:
            type: object
            properties:
              reservationId: { type: integer }
              paymentId: { type: integer }
              checkOutDate: { type: string, format: date }
              paidAmount: { $ref: '#/components/schemas/Money' }
              refundAmountTotal: { $ref: '#/components/schemas/Money' }
              appliedRate: { type: string, example: "10.50" }
              commission: { $ref: '#/components/schemas/Money' }
              payoutAmount: { $ref: '#/components/schemas/Money' }
              sourceTransactionId: { type: integer, description: U10 추가 }
              appliedRateVersionId: { type: integer, description: U10 추가 }
              refunds:
                type: object
                description: U10 추가. 초기 반영 합산 환불 내역
                properties:
                  backfilledRefundAmount: { $ref: '#/components/schemas/Money' }
                  sourceRefunds: { type: array, items: { type: object, properties: { refundId: { type: integer }, amount: { $ref: '#/components/schemas/Money' }, canceledAt: { type: string, format: date-time } } } }
        adjustments:
          type: array
          items:
            type: object
            properties:
              adjustmentType: { type: string, enum: [REFUND, DISPUTE, CARRYOVER, LATE_TRANSACTION], description: LATE_TRANSACTION은 U10 추가 }
              sourceType: { type: string, enum: [REFUND, TRANSACTION, DISPUTE] }
              sourceId: { type: string }
              amount: { $ref: '#/components/schemas/Money' }
              reason: { type: string }
              sourceTransactionId: { type: integer, description: U10 추가 }
              previousPayoutAmount: { $ref: '#/components/schemas/Money' }
              recalculatedPayoutAmount: { $ref: '#/components/schemas/Money' }
              originStatementId: { type: integer, description: U10 추가 }
              createdAt: { type: string, format: date-time }
              createdBy: { type: string }
        reconciliationWarnings:
          type: array
          description: ADMIN 응답에만 포함 (1.1절). U10에서 관련·전역 경고로 나눔
          items: { type: string }
        overdue: { type: boolean, description: ADMIN 응답에만 포함 (U10 추가) }
        statusHistory: { type: array, description: ADMIN 응답에만 포함 (U10 추가), items: { type: object } }
        payoutRecord: { type: object, description: ADMIN 응답에만 포함 (U10 추가) }
    Error:
      type: object
      required: [code, message]
      properties:
        code: { type: string, example: STATEMENT_VERSION_CONFLICT }
        message: { type: string }
```

**공통 규칙**
- 금액은 모두 원 단위 정수입니다.
- 수수료율은 소수점 둘째 자리까지의 문자열로 주고받습니다. 부동소수점 오차를 막기 위해서입니다(NFR2).
- 정산서를 바꾸는 요청(확정, 지급 기록)은 `If-Match`로 version을 받습니다. 버전이 다르면 409를 반환합니다(FR19.5, ADR-014).
- 호스트가 자기 소유가 아닌 정산서를 조회하면 403이 아니라 404를 반환합니다. 정산서가 있는지 자체를 알리지 않기 위해서입니다.
- 오류 응답은 `Error` 스키마를 따릅니다.
- 응답 헤더 `ETag`에 정산서 version을 줍니다.

**U10 오류 코드**(2026-11-29 U10 구현에서 추가, 4절의 추가 변경. 기준: `construction/u10-settlement-statement/functional-design/functional-spec.md` 2절)

| 코드 | HTTP | 언제 |
|---|---|---|
| `VALIDATION_ERROR` | 400 | 형식 오류, `If-Match` 없음, 끝나지 않은 달·운영 시작 전 달 생성 요청 |
| `NOT_FOUND` | 404 | 없음, 호스트에게 남의 것·초안 |
| `STATEMENT_VERSION_CONFLICT` | 409 | `If-Match` version 불일치 |
| `INVALID_STATUS` | 409 | 그 상태에서 할 수 없는 처리 |
| `STATEMENT_STALE` | 409 | 초안이 최신이 아님(반영 안 된 거래·환불이 있음) |
| `RECONCILIATION_WARNING` | 409 | 관련 대사 경고가 있는데 `overrideReason`이 없음. 본문에 경고 목록 |
| `STATEMENT_JOBS_BUSY` | 409 | 초안 생성 요청 때 정산서 작업이 실행 중 |
| `RECONCILIATION_UNAVAILABLE` | 503 | 확정 때 대사 결과를 읽지 못함 |

**U11 오류 코드**(2026-11-29 U11 구현에서 추가, 4절의 추가 변경. 기준: `construction/u11-settlement-dispute/functional-design/functional-spec.md` 2절)

| 코드 | HTTP | 언제 |
|---|---|---|
| `DISPUTE_NOT_ALLOWED` | 409 | 이의를 제기할 수 없는 정산서 상태 |
| `DISPUTE_ALREADY_OPEN` | 409 | 그 정산서에 처리 중인 이의가 이미 있음 |
| `DISPUTE_ALREADY_DECIDED` | 409 | 이미 승인·반려된 이의 |
| `STATEMENT_ALREADY_PROCESSED` | 409 | 정산서가 이미 처리 완료(FR21.1) |

### C9. 정산 서비스 내부 모듈 인터페이스

```yaml
# shared-schema: Python 모듈 경계 (의사 시그니처, 세부는 Functional Design)
CommissionPolicy (U8):
  - "effective_rate_at(at: datetime) -> RateVersion   # 없으면 예외"
SourceTransactionIngestion (U9):
  - "find_source_transactions(accommodation_id, host_id, checkout_month) -> list[SourceTransaction]"
  - "find_refunds_since(position) -> list[SourceRefund]   # 확정 후 환불 조정용"
  - "reconciliation_status() -> ReconciliationResult"
SettlementStatement (U10):
  - "add_adjustment(statement_id | carryover_key, source_type, source_id, amount, reason, actor) -> Adjustment   # (source_type, source_id) 중복 시 기존 반환"
  - "get_statement_state(statement_id) -> StatementState"
```

## 4. 계약 소유와 변경 규칙

- **소유**: 각 계약은 2절 표의 Owner가 소유합니다. 바꾸려면 Owner 단위의 변경으로 진행합니다.
- **추가 변경(안전)**: 사건이나 응답에 필드나 사건 유형을 추가하는 것은 허용됩니다. 소비자는 모르는 필드와 유형을 무시해야 합니다.
- **호환되지 않는 변경**: 필드를 삭제하거나 의미를 바꾸면 `schemaVersion`을 올립니다. 생산자는 한동안 두 버전을 함께 기록하거나, 소비자가 먼저 새 버전을 지원한 뒤에 바꿉니다. REST API는 `/api/v2` 경로를 추가합니다.
- **스키마 변경 절차**: 아웃박스 테이블 변경은 U1의 마이그레이션 파일로만 합니다(ADR-009).
- **시각과 금액**: 사건 발생 시각(`occurredAt`, `paidAt`, `canceledAt` 등)은 UTC로 저장하고, 사건 메시지와 API에서는 ISO 8601 UTC(`Z` 접미사)로 표기합니다. 숙박일, 정산 기준일, 정산 월 같은 날짜와 기간은 KST(Asia/Seoul) 기준으로 판단합니다(AS2). 기간 조회는 KST 기간을 애플리케이션에서 UTC로 바꿔 [시작 포함, 종료 미포함)으로 넘깁니다. 금액은 정수 원입니다(AS1). 세부 규칙은 ADR-015를 따릅니다. (2026-11-28 사람 결정으로 "시각은 모두 KST"에서 변경. 정산 귀속 조건은 바뀌지 않음)

## 5. 오류·지연·재시도 규칙

| 경계 | 실패 상황 | 동작 |
|------|-----------|------|
| C3 기록 | 사건 기록 실패 | 호출한 쪽 트랜잭션 전체를 롤백합니다. 상태 변경만 반영되는 일은 없습니다. |
| C1·C2 수집 | DB 연결 실패 | 다음 주기에 다시 시도합니다(지수 백오프, 최대 5분 간격). 확정 위치는 바뀌지 않습니다. |
| C2 수집 | 사건 형식 오류(필수 필드 없음) | 그 사건을 격리하고 대사의 미처리 범주에 넣습니다. 다른 예약의 수집은 계속하되, 같은 예약의 이후 사건은 보류합니다. 관리자가 재처리하거나 제외합니다(1.4절). |
| C2 수집 | 중복·충돌(같은 결제·같은 예약의 다른 값, 운영 시작 전 환불) | 기존 값을 유지하고 충돌로 기록해 관리자 확인 대상으로 둡니다(1.3절). |
| C4 검증 | 공개 키 없음·서명 오류 | 401을 반환합니다. 키 교체 중에는 두 kid의 공개 키를 함께 둡니다. |
| C7·C8 | 동시 수정 | 409를 반환합니다. 클라이언트는 최신 상태를 다시 조회한 뒤 재요청합니다. |

## 6. 열린 질문

| Contract | Question | Blocks |
|---|---|---|
| C1·C2 | 빈틈 대기 시간 10분과 수집 주기 1분이 적절한지, 실제 트랜잭션 시간을 측정해 조정 | U9 (구현 중 검증) |
| C2 | 격리·보류 사건, 충돌 기록, 빈틈 상태의 저장 구조와 재처리 절차의 세부 | U9 (Functional Design) |
| C2 | 초기 반영 합산 환불이 있는 예약을 정산 항목에 표시하는 방식 | U10 (Functional Design) |
| C7 | 확정 시 대사 경고가 있으면 확정을 막을지, 경고만 할지 | U10 (Functional Design) |
| C5 | 호스트·관리자 계정을 시드 데이터로 만들지, 등록 API를 둘지 | U3 (범위 밖, 구현 시 결정) |
