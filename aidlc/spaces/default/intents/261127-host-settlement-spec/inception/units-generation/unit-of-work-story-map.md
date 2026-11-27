# 요구사항-단위 매핑: 숙소 운영자 정산 기능

> 근거 문서: `inception/requirements-analysis/requirements.md` (requirements), `unit-of-work.md`, `inception/domain-design/components.md` (components), `inception/domain-design/decisions.md` (decisions)
>
> 사용자 스토리 단계를 건너뛰었으므로 요구사항 ID(FR 하위 항목)를 기준으로 매핑합니다. 한 행에 여러 단위가 있으면 그 단위들이 해당 요구사항의 일부를 각각 구현합니다.

## 매핑

| 요구사항 | Unit ID | Directory | 비고 |
|---|---|---|---|
| FR1.1 | U5 | u5-payment-integrity | 취소 원자성 |
| FR1.2 | U5 | u5-payment-integrity | 결제 원자성 |
| FR2.1 | U5 | u5-payment-integrity | 환불 기록 생성 |
| FR2.2 | U5 | u5-payment-integrity | 부분 환불 수용 구조 |
| FR3.1 | U4; U5; U6 | u4-reservation-integrity; u5-payment-integrity; u6-reservation-expiry | 필드는 U4, 고객 취소 설정은 U5, 만료 설정은 U6 |
| FR3.2 | U4 | u4-reservation-integrity | 숙박 완료 규칙 |
| FR4.1 | U2; U4; U5; U6 | u2-settlement-outbox; u4-reservation-integrity; u5-payment-integrity; u6-reservation-expiry | 기록 수단은 U2, 기록 시점은 각 단위 |
| FR4.2 | U5 | u5-payment-integrity | 결제 생성·수정 시각 |
| FR5.1 | U4 | u4-reservation-integrity | 귀속 스냅샷 |
| FR6.1 | U5 | u5-payment-integrity | 결제 시도 분리 |
| FR6.2 | U5 | u5-payment-integrity | 성공 결제만 완료 시각 |
| FR7.1 | U3; U5 | u3-identity-access; u5-payment-integrity | 토큰은 U3, 적용은 U5 |
| FR8.1 | U4 | u4-reservation-integrity | 이중 배정 방지 |
| FR8.2 | U4 | u4-reservation-integrity | 음수 재고 방지 |
| FR9.1 | U6 | u6-reservation-expiry | 5분 주기 |
| FR9.2 | U6 | u6-reservation-expiry | 생성 시각 기준 재조회 |
| FR9.3 | U6 | u6-reservation-expiry | 건별 처리·재처리 |
| FR10.1 | U1 | u1-schema-migration | 마이그레이션 체계 |
| FR11.1 | U3; U10 | u3-identity-access; u10-settlement-statement | 로그인은 U3, 정산서 접근 제한은 U10 |
| FR11.2 | U3 | u3-identity-access | 관리자 계정·권한 |
| FR11.3 | U10 | u10-settlement-statement | 귀속 호스트 기준 권한 |
| FR12.1 | U8 | u8-commission-policy | |
| FR12.2 | U8 | u8-commission-policy | |
| FR12.3 | U8 | u8-commission-policy | |
| FR13.1 | U9 | u9-source-ingestion | 결제 시점 수수료율 고정 |
| FR14.1 | U10 | u10-settlement-statement | |
| FR14.2 | U10 | u10-settlement-statement | |
| FR14.3 | U10 | u10-settlement-statement | |
| FR14.4 | U9 | u9-source-ingestion | 만료 사건 제외 |
| FR14.5 | U10 | u10-settlement-statement | |
| FR15.1 | U10 | u10-settlement-statement | |
| FR15.2 | U10 | u10-settlement-statement | |
| FR15.3 | U10 | u10-settlement-statement | |
| FR16.1 | U10 | u10-settlement-statement | |
| FR16.2 | U10 | u10-settlement-statement | |
| FR16.3 | U10 | u10-settlement-statement | |
| FR16.4 | U10 | u10-settlement-statement | |
| FR17.1 | U10 | u10-settlement-statement | |
| FR17.2 | U10 | u10-settlement-statement | |
| FR17.3 | U10 | u10-settlement-statement | |
| FR17.4 | U10 | u10-settlement-statement | |
| FR18.1 | U10 | u10-settlement-statement | |
| FR18.2 | U10 | u10-settlement-statement | |
| FR18.3 | U10 | u10-settlement-statement | |
| FR18.4 | U10 | u10-settlement-statement | |
| FR18.5 | U10 | u10-settlement-statement | |
| FR19.1 | U10 | u10-settlement-statement | |
| FR19.2 | U10 | u10-settlement-statement | PayoutRecord 포함 |
| FR19.3 | U10 | u10-settlement-statement | |
| FR19.4 | U10 | u10-settlement-statement | |
| FR19.5 | U10 | u10-settlement-statement | |
| FR20.1 | U10 | u10-settlement-statement | |
| FR20.2 | U10 | u10-settlement-statement | |
| FR20.3 | U10 | u10-settlement-statement | |
| FR21.1 | U11 | u11-settlement-dispute | |
| FR21.2 | U11 | u11-settlement-dispute | |
| FR21.3 | U11 | u11-settlement-dispute | 조정 반영은 U10 API 사용 |
| FR21.4 | U11 | u11-settlement-dispute | |
| FR22.1 | U9; U10 | u9-source-ingestion; u10-settlement-statement | 원천 결제·환불 ID는 U9, 항목·조정 참조는 U10 |
| FR22.2 | U10 | u10-settlement-statement | |
| FR23.1 | U10 | u10-settlement-statement | 운영 시작 월 이전 제외 |
| FR23.2 | U7 | u7-settlement-backfill | |
| FR23.3 | U9 | u9-source-ingestion | 귀속 확인 목록·관리자 지정 |
| NFR7 | U2; U9 | u2-settlement-outbox; u9-source-ingestion | 순번 발급은 U2, 대사는 U9 |
| NFR8 | U4; U5; U6 | u4-reservation-integrity; u5-payment-integrity; u6-reservation-expiry | 변경 전 특성 테스트 |

