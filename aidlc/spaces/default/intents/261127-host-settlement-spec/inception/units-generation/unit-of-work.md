# 작업 단위 (Unit of Work): 숙소 운영자 정산 기능

> 근거 문서: `inception/domain-design/components.md` (components), `inception/domain-design/decisions.md` (decisions), `inception/requirements-analysis/requirements.md` (requirements)
>
> 이 단계에서는 컴포넌트를 구현 단위로 묶고 단위 사이의 의존 관계(DAG)만 정합니다. 구현 순서와 첫 Bolt는 Delivery Planning에서 정합니다.
> 분해 방식은 프로젝트 원칙(project.md: 바꾸기 쉬운 세부 사항은 기본값으로 정하고 근거를 남김)에 따라 별도 질문 없이 정했습니다.

## 분해 원칙 (기본값과 근거)

| 항목 | 선택 | 근거 |
|------|------|------|
| 경계 기준 | 배포 대상(기존 Spring 앱 / 신규 Python 서비스)으로 먼저 나누고, 그 안에서 컴포넌트 단위로 나눔 | ADR-001이 두 시스템을 분리했고, 컴포넌트마다 변경 이유가 다름(components Rationale) |
| 단위 크기 | 컴포넌트 1~2개당 단위 1개 | 사이드 프로젝트 규모에서 단위마다 독립 테스트가 가능한 최소 크기. PayoutRecord는 트랜잭션 소유자인 SettlementStatement와 같은 단위에 넣음(ADR-014) |
| 병렬성 | 의존 관계가 없는 단위는 동시에 개발 가능 | DAG로만 표현하고, 실제 순서는 Delivery Planning에서 정함 |
| 배포 모델 | Spring 단위는 기존 앱에 포함(embedded), Python 단위는 하나의 정산 서비스에 포함(shared) | ADR-001, ADR-002 |
| 회귀 안전망 | 기존 흐름을 바꾸는 단위(U4, U5, U6)는 변경 전에 현재 동작을 고정하는 테스트를 먼저 작성 | NFR8 |

## 단위 목록

| Unit ID | Directory | 이름 | Kind | 포함 컴포넌트 | 배포 위치 | 배포 모델 | 복잡도 |
|---|---|---|---|---|---|---|---|
| U1 | u1-schema-migration | 스키마 마이그레이션 도입 | packaging | (횡단) | 기존 서비스 스키마 (Flyway) | shared | S |
| U2 | u2-settlement-outbox | 정산 아웃박스 기록 | library | SettlementOutbox | yeogi-common | embedded | M |
| U3 | u3-identity-access | 호스트·관리자 인증과 공통 JWT | service | IdentityAccess | yeogi-customer(기존 고객), yeogi-host, yeogi-admin | embedded | M |
| U4 | u4-reservation-integrity | 예약 귀속·취소 유형·재고 정합성 | service | Reservation, Inventory | yeogi-customer, yeogi-common | embedded | M |
| U5 | u5-payment-integrity | 결제·환불 원자성과 환불 기록 | service | Payment | yeogi-customer, yeogi-common | embedded | M |
| U6 | u6-reservation-expiry | 만료 배치 주기·건별 처리 | service | ReservationExpiry | yeogi-batch | embedded | S |
| U7 | u7-settlement-backfill | 기존 데이터 초기 반영 | service | SettlementBackfill | yeogi-batch (일회성 작업) | embedded | S |
| U8 | u8-commission-policy | 수수료율 정책 | service | CommissionPolicy | 정산 서비스 (Python) | shared | S |
| U9 | u9-source-ingestion | 원천 거래 수집·대사·귀속 확인 | service | SourceTransactionIngestion | 정산 서비스 (Python) | shared | L |
| U10 | u10-settlement-statement | 정산서 생성·확정·조정·지급 기록·조회 | service | SettlementStatement, PayoutRecord | 정산 서비스 (Python) | shared | XL |
| U11 | u11-settlement-dispute | 이의 제기·처리 | service | SettlementDispute | 정산 서비스 (Python) | shared | S |

