# U9 기능 명세: 원천 사건 수집 (u9-source-ingestion)

> 데이터 모양은 `entities.md`, 판단 규칙은 `rules.md`가 기준입니다. 이 문서는 흐름과 상태 전이의 기준입니다.
> 사용자 스토리 문서는 없습니다. 근거는 FR13.1, FR14.4, FR22.1, FR23.3, NFR7과 계약 1.1~1.4절, C2, C7, C9입니다.

## 1. 범위

| 포함 (U9) | 포함하지 않음 |
|---|---|
| 아웃박스 수집, 빈틈 추적, 확정 위치 | 정산서·정산 항목·조정(U10) |
| 원천 거래·원천 환불, 수수료율 고정, 만료 제외, 상태 이력 저장 | 사건 생산(U4·U5·U6·U7) |
| 격리·충돌·보류와 관리자 재처리 | 운영 시작 시각 결정(B7 직전 사람) |
| 귀속 확인 목록과 관리자 지정 | 늦게 발견된 거래·확정 차단 정책(U10) |
| 대사(네 범주), U10용 조회 함수 | 수집 지연 알림(운영 국면) |
| 끝단 간 검증 단계(`verify.sh` 단계 3) | |

## 2. 구현 순서: 워킹 스켈레톤 먼저 (bolt-plan B2, 이슈 #6)

1. **얇은 경로**:
   - Spring 테스트가 트랜잭션 안에서 U2 기록 기능으로 `PaymentCompleted`를 커밋하고, 실제 예약 API로 예약을 만들어 `ReservationStatusChanged`도 남깁니다.
   - Python 수집 한 번이 두 사건을 읽어, 원천 거래(수수료율 고정)와 상태 이력을 만들고 확정 위치를 올립니다.
   - `verify.sh` 단계 3이 이 경로를 실행합니다.
2. 나머지를 같은 단위 안에서 만듭니다. 빈틈 대기·만료·늦은 커밋, 중복, 격리·보류·재처리, 환불·만료·초기 반영, 귀속 확인, 대사, 관리자 API 순서입니다.
3. U9 단위 확인 때 사람이 끝단 간 스켈레톤을 승인합니다(project.md `## Walking Skeleton`).

## 3. 흐름

### 3.1 수집 실행 (BR1, BR2, BR3.4)

1. 트랜잭션을 시작하고 이름 잠금 `source_ingestion`을 잡습니다.
2. `ingestion_state`를 읽습니다(committedPosition = P, scannedPosition = S).
3. 미해결 빈틈(PENDING·EXPIRED)의 순번으로 아웃박스를 조회하고, 있는 사건을 처리합니다(3.2). 그 빈틈은 RESOLVED(EVENT_ARRIVED)가 됩니다.
4. `sequence > S`인 사건을 순번 순서로 500건까지 읽고, 하나씩 처리합니다(3.2). S를 읽은 최대 순번으로 올립니다.
5. (이전 S, 읽은 최대 순번] 안의 빈 순번 중 기록이 없는 것을 PENDING으로 기록합니다.
6. 대기 시간을 넘긴 PENDING을 EXPIRED로 바꿉니다.
7. status=OPEN이고 kind=HELD인 보류 사건을 순번 순서로 다시 처리합니다(BR3.4). MALFORMED·CONFLICT는 자동으로 다시 시도하지 않습니다.
8. 확정 위치를 BR1.3대로 올리고, lastRunAt을 남기고, 커밋합니다.
9. 결과 한 줄을 로그로 남깁니다(읽은 수, 반영·중복·무시·격리·보류 수, 새 빈틈, 확정 위치).

- 연결·잠금 같은 DB 운영 오류가 나면 전체를 롤백하고, 다음 주기에 같은 위치부터 다시 합니다. 확정 위치와 반영 결과가 늘 함께 커밋되므로 다시 해도 중복이 없습니다.
- 사건 하나의 예상하지 못한 오류(저장 범위 초과, 무결성 오류, 코드 오류)는 그 사건의 저장점까지만 되돌리고 MALFORMED(UNEXPECTED_ERROR)로 격리합니다. 그래서 수집은 멈추지 않습니다(BR3.5).

### 3.2 사건 하나 처리

