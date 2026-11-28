# U8 기능 명세: 수수료율 정책 (u8-commission-policy)

> 근거 문서: `inception/units-generation/unit-of-work.md`(U8 책임: 정산 서비스 골격, 수수료율 버전 등록과 시각별 조회), `inception/units-generation/unit-of-work-story-map.md`(FR12.1~FR12.3이 U8), `inception/requirements-analysis/requirements.md`(FR11.2, FR12, FR13.1, FR23.2, NFR2, NFR5, NFR6), `inception/domain-design/components.md`(CommissionPolicy), `inception/contract-design/contract-summary.md`(C4, C7, C9)
>
> 사용자 스토리 단계는 이번 실행에서 생략되었으므로(`stories.md` 없음) 요구사항 ID(FR)로 추적합니다.
> 이 문서는 흐름과 상태 전이의 기준 문서입니다. 데이터 형태는 `entities.md`, 판단 규칙은 `rules.md`가 기준입니다.

## 1. 범위

| 포함 | 제외 (담당) |
|---|---|
| 정산 서비스 골격: API 계층, 데이터 접근, 정산 전용 스키마 마이그레이션, 공통 토큰 검증, 공통 오류 형식 (U9~U11이 함께 사용) | 결제 시점 수수료율 고정과 유효 버전이 없을 때의 처리 (U9) |
| 수수료율 버전 등록 API, 목록 API (C7 `/api/v1/admin/commission-rates`) | 수수료와 지급액 계산 (U10, FR15) |
| 시각별 유효 수수료율 조회 모듈 인터페이스 (C9 `effective_rate_at`) | 정산서 귀속 호스트 권한 판단 (U10, FR11.3) |
| | 숙소 운영자별 차등·프로모션 수수료 (요구사항 범위 밖) |

## 2. 흐름

### WF1. 수수료율 버전 등록 (관리자, FR12.1~FR12.3)

`POST /api/v1/admin/commission-rates`, 본문 `{ rate: "10.50", effectiveFrom: "2026-12-01T00:00:00+09:00" }`

1. 공통 인증 의존성이 토큰을 검증합니다. 실패하면 401입니다(BR4.2).
2. 토큰의 typ가 ADMIN인지 확인합니다. 아니면 403입니다(BR4.1).
3. rate 형식과 범위를 검증하고 0.01% 단위 정수로 바꿉니다. 실패하면 400입니다(BR1.1, BR1.2, BR1.3).
4. effectiveFrom의 시간대 표기와 초 단위를 검증하고 UTC로 바꿉니다. 실패하면 400입니다(BR2.6).
5. 다른 등록 요청과 겹치지 않는 처리 단위를 시작합니다(BR2.5).
6. 등록 시각(createdAt)을 서비스 시계로 정합니다.
7. 기존 버전이 있으면 effectiveFrom > createdAt 인지 확인합니다. 아니면 409 `COMMISSION_RATE_ALREADY_EFFECTIVE`입니다(BR2.2). 기존 버전이 없으면 이 확인을 건너뜁니다(BR2.3).
8. 같은 effectiveFrom의 버전이 있으면 409 `COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM`입니다(BR2.4).
9. createdBy(토큰 sub), createdAt과 함께 새 버전을 저장하고 처리 단위를 끝냅니다(BR2.7).
10. 201과 함께 저장된 버전(id, rate, effectiveFrom, createdBy, createdAt)을 돌려줍니다. rate는 "10.50", effectiveFrom은 UTC `Z` 표기입니다("2026-11-30T15:00:00Z").

- 저장 중 오류(연결 실패 등)가 나면 아무것도 저장하지 않고 500 `INTERNAL_ERROR`를 돌려줍니다. 관리자는 목록을 조회해 반영 여부를 확인한 뒤 다시 요청합니다. 같은 요청을 다시 보내도 BR2.4 때문에 버전이 두 개 생기지 않습니다.

### WF2. 수수료율 버전 목록 조회 (관리자)

`GET /api/v1/admin/commission-rates`

1. WF1의 1~2단계와 같이 인증과 관리자 권한을 확인합니다(BR4.2, BR4.1).
2. 모든 버전을 effectiveFrom 내림차순으로 돌려줍니다. 항목 형식은 WF1 10단계와 같습니다.
3. 페이지 나누기는 두지 않습니다. 버전은 관리자가 가끔 추가하는 정책 데이터라 건수가 적습니다(components.md CommissionPolicy Rationale).