## 단위별 상세

### U1. u1-schema-migration (packaging, S)
- **책임**
  - 기존 서비스 스키마의 기준선 마이그레이션을 만듭니다.
  - 자동 스키마 갱신을 검증 모드로 바꿉니다.
  - 이후 단위들이 추가할 스키마 변경을 버전 파일로 관리하는 체계를 둡니다(FR10.1, ADR-009).
- **경계**
  - 기존 스키마만 다룹니다. 정산 전용 스키마는 U8~U11이 Alembic으로 각자 관리합니다.
- **구현 메모**
  - 앱 4개가 같은 스키마를 쓰므로 마이그레이션은 한 앱에서만 실행합니다. 어느 앱에서 실행할지는 Functional Design에서 정합니다.

### U2. u2-settlement-outbox (library, M)
- **책임**
  - 아웃박스 테이블과 사건 기록 API를 만듭니다. 호출한 쪽의 트랜잭션 안에서 사건을 기록하는 공통 모듈입니다.
  - 사건 순번 발급과 순차 조회를 제공합니다(FR4.1, ADR-003).
- **경계**
  - 어떤 사건을 언제 기록할지는 호출하는 단위(U4, U5, U6, U7)가 정합니다.
  - 사건 형식과 누락 방지 방식은 Contract Design의 결정을 따릅니다.
- **구현 메모**
  - yeogi-common에 둡니다. Python 쪽은 이 테이블을 읽기만 합니다.

### U3. u3-identity-access (service, M)
- **책임**
  - HostCredential과 AdminUser를 추가하고, 호스트·관리자 로그인을 만듭니다.
  - 공통 JWT(주체 유형, 주체 ID, 호스트 ID)를 발급합니다.
  - 결제·취소 API에서 토큰의 주체로 본인을 확인할 수 있게 합니다(FR7.1, FR11.1, FR11.2, ADR-005).
- **경계**
  - Python 쪽은 토큰 검증만 하며, 그 구현은 U8~U11에 있습니다.
- **구현 메모**
  - 기존 customer의 JWT 구현을 공통으로 옮겨 host·admin 앱에서도 쓰게 합니다.

### U4. u4-reservation-integrity (service, M)
- **책임**
  - 예약 생성 시 숙소 ID와 호스트 ID를 스냅샷으로 저장합니다(FR5.1).
  - 취소 유형 필드를 추가합니다(FR3.1).
  - 숙박 완료 판단 규칙을 만듭니다(FR3.2).
  - 예약 상태 변경 사건을 기록합니다(FR4.1).
  - 객실 배정·재고 차감의 잠금 범위를 바로잡고, 재고가 음수가 되지 않게 막습니다(FR8).
- **경계**
  - 결제·취소 흐름은 U5가, 만료는 U6이 담당합니다.
- **구현 메모**
  - 변경 전에 예약 생성 흐름의 특성 테스트를 먼저 작성합니다(NFR8).

### U5. u5-payment-integrity (service, M)
- **책임**
  - 결제 시도와 확정 결제를 분리합니다(FR6).
  - 결제 성공 처리를 원자적으로 만듭니다(FR1.2).
  - 취소를 원자적으로 처리하고 환불 기록을 생성합니다(FR1.1, FR2).
  - 결제에 생성·수정 시각을 둡니다(FR4.2).
  - 결제 완료·환불 사건을 기록합니다(FR4.1).
  - 토큰 기반 본인 확인을 적용합니다(FR7.1).
- **경계**
  - 취소 시 예약 상태 전이와 재고 복구는 U4의 기능을 호출합니다.
- **구현 메모**
  - 변경 전에 결제·취소 흐름의 특성 테스트를 먼저 작성합니다(NFR8). 기존 결제 데이터 구조가 바뀌므로 U1의 마이그레이션을 씁니다.