Reached through:
- 관리자·운영자 기능(U8, U9, U10, U11)은 정산 서비스의 HTTP API로 사용합니다(interface).
- 기존 흐름 보완(U1~U7)은 기존 고객·호스트·관리자 API와 배치에서 쓰입니다(existing: yeogi-customer, yeogi-host, yeogi-admin, yeogi-batch).

## 여러 단위에 걸친 항목

- **FR3.1, FR4.1**: 필드와 기록 수단은 한 단위가 만들고, 값을 설정하거나 기록하는 일은 상태를 바꾸는 각 단위가 맡습니다.
- **FR7.1, FR11.1**: 토큰 발급은 U3, 토큰 검증과 권한 판단은 그 토큰을 쓰는 각 단위가 맡습니다.
- **FR22.1, NFR7**: Spring 쪽 기록(U2)과 Python 쪽 수집·대사(U9), 정산서 참조(U10)가 함께 충족합니다.

## 단위 안의 구현 순서

- **U4**: 특성 테스트 → 귀속 스냅샷·취소 유형 컬럼 → 잠금 범위·음수 재고 방지 → 상태 사건 기록
- **U5**: 특성 테스트 → 결제 시도 분리 → 결제 원자화 → 취소 원자화와 환불 기록 → 사건 기록 → 토큰 본인 확인
- **U9**: 사건 수집·멱등 반영 → 원천 거래·원천 환불 → 수수료율 고정 → 대사 → 귀속 확인 목록
- **U10**: 초안 생성·계산 → 확정과 부호 기반 상태 → 확정 후 환불 조정 → 이월 대기 조정 → 지급·회수 기록 → 조회 API
- 나머지 단위는 구현 범위가 작아 별도 순서를 두지 않습니다.

## 커버리지 확인

- requirements.md의 FR 하위 항목 63개가 모두 하나 이상의 단위에 배정되었습니다.
- 단위 11개 모두에 요구사항이 배정되었습니다.