### WF3. 시각별 유효 수수료율 조회 (모듈 인터페이스, C9)

`effective_rate_at(at) -> RateVersion`. 같은 정산 서비스 안의 U9가 결제 완료 사건을 반영할 때 결제 완료 시각(paidAt)으로 호출합니다(FR13.1).

1. at에 시간대가 없으면 즉시 실패합니다(호출 오류, BR3.1).
2. effectiveFrom <= at 인 버전 중 effectiveFrom이 가장 늦은 버전을 찾습니다(BR3.1).
3. 없으면 NoEffectiveRate 오류를 냅니다(BR3.2). 있으면 RateVersion(versionId, rate, effectiveFrom)을 돌려줍니다.
4. 이 조회는 읽기만 하며 HTTP API로 열지 않습니다. 같은 at에 대한 결과는 BR2.2 덕분에 at이 등록 시각 이전인 한 이후 등록으로 바뀌지 않습니다.

- 데이터 접근 오류는 감추지 않고 호출한 쪽(U9)에 그대로 전달합니다. U9는 계약 5절에 따라 다음 주기에 다시 시도합니다.

### WF4. 정산 서비스 골격 (U9~U11 공통)

U8은 이후 단위가 덧붙일 공통 골격을 만듭니다. 기능 관점의 요구만 적고, 기술 선택은 ADR-004를 따릅니다.

1. **공통 인증 의존성**: 모든 API에 적용됩니다. 검증된 요청자(주체 ID, 주체 유형, 호스트 ID)를 각 처리에 넘깁니다(BR4.2). 관리자 전용 경로는 BR4.1 확인을 덧붙입니다.
2. **공통 오류 형식**: 모든 오류를 `{ code, message }`로 돌려줍니다(BR4.3).
3. **정산 전용 스키마 마이그레이션**: 정산 서비스가 쓰는 테이블은 정산 전용 스키마에 두고 Alembic 버전 파일로만 바꿉니다(ADR-002, ADR-009, unit-of-work.md U1 경계). U8은 첫 리비전(CommissionRateVersion)을 만듭니다.
4. **시각 처리**: 저장과 비교는 UTC, API 표기는 ISO 8601 `Z`입니다(contract-summary 4절, ADR-015).

## 3. 상태 전이

수수료율 버전은 저장된 상태 값을 갖지 않습니다. 아래 상태는 현재 시각과 다른 버전의 effectiveFrom으로 계산되는 개념입니다. 이 상태 때문에 저장된 행이 바뀌는 일은 없습니다(BR2.1).

| 상태 | 조건 (현재 시각 now 기준) |
|---|---|
| 예정 (scheduled) | effectiveFrom > now |
| 적용 중 (active) | effectiveFrom <= now 이고, effectiveFrom <= now 인 버전 중 가장 늦음 |
| 지난 버전 (superseded) | effectiveFrom <= now 이고, 더 늦은 effectiveFrom <= now 인 버전이 있음 |

```mermaid
stateDiagram-v2
    [*] --> scheduled: 등록 (effectiveFrom > 등록 시각)
    [*] --> active: 첫 버전 등록 (effectiveFrom <= 등록 시각, BR2.3)
    scheduled --> active: 시각이 effectiveFrom에 도달
    active --> superseded: 더 늦은 버전의 effectiveFrom에 도달
    superseded --> [*]
```

텍스트 대체: 등록 → 예정 → (적용 시작 시각 도달) 적용 중 → (다음 버전 적용 시작) 지난 버전. 첫 버전을 과거 시각으로 등록하면 다른 버전이 없으므로 곧바로 적용 중입니다. 어느 상태에서도 수정·삭제는 없습니다.

## 4. 엔티티 관계 (entities.md에서 파생)

```mermaid
erDiagram
    AdminUser ||--o{ CommissionRateVersion : "등록 (createdBy, ID 참조)"
    CommissionRateVersion ||--o{ SourceTransaction : "결제 시점 고정 (U9, appliedRateVersionId)"
    CommissionRateVersion {
        integer id
        integer rateBasisPoints
        timestamp effectiveFrom
        string createdBy
        timestamp createdAt
    }
```