1. eventId가 `processed_event`에 있으면 끝입니다(BR2.1). 보류 재시도(7단계)는 예외로, 그 행을 갱신합니다.
2. eventType을 모르면 IGNORED입니다(BR2.2). schemaVersion ≠ 1이면 격리입니다(BR2.3).
3. 본문 형식을 검사하고, 틀리면 MALFORMED로 격리합니다(BR3.1).
4. 예약 ID를 읽을 수 있고 그 예약에 OPEN 형식 오류·충돌이 있으면 HELD입니다(BR3.2). `ReservationStatusChanged`는 제외합니다.
5. 유형별 규칙을 적용합니다.
   - PaymentCompleted: BR4
   - PaymentRefunded: BR5
   - ReservationExpired: BR6.1
   - ReservationStatusChanged: BR6.2
   - SettlementBackfilled: BR7
6. 결과를 `processed_event`에 기록합니다. 값은 APPLIED, DUPLICATE, IGNORED, QUARANTINED, HELD 중 하나입니다. 관리자 제외 뒤에는 EXCLUDED가 됩니다.

### 3.3 관리자 처리 (BR1.6, BR3.3, BR8)

모두 ADMIN 토큰이 필요하고, 수집 잠금을 잡고 처리합니다. 그래서 실행 중인 수집과 겹치지 않습니다.

| API | 하는 일 |
|---|---|
| `GET /admin/quarantined-events?status=OPEN&kind=` | 격리·충돌·보류 목록(본문 제외, 사유·예약·순번). kind로 거를 수 있음 |
| `POST /admin/quarantined-events/{eventId}/resolution` | 대상은 OPEN인 모든 kind입니다. RETRY는 아웃박스에서 다시 읽어 처리하고, 실패하면 409입니다. NO_COMMISSION_RATE는 `commissionRateVersionId`를 함께 보냅니다(사람 결정). EXCLUDE는 사유와 함께 제외합니다. 해결 뒤 그 예약의 HELD를 다시 처리합니다 |
| `GET /admin/attribution-reviews?status=OPEN` | 귀속 확인 목록 |
| `POST /admin/attribution-reviews/{id}/resolve` | ATTRIBUTE: 필수 값으로 원천 거래를 만들고, 결제 시각 수수료율이 없으면 `commissionRateVersionId`를 함께 받습니다. EXCLUDE: 정산 제외입니다. 둘 다 끝나면 그 예약의 HELD를 다시 처리합니다 |
| `GET /admin/reconciliation` | 대사 결과 |
| `POST /admin/reconciliation/gaps/{sequence}/confirm-rollback` | 만료 빈틈을 롤백으로 확인 |

### 3.4 대사 (BR9)

1. 정산 쪽 건수를 정산 스키마에서 KST 날짜별로 셉니다. 원천 거래(EVENT)와 원천 환불은 그것을 만든 사건의 occurredAt, 만료는 occurredAt 기준입니다.
2. 원천 쪽 건수를 기존 스키마에서 읽기 전용으로 셉니다.
   - 결제: `payment.status`가 COMPLETED 또는 CANCELED이고 paid_at이 있는 행(환불된 결제도 결제 사건이 있음), paid_at 기준(BR9.1). 시험 사례: 환불된 결제가 불일치로 잡히지 않음, 만료 뒤 갱신된 예약
   - `payment_cancel`: canceled_at 기준
   - `reservation.cancel_type=UNPAID_EXPIRED`: updated_at 기준
   - 운영 시작 시각이 있으면 그 이후만 셉니다.
3. 초기 반영·확인 대기·미처리 건수를 셉니다.
4. 날짜·유형별로 다른 곳을 불일치 목록으로 돌려줍니다.

원천 쪽 결제 표 구조는 U5에서 바뀝니다(확정 결제 분리). U5는 대사 원천 쪽 질의도 함께 바꿉니다.

## 4. 상태 기계

```mermaid
stateDiagram-v2
    state "빈틈" as Gap {
        [*] --> PENDING: 읽은 범위 안 빈 순번
        PENDING --> RESOLVED: 사건 나타남
        PENDING --> EXPIRED: 대기 시간 초과
        EXPIRED --> RESOLVED: 사건 나타남 / 관리자 롤백 확인
    }
    state "격리 사건" as Q {
        [*] --> OPEN: 형식 오류·충돌·보류
        OPEN --> RESOLVED: 재처리 성공 / 보류 자동 반영
        OPEN --> EXCLUDED: 관리자 제외
    }
    state "귀속 확인" as R {
        [*] --> R_OPEN: NEEDS_REVIEW 사건
        R_OPEN --> ATTRIBUTED: 관리자 지정
        R_OPEN --> R_EXCLUDED: 관리자 제외
    }
```