### U6. u6-reservation-expiry (service, S)
- **책임**
  - 5분 주기로 스케줄링합니다.
  - 만료 대상을 생성 시각 기준으로 매번 새로 조회합니다.
  - 예약 한 건마다 트랜잭션을 따로 잡고, 실패한 건은 다시 처리합니다.
  - 만료 사건을 기록합니다(FR9, ADR-010).
- **경계**
  - 상태 전이와 재고 복구는 U4의 기능을 씁니다.
- **구현 메모**
  - 결제와의 경합 시나리오 테스트를 포함합니다(NFR8).

### U7. u7-settlement-backfill (service, S)
- **책임**
  - 운영을 시작할 때 한 번 실행하는 초기 반영 작업입니다.
  - 대상 예약을 선정하고, 귀속·금액·취소 여부를 복원합니다.
  - 복원 결과가 불확실한 건은 "확인 필요"로 표시합니다.
  - 초기 반영 사건을 기록합니다(FR23.2, ADR-013).
- **경계**
  - 확인이 필요한 건의 처리(관리자 지정)는 U9가 담당합니다.
- **구현 메모**
  - 다시 실행해도 같은 예약에 사건이 두 번 기록되지 않게 합니다.

### U8. u8-commission-policy (service, S)
- **책임**
  - Python 정산 서비스의 기본 골격을 만듭니다. FastAPI, SQLAlchemy, Alembic, 토큰 검증 공통 의존성이 포함됩니다.
  - 수수료율 버전 등록 API와 시각별 유효 수수료율 조회를 만듭니다(FR12, ADR-004).
- **경계**
  - 정산 서비스 골격은 U9~U11이 함께 사용합니다.

### U9. u9-source-ingestion (service, L)
- **책임**
  - 아웃박스 사건을 수집하고 멱등하게 반영합니다.
  - 결제 단위 원천 거래와 환불 기록 단위 원천 환불을 관리합니다.
  - 결제 시점의 수수료율을 고정합니다(FR13.1).
  - 미결제 만료 사건은 원천 거래에서 제외합니다(FR14.4).
  - 귀속 확인 목록과 관리자 지정 API를 만듭니다(FR23.3).
  - 미반영 사건과 순번 빈틈을 대사합니다(NFR7, ADR-012).
- **경계**
  - 정산서는 만들지 않으며, 정산서 쪽에는 조회와 대사 결과만 제공합니다.

### U10. u10-settlement-statement (service, XL)
- **책임**
  - (숙소, 귀속 호스트, 월) 단위로 정산서를 다룹니다(FR14, FR15, FR16, FR17).
    - 초안 생성과 금액 계산
    - 확정
    - 부호에 따른 상태 전이
  - 정산서에 대한 조정을 처리합니다(FR18).
    - 확정 후 환불 조정
    - 이월 대기 조정과, 조정만 있는 정산서 생성
  - 지급·회수 완료를 기록합니다(PayoutRecord 포함, FR19).
  - 관리자·운영자 조회 API와 정산 근거 조회를 제공합니다(FR20, FR22).
  - 운영 시작 월 이전 데이터를 제외합니다(FR23.1).
  - 귀속 호스트 기준으로 권한을 판단합니다(FR11.3).
- **경계**
  - 이의 제기 흐름은 U11이 담당합니다. 이의 승인에 따른 조정 추가는 이 단위의 API를 사용합니다.
- **구현 메모**
  - 가장 큰 단위입니다. 정산서 집합체의 불변식과 트랜잭션 소유(ADR-007, ADR-014)를 한 단위에 모으기 위해 나누지 않았습니다.
  - 단위 안의 구현 순서는 unit-of-work-story-map.md에 있습니다.

### U11. u11-settlement-dispute (service, S)
- **책임**
  - 운영자의 이의 제기를 받고, 관리자가 승인하거나 반려합니다.
  - 승인되면 조정을 요청합니다(FR21, Should).
- **경계**
  - 조정의 실제 반영과 트랜잭션은 U10이 담당합니다.
