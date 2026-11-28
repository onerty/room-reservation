# U11 엔티티 모델: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U11)
> - `inception/domain-design/decisions.md`(ADR-014, 조정 원인 유일성, 지급 기록·이의 경합)
> - `inception/domain-design/components.md`(SettlementDispute)
> - `inception/contract-design/contract-summary.md`(C7 `/admin/disputes`, C8 `/host/statements/{id}/disputes`, C9 `add_adjustment`)
> - `inception/requirements-analysis/requirements.md`(FR21, FR22.1, NFR3, NFR4, NFR6)
> - U10 `construction/u10-settlement-statement/functional-design/`(정산서 상태, 조정, BR10)
>
> 정산 서비스 DB의 새 표 두 개입니다. Alembic 0004로 만들고, 지우는 마이그레이션은 두지 않습니다(downgrade만 역순 삭제).
> 시각은 UTC `DATETIME(6)`, 금액은 원 단위 정수입니다(ADR-015, NFR2).
> 이 문서는 현 단계에서 정한 도메인 정책과, Code Generation에서 정할 구현 사항을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: SettlementDispute
    description: 호스트가 확정된 정산서에 낸 이의 한 건(FR21.1). 관리자가 승인하거나 반려합니다(FR21.2). 승인하면 U10 조정 한 건이 생깁니다(FR21.3).
    storage: 새 표 settlement_dispute (Alembic 0004)
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: "조정 원인 키(DISPUTE, id)" }
      - { name: statementId, logical_type: 64비트 정수, required: true, references: settlement_statement.id }
      - { name: hostId, logical_type: 64비트 정수, required: true, note: "토큰의 호스트. 정산서의 귀속 호스트와 같아야 함" }
      - { name: content, logical_type: 문자열, max: 2000, required: true, note: "요청 본문(C8). 공백만은 안 됨" }
      - { name: status, logical_type: 열거, allowed_values: [SUBMITTED, APPROVED, REJECTED], required: true }
      - { name: decisionReason, logical_type: 문자열, max: 500, required: false, note: "결정 때 관리자 사유(승인·반려 모두 필수). 승인이면 조정 사유와 같음" }
      - { name: adjustmentAmount, logical_type: 정수(원), required: false, note: "승인일 때만. 0이 아님, 부호 있음" }
      - { name: adjustmentId, logical_type: 64비트 정수, required: false, references: settlement_adjustment.id, note: "승인일 때만" }
      - { name: submittedAt, logical_type: 시각(UTC), required: true }
      - { name: decidedAt, logical_type: 시각(UTC), required: false }
      - { name: decidedBy, logical_type: 문자열, max: 64, required: false, note: "관리자 식별자" }
    entity_constraints:
      - "status가 APPROVED이면 adjustmentAmount·adjustmentId·decisionReason·decidedAt·decidedBy가 있음"
      - "status가 REJECTED이면 decisionReason·decidedAt·decidedBy가 있고 adjustmentAmount·adjustmentId는 없음"
      - "status가 SUBMITTED이면 결정 필드가 모두 없음"
      - "한 정산서에 SUBMITTED 이의는 많아야 하나(BR1.4)"
    indexes:
      - { name: 정산서별, columns: [statementId, status], purpose: "열린 이의 확인, 목록" }
      - { name: 상태·접수순, columns: [status, submittedAt], purpose: 관리자 목록 }

  - name: DisputeStatusHistory
    description: 이의의 상태 변경 이력(FR21.4). 접수와 결정마다 한 행입니다. 추가만 하고 바꾸지 않습니다.
    storage: 새 표 dispute_status_history (Alembic 0004)
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: disputeId, logical_type: 64비트 정수, required: true, references: settlement_dispute.id }
      - { name: fromStatus, logical_type: 열거, allowed_values: [SUBMITTED], required: false, note: "접수 행은 없음" }
      - { name: toStatus, logical_type: 열거, allowed_values: [SUBMITTED, APPROVED, REJECTED], required: true }
      - { name: actorType, logical_type: 열거, allowed_values: [HOST, ADMIN], required: true }
      - { name: actorId, logical_type: 문자열, max: 64, required: true }
      - { name: reason, logical_type: 문자열, max: 500, required: false, note: "결정 사유" }
      - { name: changedAt, logical_type: 시각(UTC), required: true }

  - name: SettlementAdjustment(U10)
    description: 승인으로 생기는 조정(U10 소유). U11은 C9 `add_adjustment`로만 만듭니다.
    attributes_used:
      - { name: sourceType, note: "DISPUTE" }
      - { name: sourceId, note: "이의 ID 문자열. (sourceType, sourceId) 유일(U10)" }
      - { name: amount, note: "승인 금액" }
      - { name: reason, note: "결정 사유" }
```

## 요약

- 새 표는 `settlement_dispute`와 `dispute_status_history` 두 개이고, 기존 서비스 스키마(Flyway)는 바꾸지 않습니다.
- 조정은 U10 `add_adjustment`가 정산서 행을 잠그고 붙입니다. U11은 이의 행만 소유합니다.
- 이의 ID가 조정의 원인 ID라서, 같은 이의로 조정이 두 번 생기지 않습니다(U10 유일 키).

## ER 보기

```mermaid
erDiagram
    SETTLEMENT_STATEMENT ||--o{ SETTLEMENT_DISPUTE : "이의"
    SETTLEMENT_DISPUTE ||--o{ DISPUTE_STATUS_HISTORY : "이력"
    SETTLEMENT_DISPUTE |o--o| SETTLEMENT_ADJUSTMENT : "승인 조정(DISPUTE)"
    SETTLEMENT_STATEMENT ||--o{ SETTLEMENT_ADJUSTMENT : "조정"
```

<!-- Text fallback: 정산서는 이의 여러 건을 가진다. 이의는 상태 이력을 여러 행 가진다. 승인된 이의는 정산서에 붙은 조정 한 건(원인 DISPUTE)을 가리킨다. -->

## 현 단계에서 정한 것과 Code Generation에서 정할 것

- 정함
  - 이의 대상 상태와 호스트 귀속 확인
  - 정산서당 열린 이의 하나
  - 승인·반려의 필수 입력, 승인 금액 0 금지
  - 결정 뒤 다시 결정할 수 없음
  - 지급 완료 뒤 승인 거부
  - 이력
- Code Generation에서 정함
  - 표·인덱스·제약의 정확한 이름
  - 목록 API의 필터·정렬·쪽 크기(U10 목록과 같은 방식)
  - 오류 코드 문자열
