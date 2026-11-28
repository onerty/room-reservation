# U10 신뢰성 설계: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-requirements/`(전체), `construction/u10-settlement-statement/functional-design/`(BR1~BR10, functional-spec), `inception/contract-design/contract-summary.md`(C7·C8, C9), U8·U9 코드(`settlement-service/src/settlement/`)

## 1. 트랜잭션 경계 (NFR3.13, NFR4.3, NFR7.41)

- 정산서 하나 = 트랜잭션 하나입니다. 항목·반영 기록·조정·합계·상태·이력·지급 기록을 함께 커밋합니다. 그래서 정산서는 늘 일관된 상태입니다(BR3.3).
- 월 생성 실행 기록
  - 시작할 때 RUNNING으로 커밋하고, 모든 묶음이 성공하면 COMPLETED로 커밋합니다.
  - 묶음 하나가 실패하면 그 묶음만 롤백하고 ERROR 로그를 남긴 뒤 나머지를 계속합니다. 실행 기록은 RUNNING으로 남습니다.
- 반영 작업도 정산서별로 같은 방식입니다. 실패한 정산서의 미반영 건은 다음 주기에 다시 찾아집니다(반영 기록이 없으므로).
- DB 연결 오류처럼 작업 전체가 계속할 수 없는 오류는 작업을 멈추고 ERROR를 남깁니다. 다음 주기에 다시 합니다(계약 5절).

## 2. 정합성 점검 (NFR4.1, NFR4.2)

- `consistency.check_statements(session, ids=None)`은 정산서마다 다음 네 가지를 비교하고, 불일치 목록 `[{statementId, field, stored, recomputed}]`을 돌려줍니다.
  - lineTotal과 Σ항목 지급액
  - adjustmentTotal과 Σ조정
  - totalAmount와 lineTotal + adjustmentTotal
  - Σ결제 − Σ환불 − Σ수수료 + Σ조정과 totalAmount
- `consistency.recompute_confirmed(...)`은 확정 정산서의 항목을 저장된 입력(결제, 누적 환불, bp)으로 다시 계산해 비교합니다.
- 시험: 모든 시나리오 시험의 정리 단계(픽스처)에서 점검 결과가 비어 있는지 확인합니다. 값을 일부러 어긋나게 한 시험으로 점검이 잡는지 확인합니다.
- 반영 작업은 끝에 이번에 바꾼 정산서만 점검합니다. 불일치가 있으면 ERROR `statement.inconsistent`를 남깁니다(값 없이 ID와 필드).

## 3. 확정 전 대사 점검 (NFR7.39)

- `warnings.build(session, statement)`
  - U9 `reconciliation_status()`에서 전역 경고(빈틈, 불일치)를 만듭니다.
  - 미해결 격리 사건·귀속 확인 건에서 관련 경고를 만듭니다.
    - 숙소·호스트 판단 순서: 격리 사건 payload의 accommodationId·hostId → 예약 ID로 원천 거래 → 판단 불가(전역)
    - 귀속 확인 건은 proposed의 accommodationId가 있으면 관련, 없으면 전역입니다.
- 대사 조회에서 DB 오류가 나면 확정은 503 RECONCILIATION_UNAVAILABLE이고 확정하지 않습니다. 관리자 상세는 경고 대신 `reconciliationWarnings: null`과 `reconciliationError: true`를 줍니다.

## 4. 늦은 반영 (NFR7.40)

- 반영 작업은 미반영 건을 "반영 기록 없음" 조건으로 찾습니다. 그래서 위치 기준 누락이 없고, 실패한 실행도 다음 실행이 다시 찾습니다.
- 시험: 확정 직후 환불·늦은 거래, 처리 완료 뒤 이월, 이월 대기 중 연속 부분 환불, 생성 실행 전 달의 거래(건드리지 않음)

## 5. 정합성 점검 추가 항목 (리뷰 1차 Major 2 반영)

`check_statements`는 2절의 네 가지에 더해 다음을 확인합니다.
- 점검 5: 항목마다 refundAmountTotal = backfilledRefundAmount + Σ(그 항목에 반영 기록된 원천 환불 금액)입니다(BR3.2).
- 점검 6: 표 사이 중복이 없습니다.
  - 같은 원인 키 (원인 유형, 원인 ID)가 조정 표에 둘 이상 없습니다.
  - 이월 대기 조정이 PENDING인데 같은 키의 조정이 있는 경우가 없습니다. APPLIED는 appliedAdjustmentId 하나와만 짝을 이룹니다.
  - 정산 항목이 있는 원천 거래에 LATE_TRANSACTION 조정이 없습니다.
  - 원천 환불 하나에 반영 기록이 둘 이상 없습니다(기본 키).
- 표 사이 중복은 DB 제약으로 막을 수 없습니다. 작업 잠금(한 번에 하나), 잠금 뒤 다시 확인(4절), 이 점검의 세 가지로 막습니다. 반영 작업이 끝날 때마다 점검 6을 실행하고, 위반이 있으면 ERROR를 남깁니다. 시험에서는 위반을 일부러 만들어 점검이 잡는지 확인합니다.
- 작업 잠금 연결이 끊긴 것을 다음 묶음 전에 확인하면(scalability-design 1절) 작업을 멈춥니다. 그래서 겹친 실행이 계속 쓰지 않습니다.

## 6. 대사 조회 경계 (리뷰 1차 Minor 반영)

- 수집 설정(`SETTLEMENT_SOURCE_SCHEMA`)이 없으면 U9 `reconciliation_status()`를 부를 수 없습니다. 이 경우 전역 경고 `INGESTION_NOT_CONFIGURED` 하나를 넣고 확정은 막지 않습니다. 관련 경고는 정산 스키마의 격리 사건·귀속 확인 표에서 그대로 계산합니다.
- 계약 C9와 다른 점: U10은 미반영 환불·거래를 찾을 때 U9 표(원천 거래·원천 환불)를 같은 스키마에서 직접 읽습니다. 집합 단위 반대 결합 한 번으로 찾아야 NFR1.6을 맞출 수 있기 때문입니다. U9 표는 읽기만 하고, 열 의미는 U9 entities.md를 따릅니다. 대사 결과는 C9의 `reconciliation_status()`를 그대로 씁니다.
