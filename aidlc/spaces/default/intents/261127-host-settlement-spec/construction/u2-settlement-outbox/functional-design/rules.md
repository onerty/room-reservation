# U2 비즈니스 규칙: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `inception/contract-design/contract-summary.md`(1.1절, C1, C2, C3, 4절, 5절), `inception/domain-design/components.md`(SettlementOutbox), `inception/domain-design/decisions.md`(ADR-003, ADR-015), `inception/requirements-analysis/requirements.md`(FR4.1, NFR3, NFR5, NFR7)
>
> 프로젝트 원칙(project.md Corrections)에 따라, 바꾸기 쉬운 세부 사항은 질문 없이 기본값으로 정했습니다. 근거는 `rationale`에 남겼습니다.

```yaml
rules:
  # ---------- BR1: 기록 요청 검증 ----------
  - id: BR1.1
    statement: 사건 기록은 호출한 쪽의 트랜잭션 안에서만 할 수 있습니다.
    category: constraint
    applies_to: 사건 기록 (C3 record)
    trigger: 기록 호출
    logic: IF 진행 중인 트랜잭션이 없으면 THEN 기록하지 않고 예외를 냅니다. 새 트랜잭션을 열지 않습니다.
    violation: "트랜잭션 없음 예외. 사건을 저장하지 않음"
    source: FR4.1
    rationale: 계약 C3의 MANDATORY 전파입니다. 상태 변경과 사건이 따로 커밋되면 사건 누락이나 유령 사건이 생깁니다(NFR7).
  - id: BR1.2
    statement: 사건 유형은 알려진 유형이어야 합니다.
    category: validation
    applies_to: SettlementEvent.eventType
    trigger: 기록 호출
    logic: >
      IF eventType이 비어 있거나, 50자를 넘거나, 알려진 유형 목록
      (PAYMENT_COMPLETED, PAYMENT_REFUNDED, RESERVATION_EXPIRED, RESERVATION_STATUS_CHANGED, SETTLEMENT_BACKFILLED)에 없으면
      THEN 거부합니다.
    violation: "잘못된 인자 예외. 호출한 쪽 트랜잭션은 호출한 쪽이 처리(보통 롤백)"
    source: FR4.1
    rationale: >
      저장 문자열은 계약 1.2·1.3절이 명시한 `SETTLEMENT_BACKFILLED`와 같은 UPPER_SNAKE_CASE이고, 계약 C2의 메시지 이름
      (PaymentCompleted, PaymentRefunded, ReservationExpired, ReservationStatusChanged, SettlementBackfilled)과 순서대로 1:1 대응합니다.
      U9도 이 값으로 사건을 구분합니다. 오타 난 유형은 소비자가 "처음 보는 유형"으로 무시해 사건이 조용히 사라지므로 기록 쪽에서 막습니다.
      유형을 추가할 때는 이 목록과 계약 C2를 함께 바꿉니다(계약 4절의 추가 변경).
  - id: BR1.5
    statement: 사건 유형과 집합체 유형의 조합, 그리고 본문이 계약 C2의 해당 메시지 스키마를 따르는지는 호출하는 단위가 책임집니다.
    category: policy
    applies_to: 사건 기록 (C3 record)
    trigger: 기록 호출
    logic: >
      기록 라이브러리는 BR1.2~BR1.4의 공통 형식만 검사하고, 유형별 필수 필드나 유형과 집합체의 조합은 검사하지 않습니다.
      호출 단위(U4~U7)는 자기 사건의 본문을 C2 스키마대로 만들고, 그 단위의 테스트로 필수 필드를 확인합니다.
    violation: 해당 없음(라이브러리에서 검사하지 않음). 형식이 틀린 사건은 U9가 격리합니다(계약 1.4절).
    source: FR4.1
    rationale: 계약 C3이 "payload는 C2의 해당 메시지 스키마를 따름"을 호출 계약으로 둡니다. 유형별 스키마 검사를 공통 모듈에 넣으면 사건 유형을 추가할 때마다 U2를 바꿔야 해 경계(U2 경계: 어떤 사건을 기록할지는 호출 단위가 정함)가 흐려집니다.
  - id: BR1.3
    statement: 집합체 유형은 RESERVATION 또는 PAYMENT이고, 집합체 ID는 양의 정수입니다.
    category: validation
    applies_to: SettlementEvent.aggregateType, aggregateId
    trigger: 기록 호출, 저장
    logic: IF aggregateType이 두 값이 아니거나 aggregateId가 1 미만이면 THEN 거부합니다. DB 검사 제약으로 한 번 더 막습니다.
    violation: "잘못된 인자 예외"
    source: FR4.1
    rationale: 계약 C1의 values 목록입니다.
  - id: BR1.4
    statement: 발생 시각과 본문은 반드시 있어야 하고, 본문은 JSON 객체로 직렬화됩니다.
    category: validation
    applies_to: occurredAt, payload
    trigger: 기록 호출
    logic: >
      IF occurredAt이 없거나 payload가 없으면 거부합니다.
      IF payload를 직렬화한 결과가 JSON 객체가 아니거나(배열·문자열·숫자 등) 64KiB를 넘으면 거부합니다.
      IF payload 최상위에 봉투 필드 이름(eventId, eventType, schemaVersion, occurredAt)이 있으면 거부합니다.
    violation: "잘못된 인자 예외"
    source: FR4.1
    rationale: 64KiB는 C2 메시지 중 가장 큰 SettlementBackfilled보다 충분히 큰 상한입니다. 비정상적으로 큰 본문이 결제 트랜잭션을 길게 만드는 것을 막습니다. 봉투 금지는 BR3.1 참조.

  # ---------- BR2: 기록 값 ----------
  - id: BR2.1
    statement: 사건 ID는 기록 라이브러리가 무작위 UUID로 만들고 호출한 쪽에 돌려줍니다.
    category: policy
    applies_to: SettlementEvent.eventId
    trigger: 기록 호출
    logic: 버전 4 UUID를 만들어 소문자 36자 표기로 저장하고, 같은 값을 반환합니다. 호출한 쪽이 지정할 수 없습니다.
    violation: 해당 없음. 드문 충돌은 유일 제약 위반 예외로 트랜잭션 전체가 롤백됩니다.
    source: FR4.1, NFR3
    rationale: 계약 C3의 반환값(eventId)입니다. 소비자(U9)가 같은 사건을 다시 읽어도 중복 반영하지 않게 하는 멱등 키라(NFR3, C2 처리 규칙) 기록 쪽에서 재사용하지 않습니다.
  - id: BR2.2
    statement: 순번은 DB가 발급하며, 순번이 커밋 순서와 같다고 보장하지 않습니다.
    category: policy
    applies_to: SettlementEvent.sequence
    trigger: 저장
    logic: >
      순번은 저장할 때 DB 자동 증가 값으로 정해집니다. 기록 라이브러리는 순번을 정하거나 미리 읽지 않습니다.
      롤백된 기록의 순번은 다시 쓰지 않으므로 빈틈이 남습니다.
    violation: 해당 없음
    source: NFR7
    rationale: 계약 1.1절의 결정입니다. 직렬화해 빈틈 없는 순번을 만들면 결제·취소 트랜잭션이 서로 기다립니다(거절한 대안). 빈틈과 늦은 커밋은 소비자(U9)가 빈틈 추적으로 처리합니다.
  - id: BR2.3
    statement: 발생 시각은 UTC 순간값으로 받아 마이크로초 단위로 버림해 저장합니다.
    category: calculation
    applies_to: SettlementEvent.occurredAt
    trigger: 기록 호출
    logic: 받은 순간값의 마이크로초 아래 자릿수를 버리고, UTC 시각으로 저장합니다. 실행 환경(JVM 기본 시간대, KST·UTC)과 관계없이 같은 값이 저장됩니다.
    violation: 해당 없음
    source: FR4.1
    rationale: ADR-015와 이슈 #3의 시각 기준입니다. DB 타입의 정밀도가 마이크로초입니다. 반올림 대신 버림을 써서 저장값이 실제 순간보다 늦지 않게 합니다.
  - id: BR2.4
    statement: 스키마 버전은 1로 기록합니다.
    category: policy
    applies_to: SettlementEvent.schemaVersion
    trigger: 기록 호출
    logic: 지금 기록하는 모든 사건의 schemaVersion은 1입니다.
    violation: 해당 없음
    source: FR4.1
    rationale: 계약 C3 시그니처에 버전 인자가 없고 C2의 현재 버전이 1입니다. 호환되지 않는 변경이 생기면 그때 버전 인자를 추가합니다(계약 4절).

  # ---------- BR3: 본문 형식 ----------
  - id: BR3.1
    statement: 사건 봉투(eventId, eventType, schemaVersion, occurredAt)는 컬럼에만 두고, 본문에는 사건 유형별 필드만 둡니다.
    category: policy
    applies_to: SettlementEvent.payload
    trigger: 기록 호출
    logic: C2 메시지는 "봉투 컬럼 + payload의 필드"로 구성됩니다. payload에 봉투 필드를 넣으면 거부합니다(BR1.4).
    violation: "잘못된 인자 예외"
    source: FR4.1
    rationale: 같은 값을 두 곳에 두면 서로 달라질 수 있습니다. U9는 컬럼과 payload를 합쳐 C2 메시지로 해석합니다.
  - id: BR3.2
    statement: 본문의 시각은 ISO 8601 UTC(Z 접미사) 문자열로, 금액과 ID는 정수로 직렬화합니다.
    category: policy
    applies_to: SettlementEvent.payload
    trigger: 기록 호출
    logic: 본문 객체의 순간값(Instant)은 "2026-11-30T15:00:00Z" 형식, 날짜(LocalDate)는 "2026-11-30" 형식으로 씁니다. 숫자 순간값(epoch)으로 쓰지 않습니다.
    violation: 해당 없음(직렬화 설정 불변식, 테스트로 검증)
    source: FR4.1
    rationale: 계약 4절의 "사건 메시지의 시각은 ISO 8601 UTC(Z)"입니다.

  # ---------- BR4: 보존과 조회 ----------
  - id: BR4.1
    statement: 기록한 사건은 수정하거나 삭제하지 않습니다.
    category: constraint
    applies_to: SettlementEvent
    trigger: 항상
    logic: 기록 라이브러리와 조회 기능에 수정·삭제 경로를 두지 않습니다. 마이그레이션에도 이 표의 삭제·데이터 삭제 구문을 두지 않습니다.
    violation: 해당 없음(경로 자체가 없음). 권한 분리는 NFR·Infrastructure Design에서 정합니다.
    source: NFR5
    rationale: 계약 C1 retention "삭제하지 않음", 상태 이력 겸용(ADR-003).
  - id: BR4.2
    statement: 순차 조회는 주어진 위치보다 큰 순번의 사건을 순번 오름차순으로 최대 500건 돌려줍니다.
    category: policy
    applies_to: 사건 순차 조회
    trigger: 조회 호출
    logic: >
      IF after가 0 미만이거나 limit이 1~500 밖이면 거부합니다.
      ELSE sequence > after인 사건을 sequence 오름차순으로 limit건까지 돌려줍니다. 결과에 빈틈이 있어도 채우거나 기다리지 않습니다.
    violation: "잘못된 인자 예외"
    source: NFR7
    rationale: 계약 1.1절의 소비 방식(최대 500건)과 같습니다. 정산 서비스(U9)는 표를 직접 읽으므로, 이 조회는 Java 쪽 확인과 테스트에 씁니다. 빈틈 판단은 소비자 책임입니다.
  - id: BR4.3
    statement: 예약·결제 한 건에 기록된 사건은 순번 오름차순으로 조회합니다.
    category: policy
    applies_to: 집합체별 사건 조회
    trigger: 조회 호출
    logic: (aggregateType, aggregateId)가 같은 사건을 sequence 오름차순으로 모두 돌려줍니다. BR1.3과 같은 값 검사를 합니다.
    violation: "잘못된 인자 예외"
    source: FR4.1
    rationale: >
      아웃박스는 상태 이력의 원천입니다(ADR-003). 계약 C2에서 변경 전·후 상태와 원인 필드를 가진 사건은 예약의
      RESERVATION_STATUS_CHANGED뿐입니다. 결제 쪽 사건(PAYMENT_COMPLETED, PAYMENT_REFUNDED)은 무엇이 언제 일어났는지만 담습니다.
      이 조회는 기록된 사건을 그대로 돌려줄 뿐 전·후 상태를 만들어 내지 않습니다. 결제 상태 이력에 필요한 내용은 FR4.1을 함께 맡은 U5가
      자기 사건 본문에 담습니다(story map FR4.1: 기록 수단은 U2, 기록 시점과 내용은 각 단위). 계약 C1의 집합체 인덱스를 씁니다.
```

