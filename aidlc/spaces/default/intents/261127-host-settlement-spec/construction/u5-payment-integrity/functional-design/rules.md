# U5 비즈니스 규칙: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서:
> - `inception/requirements-analysis/requirements.md`(FR1, FR2, FR3.1, FR4, FR5.1, FR6, FR7.1, AS7, NFR3, NFR8)
> - `inception/domain-design/decisions.md`(ADR-008, ADR-009, ADR-010, ADR-012, ADR-015)
> - `inception/contract-design/contract-summary.md`(C2, C3, C6)
> - `functional-design-questions.md`(Q1·Q2, 사람 결정 2026-11-29)
> - U4 공통 기능: `ReservationLifecycle`(markPaid, cancelByCustomer), `ReservationInventory`
>
> 사람이 정한 정책은 `rationale`에 "사람 결정 Qn"으로, 이 단계가 정한 기본값은 "기본값"으로 적었습니다(project.md Corrections).

```yaml
rules:
  # ---------- BR1: 결제 (POST /api/payment) ----------
  - id: BR1.1
    statement: 결제는 인증된 고객이 자기 예약에 대해서만 할 수 있습니다.
    category: authorization
    applies_to: POST /api/payment
    trigger: 결제 요청
    logic: "토큰이 없거나 잘못되면 401입니다. 예약의 회원이 토큰의 회원과 다르면 403이고, 아무것도 바꾸지 않으며 시도도 남기지 않습니다. 요청자는 본문이 아니라 토큰으로 판단합니다(C6)."
    violation: 401, 403 p0002
    source: FR7.1
    rationale: FR7.1, 계약 C6. 403 코드는 새 p0002(다른 회원의 예약 결제·취소)입니다. U4·#63의 r0007은 "다른 회원의 예약을 만들 수 없음"(예약 생성) 문구라서, 결제·취소에는 따로 둡니다. 기본값.
  - id: BR1.2
    statement: 결제 요청은 예약 행을 잠근 하나의 트랜잭션에서 처리합니다.
    category: constraint
    applies_to: 결제
    trigger: 결제 요청
    logic: "예약 행을 배타 잠금으로 읽은 뒤 상태를 판단합니다. 결제·취소·만료가 같은 예약에 동시에 오면 차례로 처리되고, 나중 요청은 바뀐 상태를 보고 판단합니다. 잠금 대기가 초과되면 409 l0001입니다(U4와 같은 3초)."
    violation: 409 l0001
    source: FR1.2
    rationale: FR1.2, ADR-010. U4 예약 생성과 같은 잠금 방식입니다. 예약의 @Version도 함께 올라갑니다. 기본값.
  - id: BR1.3
    statement: PENDING 예약만 결제할 수 있습니다.
    category: validation
    applies_to: 결제
    trigger: 잠근 뒤
    logic: "예약이 없으면 404입니다. 예약이 PENDING이 아니면(이미 결제·취소·만료) 409 r0002이고, 새 행을 만들지 않습니다. 같은 결제를 다시 보내도 두 번째는 확정 결제·사건을 더 만들지 않습니다(재결제 멱등)."
    violation: 404, 409 r0002
    source: FR6.1
    rationale: FR6.1(예약당 확정 결제 최대 1건), NFR3. 기존 코드와 같은 코드입니다.
  - id: BR1.4
    statement: 예약에 기존 PENDING 결제 행이 연결돼 있으면 결제를 막습니다.
    category: policy
    applies_to: 결제
    trigger: 잠근 뒤
    logic: "예약의 결제 행이 PENDING(V7 이전 데이터)이면 409 p0003이고, 시도만 남기지 않습니다. 예약은 미결제 만료로 정리됩니다."
    violation: 409 p0003
    source: FR6.1
    rationale: "사람 결정 Q1(보완 답변 1번). PG가 없어(AS7) 상태를 확인할 수 없으므로 이중 결제 가능성을 막습니다."
  - id: BR1.5
    statement: 예약 시점의 숙소·호스트 스냅샷이 없는 예약은 결제를 409로 거부합니다.
    category: policy
    applies_to: 결제
    trigger: 잠근 뒤
    logic: "예약의 accommodation 또는 host가 비어 있으면 409 r0006이고, 결제·시도·사건을 만들지 않습니다."
    violation: 409 r0006
    source: FR5.1
    rationale: 사람 결정 Q2(A). 귀속 없는 결제 완료 사건이 생기지 않게 합니다(FR23.3, 계약 C2). r0006의 기존 문구("숙소의 호스트 정보가 없어 예약할 수 없습니다")는 그대로 씁니다. 사람이 r0006을 지정했으므로 코드를 새로 만들지 않습니다.
  - id: BR1.6
    statement: 금액이 예약 총액과 다르면 결제하지 않고, 실패 시도만 기록합니다.
    category: validation
    applies_to: 결제
    trigger: 금액 비교
    logic: "결제 시도(result AMOUNT_MISMATCH, 요청 금액, 기대 금액, 요청자, 시각)를 기록합니다. 예약·확정 결제·사건은 바뀌지 않습니다. 같은 예약은 뒤에 정확한 금액으로 다시 결제할 수 있습니다. 시도는 결제 요청과 같은 트랜잭션에서 저장하고, 서비스는 예외를 던지지 않고 \"금액 불일치\" 결과를 돌려줍니다. 트랜잭션이 정상 커밋된 뒤 컨트롤러가 400 r0003으로 바꿉니다. REQUIRES_NEW는 쓰지 않습니다(바깥 트랜잭션이 예약 행을 잠근 채라, 시도 행의 예약 외래 키 검사가 같은 행을 기다려 스스로 막힘). 시도 행이 커밋되는지 시험으로 확인합니다(FD 리뷰 1차 Major)."
    violation: 400 r0003
    source: FR6.1
    rationale: FR6.1, FR6.2(결제 완료 시각은 성공 결제에만), ADR-008. 기존에는 FAILED 확정 결제 행이 유일 키를 차지해 재결제가 500이었습니다(기준선 PY3).
  - id: BR1.7
    statement: 결제 성공은 확정 결제, 성공 시도, 예약 상태 전이, 사건 두 건을 한 커밋으로 저장합니다.
    category: constraint
    applies_to: 결제
    trigger: 금액 일치
    logic: >
      같은 트랜잭션에서 다음을 합니다.
      - 확정 결제(COMPLETED, 금액, paidAt = Clock 시각, createdAt = updatedAt = paidAt)를 만듭니다.
      - 성공 시도(SUCCEEDED, paymentId)를 남깁니다.
      - U4 `markPaid`로 PENDING → RESERVED와 상태 변경 사건을 남깁니다.
      - `PAYMENT_COMPLETED` 사건(계약 C2)을 남깁니다.
      어느 하나라도 실패하면 전부 되돌리고, 예약은 PENDING으로 남습니다(결제 없는 확정 예약이 생기지 않음).
    violation: 500 또는 해당 오류, 변화 없음
    source: FR1.2
    rationale: FR1.2, FR4.1, FR6.2. 실패 주입 시험으로 확인합니다.

  # ---------- BR2: 취소 (DELETE /api/payment) ----------
  - id: BR2.1
    statement: 취소는 인증된 고객이 자기 예약에 대해서만 할 수 있습니다.
    category: authorization
    applies_to: DELETE /api/payment
    trigger: 취소 요청
    logic: "토큰이 없으면 401입니다. 예약의 회원과 토큰의 회원이 다르면 403 p0002이고, 아무것도 바꾸지 않습니다."
    violation: 401, 403 p0002
    source: FR7.1
    rationale: FR7.1, C6.
  - id: BR2.2
    statement: 결제 완료된 예약(RESERVED, 확정 결제 COMPLETED)만 취소할 수 있습니다.
    category: validation
    applies_to: 취소
    trigger: 예약 행을 잠근 뒤
    logic: "예약이 없으면 404입니다. 예약이 RESERVED가 아니면 400 r0004이고, 확정 결제가 없거나 COMPLETED가 아니면 400 p0001입니다. 다시 취소해도 환불 기록과 사건이 더 생기지 않습니다."
    violation: 404, 400 r0004, 400 p0001
    source: FR1.1
    rationale: FR1.1, 기존 코드와 같은 코드. 기준선 PY2의 "재취소 4xx".
  - id: BR2.3
    statement: 취소는 결제 상태, 예약 상태, 객실·재고 반환, 환불 기록, 사건 두 건을 한 커밋으로 저장합니다.
    category: constraint
    applies_to: 취소
    trigger: 취소 가능
    logic: >
      같은 트랜잭션에서 다음을 합니다.
      - 확정 결제를 CANCELED로 바꾸고 updatedAt을 남깁니다.
      - 환불 기록(refundAmount = 결제 금액, canceledAt = Clock 시각, reason, cancelType = CUSTOMER_CANCEL, createdAt)을 만듭니다.
      - U4 `cancelByCustomer`로 RESERVED → CANCELED, 객실 해제·재고 반환, 상태 변경 사건을 남깁니다.
      - `PAYMENT_REFUNDED` 사건(refundId = 환불 기록 ID)을 남깁니다.
      어느 하나라도 실패하면 전부 취소 전 상태로 남습니다.
      객실·재고 반환은 U4 `ReservationInventory.release`가 날짜 순 행 잠금으로 합니다(U4 잠금 순서를 그대로 따름).
      기존 만료 배치와의 `@Version` 충돌은 409 l0003이고 전부 되돌립니다.
    violation: 500 또는 해당 오류, 변화 없음
    source: FR1.1
    rationale: FR1.1, FR2.1, FR3.1, FR4.1, ADR-012. 기존 코드는 트랜잭션이 없어 DB에 반영되지 않았습니다(기준선 PY2).
  - id: BR2.4
    statement: 환불 금액은 결제 금액 전액이고, 환불 기록 구조는 부분 환불을 담을 수 있습니다.
    category: calculation
    applies_to: 환불 기록
    trigger: 취소
    logic: "현행 정책은 전액 환불입니다(refundAmount = amount). 기록 쪽은 금액 하나를 따로 저장하므로 부분 환불도 담을 수 있습니다. 한 결제의 환불 합이 결제 금액을 넘지 않는지 코드가 확인합니다."
    violation: 해당 없음
    source: FR2.2
    rationale: FR2.2, 요구사항 범위 밖(취소 수수료 신설 없음).
  - id: BR2.5
    statement: 취소 사유는 선택이고 255자 이하입니다.
    category: validation
    applies_to: 취소 요청 본문
    trigger: 취소 요청
    logic: "reason이 255자를 넘으면 400입니다. 없으면 비워 둡니다."
    violation: 400
    source: FR2.1
    rationale: 기존 열 길이(varchar 255). 기본값.

  # ---------- BR3: 시각과 사건 (FR4, ADR-015, C2) ----------
  - id: BR3.1
    statement: 결제·환불·시도 시각은 주입한 Clock의 UTC 시각이고, 사건 메시지의 시각과 같은 값입니다.
    category: constraint
    applies_to: 결제, 취소
    trigger: 저장
    logic: "paidAt·canceledAt·attemptedAt·createdAt·updatedAt은 한 요청 안에서 Clock에서 한 번 얻어 마이크로초로 자른 값을 씁니다(DATETIME(6)과 같은 정밀도). 예약 상태 변경 사건은 U4 `ReservationLifecycle`이 같은 Clock에서 따로 얻으므로 몇 마이크로초 다를 수 있고, 이 규칙의 대상은 결제 완료·환불 사건입니다. 사건의 occurredAt·paidAt·canceledAt은 같은 값을 ISO 8601 UTC(Z)로 넣습니다. JVM 기본 시간대에 기대지 않습니다."
    violation: 해당 없음
    source: FR4.2
    rationale: ADR-015, 이슈 #8 시각 기준, FR4.2.
  - id: BR3.2
    statement: 결제 완료 사건은 예약 시점 귀속과 확정 결제 값을 담습니다.
    category: constraint
    applies_to: PAYMENT_COMPLETED
    trigger: 결제 성공
    logic: "aggregate PAYMENT(paymentId)입니다. 본문은 reservationId, accommodationId·hostId(예약 스냅샷), checkOutDate, paymentId, amount, paidAt입니다(계약 C2, U9 엄격 모델과 같은 필드)."
    violation: 해당 없음
    source: FR4.1
    rationale: 계약 C2, FR5.1, FR13.1(U9가 paidAt 시점 수수료율을 고정).
  - id: BR3.3
    statement: 환불 사건은 환불 기록 한 건당 한 건입니다.
    category: constraint
    applies_to: PAYMENT_REFUNDED
    trigger: 환불 기록 생성
    logic: "aggregate PAYMENT(paymentId)입니다. 본문은 reservationId, paymentId, refundId(환불 기록 ID), refundAmount, canceledAt, cancelType(CUSTOMER_CANCEL)입니다."
    violation: 해당 없음
    source: FR2.1
    rationale: 계약 C2, ADR-012(refundId가 정산 조정 멱등 키).

  # ---------- BR4: 기존 데이터 (Flyway V7, 사람 결정 Q1) ----------
  - id: BR4.1
    statement: 기존 FAILED·PENDING 결제 행은 지우지 않고, 결제 시도 표에 원래 ID·예약 ID·상태·금액·시각을 그대로 복사합니다.
    category: policy
    applies_to: V7
    trigger: 마이그레이션
    logic: "result LEGACY_FAILED 또는 LEGACY_PENDING, paymentId = 원래 행 ID입니다. 다시 실행해도 같은 행을 두 번 복사하지 않습니다(이미 복사한 paymentId 제외)."
    violation: 해당 없음
    source: FR6.1
    rationale: 사람 결정 Q1 조건(식별자·예약 연결·이력 보존). 마이그레이션 검사상 DELETE가 금지됩니다.
  - id: BR4.2
    statement: 최종 실패(FAILED) 행만 예약 연결을 끊어 재결제를 허용하고, PENDING 행은 연결을 유지합니다.
    category: policy
    applies_to: V7
    trigger: 마이그레이션
    logic: "FAILED 행은 reservation_id를 NULL로 바꿉니다. PENDING 행은 바꾸지 않고, 그 예약의 결제는 BR1.4로 막습니다. 적용 뒤 예약에 연결된 PENDING 결제 수를 로그로 남깁니다(0보다 크면 WARN)."
    violation: 해당 없음
    source: FR6.1
    rationale: "사람 결정 Q1과 보완 답변. FAILED는 금액 불일치로 즉시 확정되는 실패이고, PENDING은 PG가 없어(AS7) 확인할 수 없습니다. 만료 배치가 그 예약을 정리하므로 영구 점유가 없습니다."
  - id: BR4.3
    statement: 마이그레이션 전후의 결제 데이터가 맞는지 시험으로 확인합니다.
    category: constraint
    applies_to: V7
    trigger: 마이그레이션 시험
    logic: >
      V6 상태에 FAILED·PENDING·COMPLETED·CANCELED 행을 넣고 V7을 적용한 뒤 다음을 확인합니다.
      - payment 행 수가 그대로입니다.
      - 시도 표 복사 수가 FAILED + PENDING 수와 같습니다.
      - FAILED만 연결이 끊기고, COMPLETED·CANCELED·PENDING은 그대로입니다.
      - 기존 행의 created_at이 paid_at과 같습니다.
      그다음 연결이 끊긴 예약을 정확한 금액으로 결제하면 확정 결제가 1건 생기고, 다시 보내면 409입니다(재결제 멱등).
      예약에 연결된 PENDING이 남으면 마이그레이션 실행기가 WARN 로그를 남기는지도 확인합니다.
    violation: 시험 실패
    source: FR6.1
    rationale: 사람 결정 Q1 조건(전후 정합성, 재결제 멱등성).

  # ---------- BR5: 정산 쪽 영향 (U9·U10) ----------
  - id: BR5.1
    statement: 대사(U9)의 기존 스키마 질의는 바뀐 결제 구조에서도 같은 의미로 동작합니다.
    category: constraint
    applies_to: U9 source_payments_by_day, source_refunds_by_day, source_backfill_targets
    trigger: 대사
    logic: "결제 수는 COMPLETED·CANCELED이고 paid_at이 있는 행이며, 연결이 끊긴 FAILED 행은 빠집니다. 환불 수는 payment_cancel의 canceled_at 기준이고 새 행은 늘 채워집니다. 초기 반영 대상은 예약과 결합하므로 연결이 끊긴 행은 빠집니다. 질의를 바꿀 필요가 없음을 시험으로 확인합니다. 단, 초기 반영 대상 질의는 결제 상태를 거르지 않으므로, 연결을 유지한 기존 PENDING 행에 paid_at이 있으면 잘못 셀 수 있습니다. 그래서 그 질의에 결제 상태 조건(COMPLETED·CANCELED)을 더합니다(U9 질의를 U5가 고침, FD 리뷰 1차)."
    violation: 해당 없음
    source: FR6.1
    rationale: U9 대사 규칙의 근거("결제 표 구조는 U5에서 바뀌므로 U5가 질의를 함께 고침"). 확인 결과 바꿀 필요가 없습니다.
  - id: BR5.2
    statement: 실제 결제·취소 API로 만든 사건으로 정산서 흐름(U9 수집 → U10 정산서·환불 조정)을 한 번 더 확인합니다.
    category: constraint
    applies_to: 끝단 간 검증
    trigger: 단위 확인
    logic: "고객 토큰으로 결제·취소한 사건을 U9가 수집하면 원천 거래·원천 환불이 생깁니다. U10이 그 달 정산서를 만들고 확정한 뒤, 확정 뒤의 취소는 환불 조정이 됩니다."
    violation: 시험 실패
    source: FR1.1
    rationale: 이슈 #8 완료 조건, bolt-plan B6("U5·U6 확인 때 실제 사건으로 다시 확인").

  # ---------- BR6: 변경 전 특성 시험 (NFR8) ----------
  - id: BR6.1
    statement: 결제·취소 코드를 바꾸기 전에 지금 동작을 고정하는 특성 시험을 먼저 만들고, 바꾼 뒤에도 의도한 변경 외에는 같은지 확인합니다.
    category: constraint
    applies_to: 결제·취소
    trigger: 구현 시작 전
    logic: "정상 결제 응답 필드, 금액 불일치, 이미 결제된 예약, 결제 전 취소, 재취소의 응답 코드와 응답 형식을 기록합니다. 바뀌는 것(인증 401·403, 재결제 허용, 트랜잭션)은 시험에 의도한 변경으로 적습니다."
    violation: 시험 실패
    source: FR1.1
    rationale: NFR8, unit-of-work U5 구현 메모(U4와 같은 방식).
```

## 규칙 요약

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 결제 | BR1.1~BR1.7 | 토큰 본인 확인, 예약 행 잠금, PENDING만, 기존 PENDING 결제 차단(Q1), 귀속 없음 409(Q2), 금액 불일치는 시도만 기록, 성공은 한 커밋 |
| BR2 취소 | BR2.1~BR2.5 | 토큰 본인 확인, 결제 완료 예약만, 한 커밋(결제·예약·재고·환불 기록·사건), 전액 환불, 사유 255자 |
| BR3 시각·사건 | BR3.1~BR3.3 | Clock UTC 한 값, 결제 완료 사건 필드, 환불 한 건당 사건 한 건 |
| BR4 기존 데이터 | BR4.1~BR4.3 | 복사해 보존, FAILED만 연결 해제, 전후 대조·재결제 멱등 시험 |
| BR5 정산 영향 | BR5.1~BR5.2 | U9 질의 그대로 동작, 실제 사건으로 정산서 흐름 재확인 |
| BR6 특성 시험 | BR6.1 | 바꾸기 전 동작 고정 |