텍스트로 쓰면 다음과 같습니다.
- 빈틈: PENDING → RESOLVED(사건 도착) 또는 EXPIRED(시간 초과). EXPIRED → RESOLVED(사건 도착 또는 관리자 롤백 확인)
- 격리 사건: OPEN → RESOLVED(재처리 성공, 보류 자동 반영) 또는 EXCLUDED(관리자 제외)
- 귀속 확인: OPEN → ATTRIBUTED(지정) 또는 EXCLUDED(제외)

모든 최종 상태는 되돌리지 않고, 행을 지우지 않습니다(NFR5).

## 5. 오류와 경계 사례

| 경우 | 동작 |
|---|---|
| 낮은 순번 사건이 늦게 커밋됨(10분 안) | 그 순번은 PENDING이고 확정 위치는 그 아래에 멈춤. 도착하면 처리하고 RESOLVED |
| 10분 뒤 커밋됨 | EXPIRED 뒤에도 매 실행 재조회. 도착하면 처리하고 RESOLVED |
| 롤백된 순번 | EXPIRED로 남아 대사 미처리. 관리자가 롤백 확인 |
| 같은 사건 두 번 | DUPLICATE도 아님. eventId가 있으면 아무것도 하지 않음 |
| 같은 결제를 다른 사건으로 다시 보냄 | 값이 같으면 DUPLICATE, 다르면 CONFLICT |
| 결제보다 환불이 먼저 읽힘 | HELD. 결제가 반영된 실행 끝에 자동 반영 |
| 형식 오류 사건 | MALFORMED 격리. 같은 예약의 이후 결제·환불·만료·초기 반영은 HELD |
| 결제 시각에 유효한 수수료율 없음 | CONFLICT(NO_COMMISSION_RATE). 관리자가 RETRY하면서 기존 버전 하나와 사유를 지정하면, 지정자·사유와 함께 원천 거래를 만듦(사람 결정 2026-11-29) |
| 결제가 없을 것이 확정된 예약의 환불(결제 없는 초기 반영, 제외된 귀속 확인) | CONFLICT(REFUND_WITHOUT_PAYMENT). 관리자가 EXCLUDE |
| 저장 범위를 넘는 값, 예상하지 못한 오류 | 그 사건만 MALFORMED로 격리하고 수집 계속 |
| 기존 스키마에 접속할 수 없음 | 실행 실패, 다음 주기 재시도(계약 5절), 경고 로그 |

## 6. 끝단 간 테스트용 스키마와 정리 (이 단계 배정 결정)

| 대안 | 방법 | 판단 |
|---|---|---|
| A. 단계 3 전용 격리 스키마 두 개 | `${VERIFY_DB_NAME}_e2e`(기존 서비스, Flyway V1~최신)와 `${VERIFY_DB_NAME}_e2e_stl`(정산, Alembic)를 단계 3에서 만들고 끝나면 지움 | **채택** |
| B. 단계 1·2의 스키마를 이어 씀 | 단계 1이 끝날 때 지우므로 순서가 얽히고, 앞 단계 테스트 데이터가 섞임 | 거절 |
| C. 개발 스키마 | 금지(Main 지시, 격리 규칙) | 거절 |

절차(`verify.sh` 단계 3)는 다음과 같습니다.
1. 두 스키마를 지우고 다시 만듭니다. 이름 규칙은 기존과 같고, 개발 스키마 이름이면 멈춥니다. `trap`으로 끝나거나 중단되면 지웁니다.
2. 기존 서비스 스키마에 Flyway를 적용하고, 정산 스키마에 Alembic을 적용합니다.
3. Spring 쪽: 끝단 간 생산 테스트(yeogi-customer, `@SpringBootTest`)가 다음을 합니다. 만든 ID와 사건 ID는 `build/e2e/fixture.json`에 씁니다.
   - 실제 예약 API로 예약을 만듭니다. 이때 U4가 `ReservationStatusChanged`를 커밋합니다.
   - 테스트 코드가 트랜잭션 안에서 U2 기록 기능으로 그 예약의 `PaymentCompleted`를 기록합니다. 실제 결제 API의 사건 기록은 U5가 만들므로, 지금은 테스트가 생산자 역할을 합니다. U5 뒤에는 결제 API 호출로 바꿉니다.
   - 늦은 커밋도 재현합니다. 트랜잭션 X가 사건을 기록하고 커밋하기 전에 트랜잭션 Y가 다음 순번 사건을 커밋합니다. X는 Python 수집 첫 실행 뒤에 커밋되도록 수집 신호를 기다립니다.
