# U8 엔티티 모델: 수수료율 정책 (u8-commission-policy)

> 근거 문서: `inception/units-generation/unit-of-work.md`(U8), `inception/units-generation/unit-of-work-story-map.md`(FR12.1~FR12.3), `inception/requirements-analysis/requirements.md`(FR12, FR13, NFR2, NFR5), `inception/domain-design/components.md`(CommissionPolicy, CommissionRateVersion), `inception/contract-design/contract-summary.md`(C4, C7, C9, 4절 시각 규칙)
>
> 기술에 묶이지 않은 논리 모델입니다. 물리 타입(컬럼 타입, 인덱스 이름)은 Code Generation에서 정합니다.

```yaml
entities:
  - name: CommissionRateVersion
    owned_by: CommissionPolicy
    storage: 정산 전용 스키마 (ADR-002)
    description: >
      기본 수수료율의 한 버전입니다. 버전은 추가만 되고 수정·삭제되지 않습니다(FR12.2, FR12.3, NFR5).
      어느 시각의 유효 수수료율은 적용 시작 시각이 그 시각 이하인 버전 중 적용 시작 시각이 가장 늦은 버전입니다.
    identifier: id
    attributes:
      - name: id
        type: integer (대리 키, 서비스가 발급)
        required: true
        unique: true
      - name: rateBasisPoints
        type: integer
        required: true
        min: 0
        max: 9999
        description: >
          수수료율을 0.01% 단위 정수로 저장합니다. "10.50"%는 1050입니다.
          부동소수점을 쓰지 않기 위해서입니다(NFR2). API에서는 소수점 둘째 자리 문자열로 변환합니다(C7 공통 규칙).
        constraints:
          - "0 <= rateBasisPoints <= 9999 (0% 이상 100% 미만, FR12.1)"
      - name: effectiveFrom
        type: timestamp (UTC, 초 단위)
        required: true
        unique: true
        description: 이 버전이 적용되기 시작하는 시각입니다. 저장과 비교는 UTC로 합니다(contract-summary 4절, ADR-015).
      - name: createdBy
        type: string
        required: true
        references: AdminUser.id (IdentityAccess 소유, 다른 스키마이므로 참조 무결성 제약 없음)
        description: 등록한 관리자 토큰의 `sub` 값입니다(C4).
      - name: createdAt
        type: timestamp (UTC)
        required: true
        default: 등록 시각
        description: 등록 시각입니다. 적용 시작 시각 검증(BR2.2)의 기준 시각과 같은 값입니다.
    entity_constraints:
      - "effectiveFrom은 전체 버전에서 유일합니다(BR2.4)."
      - "버전이 하나 이상 있으면 새 버전의 effectiveFrom > createdAt 입니다(BR2.2). 첫 버전은 예외입니다(BR2.3)."
      - "행의 수정과 삭제 경로가 없습니다(BR2.1)."
    relationships:
      - target: AdminUser
        cardinality: "CommissionRateVersion N : 1 AdminUser"
        direction: "CommissionRateVersion → AdminUser (등록자, ID로만 참조)"
      - target: SourceTransaction (U9 소유)
        cardinality: "CommissionRateVersion 1 : N SourceTransaction"
        direction: "SourceTransaction → CommissionRateVersion (U9가 결제 시점 버전 ID와 수수료율을 고정, FR13.1)"

value_objects:
  - name: CommissionRate
    description: 수수료율 값 객체입니다. 0.01% 단위 정수 하나를 감쌉니다.
    attributes:
      - name: basisPoints
        type: integer
        min: 0
        max: 9999
    conversions:
      - "입력 문자열 → basisPoints: 정수부와 소수부(최대 2자리)를 문자열로 나눠 정수로 조합합니다. 부동소수점 변환을 거치지 않습니다(BR1.1, BR1.3)."
      - "basisPoints → 출력 문자열: 항상 소수점 둘째 자리까지 표기합니다. 1050 → \"10.50\", 0 → \"0.00\"."
  - name: RateVersion
    description: >
      다른 모듈(U9)에 돌려주는 조회 결과입니다(C9 `effective_rate_at`). 엔티티를 그대로 넘기지 않고 읽기 전용 값으로 넘깁니다.
    attributes:
      - { name: versionId, type: integer }
      - { name: rate, type: CommissionRate }
      - { name: effectiveFrom, type: "timestamp (UTC)" }
```

## 요약

- U8이 소유하는 영속 엔티티는 `CommissionRateVersion` 하나입니다(components.md CommissionPolicy).
- 수수료율은 0.01% 단위 정수(`rateBasisPoints`)로 저장합니다. 수수료 계산식 `floor((결제 − 환불) × 수수료율)`(FR15.1)은 U10이 `floor((결제 − 환불) × rateBasisPoints / 10000)`의 정수 연산으로 처리할 수 있습니다(NFR2).
- `createdBy`는 관리자 토큰의 `sub`입니다. IdentityAccess는 다른 스키마에 있고 런타임 호출을 하지 않으므로(ADR-005, C4) 참조 무결성 제약은 두지 않습니다.
- `RateVersion`은 U9가 결제 시점 수수료율을 고정할 때 받는 값입니다. U9는 `versionId`와 `rate`를 함께 저장합니다(components.md SourceTransaction의 `appliedRateVersionId`, `appliedRate`).

## 이 단계에서 확정한 것과 후속 단계로 넘기는 것

| 구분 | 내용 |
|---|---|
| 확정(이 단계) | 엔티티 1개와 속성, 수수료율의 정수 표현(0.01% 단위), 시각의 UTC·초 단위 저장, effectiveFrom 유일성, 수정·삭제 경로 없음 |
| NFR Requirements | Python 버전과 의존성 도구 고정, 정산 서비스 디렉터리 이름, 정산 전용 스키마 이름과 접속 설정(github-tracking "구현 단계 실행 기준") |
| Code Generation | 물리 컬럼 타입, 인덱스와 유일 제약 이름, Alembic 첫 리비전, CI Python 설치 |