## 규칙 요약

| ID | 규칙 | 종류 | 근거 |
|---|---|---|---|
| BR1.1 | 호출한 쪽 트랜잭션 안에서만 기록 | constraint | FR4.1, C3 |
| BR1.2 | 알려진 사건 유형 5종(UPPER_SNAKE_CASE)만 | validation | FR4.1, C2 |
| BR1.3 | 집합체 유형 2종, ID > 0 | validation | FR4.1, C1 |
| BR1.4 | 시각·본문 필수, 본문은 64KiB 이하 JSON 객체, 봉투 필드 금지 | validation | FR4.1 |
| BR1.5 | 유형별 본문 스키마·유형과 집합체 조합은 호출 단위 책임 | policy | FR4.1, C3 |
| BR2.1 | 사건 ID는 라이브러리가 UUID로 생성·반환 | policy | FR4.1, NFR3, C3 |
| BR2.2 | 순번은 DB 발급, 커밋 순서·빈틈 없음은 보장 안 함 | policy | NFR7, 1.1절 |
| BR2.3 | 시각은 UTC, 마이크로초 버림 | calculation | FR4.1, ADR-015 |
| BR2.4 | 스키마 버전 1 | policy | FR4.1, C3 |
| BR3.1 | 봉투는 컬럼에만 | policy | FR4.1, C2 |
| BR3.2 | 본문 시각은 ISO 8601 UTC Z | policy | FR4.1, 4절 |
| BR4.1 | 수정·삭제 없음 | constraint | NFR5 |
| BR4.2 | 순차 조회 after·limit(최대 500) | policy | NFR7, 1.1절 |
| BR4.3 | 집합체별 사건 조회(전·후 상태는 본문에 있는 경우만) | policy | FR4.1 |