텍스트 대체: AdminUser(IdentityAccess 소유) 1 : N CommissionRateVersion. CommissionRateVersion 1 : N SourceTransaction(U9 소유). 두 관계 모두 ID 참조이며 U8 스키마에는 상대 테이블에 대한 참조 무결성 제약이 없습니다.

## 5. 경계 사례와 알려진 한계

| 경우 | 동작 | 규칙 |
|---|---|---|
| FR12.2 예시: 10/1 10%, 11/1 12% 등록 후 10/15 조회 | 10% | BR3.1 |
| at이 effectiveFrom과 정확히 같음 | 그 버전 | BR3.1 (경계 포함) |
| 첫 버전 effectiveFrom보다 이른 at | NoEffectiveRate | BR3.2 |
| 버전이 없는 상태에서 조회 | NoEffectiveRate | BR3.2 |
| "0", "0.00", "99.99" | 허용 (0, 0, 9999) | BR1.1, BR1.2 |
| "100", "100.00", "-1", "10.555", 10.5(숫자) | 400 | BR1.1, BR1.2 |
| effectiveFrom에 시간대 없음 또는 소수 초 | 400 | BR2.6 |
| 버전이 있는데 과거·현재 시각으로 등록 | 409 | BR2.2 |
| 같은 effectiveFrom 재등록 | 409 | BR2.4 |
| 버전 없음 상태에서 두 관리자가 동시에 과거 시각 등록 | 먼저 처리된 요청만 성공, 나중 요청은 409 | BR2.5, BR2.2 |
| 고객·호스트 토큰으로 접근 | 403 | BR4.1 |
| 토큰 없음·만료·서명 오류 | 401 | BR4.2 |

**알려진 한계 (이번 범위에서 다루지 않음)**
- 잘못 등록한 예정 버전은 정정하거나 취소할 수 없습니다(BR2.1). 더 늦은 시각의 버전을 추가해 덮는 것만 가능하며, 그 사이 기간에는 잘못된 버전이 적용됩니다. 관리자는 등록 직후 목록으로 값을 확인합니다. 정정 기능이 필요해지면 "적용 전 버전 취소"를 별도 요구사항으로 추가합니다.
- 첫 버전의 effectiveFrom을 너무 늦게 잡으면 그 이전 결제(초기 반영 대상 포함)의 수수료율을 나중에 채울 수 없습니다(BR2.2). 운영 시작 전 첫 버전 등록 절차는 Delivery Planning의 운영 시작 준비(OQ6)와 함께 다룹니다.
- 서비스 시계와 기존 서비스의 결제 시각 사이에 시계 차이가 있으면 BR2.2의 보장이 그만큼 약해집니다. 같은 MySQL 서버 기준 시각을 쓸지는 NFR Design에서 정합니다.

## 6. 규칙 요약 (rules.md에서 파생)

| 묶음 | 규칙 | 핵심 |
|---|---|---|
| BR1 수수료율 값 | BR1.1~BR1.3 | 2자리 소수 문자열, 0~99.99%, 0.01% 단위 정수 저장 |
| BR2 버전 등록 | BR2.1~BR2.7 | 추가만, 버전이 있으면 미래 시각만, 첫 버전은 과거 허용, 시각 유일, 직렬화, UTC 초 단위, 등록자 기록 |
| BR3 유효 수수료율 | BR3.1~BR3.2 | effectiveFrom <= t 중 가장 늦은 버전, 없으면 오류 |
| BR4 접근 통제 | BR4.1~BR4.3 | 관리자 전용, 토큰 계약 검증, Error 형식 통일 |

## 7. 후속 단계로 넘기는 사항

| 단계 | 사항 |
|---|---|
| NFR Requirements | Python 버전·의존성 도구 고정, 정산 서비스 디렉터리 이름(github-tracking 배정), 공개 키 주입 방식의 구체 설정 이름 |
| NFR Design | BR2.5 직렬화 방법, 등록 시각 기준 시계(애플리케이션 또는 DB), 연결 실패 시 동작 |
| Infrastructure Design | 정산 전용 스키마와 접속 계정, 로컬·CI 실행 환경 |
| Code Generation | 물리 스키마와 Alembic 첫 리비전, `scripts/verify.sh`의 Python 단계 추가, CI Python 설치(github-tracking 배정) |