4. Python 쪽: 끝단 간 pytest(`tests/e2e/`)가 수수료율 버전을 넣고 수집을 한 번 실행합니다. 그리고 다음을 확인합니다.
   - 원천 거래 1건(사건 값, 결제 시각 기준 수수료율)
   - 상태 이력 1건(CREATED)
   - 확정 위치 = 마지막 순번
   - 같은 실행을 다시 해도 변화 없음
   - 늦은 커밋: 첫 실행에서는 X의 순번이 PENDING 빈틈이고 확정 위치가 그 아래에 멈춤. X 커밋 뒤 실행에서 X를 처리하고 빈틈은 RESOLVED, 확정 위치는 끝까지 올라감
5. 끝나면 두 스키마를 지우고 고정 파일을 지웁니다.

## 7. 수집 실행 위치

- 정산 서비스 프로세스 안의 주기 작업으로 실행합니다. 설정으로 켜고 끄며, 기본 주기는 60초입니다(BR1.4·BR1.1, 값은 NFR 단계).
- 같은 함수를 명령줄 진입점(한 번 실행)으로도 부를 수 있게 합니다. 테스트와 끝단 간 단계가 씁니다.
- 여러 인스턴스가 켜도 이름 잠금으로 한 번에 하나만 처리합니다(BR1.1).

## 8. 알려진 한계(범위 밖)

- 운영 시작 시각을 정하기 전에는 다음 두 가지가 적용되지 않습니다. 정상 동작입니다.
  - 운영 시작 전 환불 충돌 검사(BR5.3)
  - 초기 반영 원천 쪽 건수
- 원천 쪽 대사 질의는 지금 결제 표 구조를 기준으로 합니다. U5가 결제 구조를 바꿀 때 함께 고칩니다.
- 정산 서비스 계정의 기존 스키마 읽기 권한 부여는 운영 국면에서 사람이 합니다(ADR-002). 검증은 검증용 계정으로 합니다.
- 수집 지연·미처리 누적 알림은 없습니다. 대사 조회와 로그로 확인합니다.

## 9. ER 보기 (entities.md에서 옮김)

```mermaid
erDiagram
    COMMISSION_RATE_VERSION ||--o{ SOURCE_TRANSACTION : "fixed at paidAt"
    SOURCE_TRANSACTION ||--o{ SOURCE_REFUND : refunds
    SOURCE_TRANSACTION |o--o| ATTRIBUTION_REVIEW : "created by resolve"
    PROCESSED_EVENT ||--o| QUARANTINED_EVENT : "not applied"
    INGESTION_STATE ||--o{ OUTBOX_GAP : tracks
```

텍스트로 쓰면 다음과 같습니다.
- 수수료율 버전(U8) 1 → 원천 거래 여러 개(결제 시각 기준 고정)
- 원천 거래 1 → 원천 환불 여러 개
- 귀속 확인 건 → 지정되면 원천 거래 하나
- 읽은 사건 → 반영되지 않았으면 격리 사건 하나
- 확정 위치 ↔ 빈틈 목록

## 10. 규칙 요약 (rules.md에서 옮김)

- BR1: 직렬 실행 500건, 대기 빈틈 10분, 확정 위치, 만료 빈틈 재조회, 관리자 롤백 확인
- BR2: eventId 멱등, 모르는 유형 무시, 모르는 버전 격리
- BR3: 형식 오류 격리(열 범위), 같은 예약 보류, 재처리·제외, 보류 자동 재시도, 독 사건 격리
- BR4: 원천 거래, 결제 시각 수수료율 고정, 중복·충돌
- BR5: 원천 환불, 결제 전 보류, 운영 시작 전 환불 충돌, 초과 환불 충돌
- BR6: 만료 제외, 상태 이력 저장
- BR7: 초기 반영 확정·확인 필요, 예약 ID 멱등
- BR8: 관리자 귀속 지정·제외
- BR9: 대사 네 범주, KST 날짜
- BR10: U10용 조회 함수
