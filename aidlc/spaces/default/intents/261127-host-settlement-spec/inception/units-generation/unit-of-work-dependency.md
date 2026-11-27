# 작업 단위 의존 관계: 숙소 운영자 정산 기능

> 근거 문서: `unit-of-work.md`, `inception/domain-design/components.md` (components), `inception/domain-design/decisions.md` (decisions), `inception/requirements-analysis/requirements.md` (requirements)
>
> 이 문서는 "어떤 단위가 어떤 단위의 코드나 스키마 없이는 빌드·테스트할 수 없는가"만 기록합니다. 구현 순서와 핵심 경로는 Delivery Planning에서 정합니다.

## 의존 관계 (DAG)

```yaml
units:
  - name: u1-schema-migration
    kind: packaging
    depends_on: []
  - name: u2-settlement-outbox
    kind: library
    depends_on: [u1-schema-migration]
  - name: u3-identity-access
    kind: service
    depends_on: [u1-schema-migration]
  - name: u4-reservation-integrity
    kind: service
    depends_on: [u1-schema-migration, u2-settlement-outbox]
  - name: u5-payment-integrity
    kind: service
    depends_on: [u1-schema-migration, u2-settlement-outbox, u3-identity-access, u4-reservation-integrity]
  - name: u6-reservation-expiry
    kind: service
    depends_on: [u2-settlement-outbox, u4-reservation-integrity]
  - name: u7-settlement-backfill
    kind: service
    depends_on: [u2-settlement-outbox, u4-reservation-integrity, u5-payment-integrity]
  - name: u8-commission-policy
    kind: service
    depends_on: []
  - name: u9-source-ingestion
    kind: service
    depends_on: [u2-settlement-outbox, u8-commission-policy]
  - name: u10-settlement-statement
    kind: service
    depends_on: [u9-source-ingestion]
  - name: u11-settlement-dispute
    kind: service
    depends_on: [u10-settlement-statement]
```

```mermaid
flowchart LR
    U1["U1 schema-migration"] --> U2["U2 settlement-outbox"]
    U1 --> U3["U3 identity-access"]
    U1 --> U4["U4 reservation-integrity"]
    U2 --> U4
    U1 --> U5["U5 payment-integrity"]
    U2 --> U5
    U3 --> U5
    U4 --> U5
    U2 --> U6["U6 reservation-expiry"]
    U4 --> U6
    U2 --> U7["U7 settlement-backfill"]
    U4 --> U7
    U5 --> U7
    U8["U8 commission-policy"] --> U9["U9 source-ingestion"]
    U2 --> U9
    U9 --> U10["U10 settlement-statement"]
    U10 --> U11["U11 settlement-dispute"]
```

<!-- Text fallback: 화살표는 "앞 단위가 있어야 뒤 단위를 빌드·테스트할 수 있다"는 뜻이다. U1이 U2·U3·U4·U5의 기반이다. U4는 U2에, U5는 U2·U3·U4에 의존한다. U6은 U2·U4에, U7은 U2·U4·U5에 의존한다. Python 쪽은 U8이 독립적이고, U9가 U2·U8에, U10이 U9에, U11이 U10에 의존한다. 순환은 없다. -->

## 의존 이유

| 단위 | 의존 대상 | 이유 |
|------|-----------|------|
| U2 | U1 | 아웃박스 테이블을 마이그레이션으로 만듦 |
| U3 | U1 | 호스트·관리자 계정 테이블을 마이그레이션으로 만듦 |
| U4 | U1, U2 | 예약 컬럼 추가(U1), 상태 사건 기록(U2). 예약 생성 코드는 인증을 쓰지 않고 본인 확인 요구(FR7.1)는 결제·취소에만 해당하므로 U3에는 의존하지 않음 |
| U5 | U1, U2, U3, U4 | 결제 구조 변경(U1), 결제·환불 사건 기록(U2), 본인 확인(U3), 취소 시 예약 상태 전이와 재고 복구(U4) |
| U6 | U2, U4 | 만료 사건 기록(U2), 취소 유형과 재고 복구(U4) |
| U7 | U2, U4, U5 | 초기 반영 사건 형식(U2), 귀속 필드(U4), 확정 결제·환불 구조(U5) |
| U9 | U2, U8 | 아웃박스 테이블 구조(U2), 정산 서비스 골격과 수수료율 조회(U8) |
| U10 | U9 | 원천 거래·원천 환불·대사 결과 |
| U11 | U10 | 정산서 상태 조회와 조정 추가 API |

## 통합 지점

| 경계 | 방식 | 계약 확정 단계 |
|------|------|----------------|
| U4·U5·U6·U7 → U2 | 같은 트랜잭션 안의 라이브러리 호출 | Contract Design (사건 형식) |
| U2 → U9 | 아웃박스 테이블 읽기 (기존 스키마, 읽기 전용) | Contract Design 필수 결정: 사건 형식, 순번 누락 방지 방식, 초기 반영 사건의 "확인 필요" 표시와 귀속 미확정 상태(U7이 기록하고 U9가 귀속 확인 목록으로 받는 형식) |
| U3 → U8·U9·U10·U11 | 토큰 계약 (런타임 호출 없음) | Contract Design (토큰 계약) |
| U8 → U9 | 같은 서비스 안의 모듈 호출 | Functional Design |
| U9 → U10 | 같은 서비스 안의 모듈 호출 | Functional Design |
| U10 ↔ U11 | 같은 서비스 안의 모듈 호출 (U11이 U10을 호출) | Functional Design |
| U10·U11 → 사용자 | 관리자·운영자 HTTP API | Contract Design (정산 API) |

## 병렬 개발 가능 묶음

의존 관계가 없는 단위는 각자의 작업 공간에서 동시에 개발할 수 있습니다.

- U8은 다른 단위에 의존하지 않으므로 U1과 동시에 시작할 수 있습니다.
- U2와 U3은 U1만 있으면 서로 독립입니다. U4도 U3과 독립이라, U3과 U4를 동시에 개발할 수 있습니다.
- U6과 U5는 U4가 끝나면 서로 독립입니다(U5는 U3에도 의존).
- U9는 U2와 U8이 있으면 Spring 쪽의 U4~U7과 독립입니다.
- U7, U10, U11은 서로 다른 시스템에 있고, U7과 U10·U11 사이에는 의존 관계가 없습니다.

**Python 쪽 단위의 테스트 메모**: U9는 U2의 테이블 구조에만 의존합니다. 따라서 U4~U7이 완성되지 않아도, 아웃박스에 테스트 사건을 넣어 검증할 수 있습니다.
