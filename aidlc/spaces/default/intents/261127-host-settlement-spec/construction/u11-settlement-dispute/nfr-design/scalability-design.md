# U11 동시성 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

## 1. 잠금 순서 (BR3.1)

| 흐름 | 첫 SQL | 다음 |
|---|---|---|
| 이의 제기 | 정산서 행 `SELECT … FOR UPDATE`(U10 `lock_statement`) | 같은 정산서의 SUBMITTED 이의 조회(잠금 없음), INSERT |
| 결정 | 이의 행 `SELECT … FOR UPDATE`(`populate_existing`) | 승인이면 U10 `add_adjustment`가 정산서 행 잠금 |
| U10 지급 기록·확정·반영 | 정산서 행 잠금 | (이의 행을 잡지 않음) |

- 이의 행을 잡고 정산서를 기다리는 흐름은 결정 하나뿐입니다. 정산서를 잡고 이의 행을 기다리는 흐름은 없습니다(이의 제기는 기존 이의 행을 잠그지 않음). 그래서 순환이 없습니다.
- 열린 이의 하나(BR1.4)는 정산서 행 잠금으로 직렬화됩니다. 두 이의 제기가 동시에 오면 둘째는 첫째 커밋 뒤 SUBMITTED를 보고 409입니다(READ COMMITTED라 커밋된 행이 보임).

## 2. 경합 시험 (NFR3.23~3.25)

시험은 두 세션(U10 `statement_session_factory`)과 래치로 순서를 고정합니다.
- **결정 둘**: 세션 A가 이의 행을 잡은 채 기다리는 동안 세션 B가 결정을 시도합니다(대기). A가 커밋하면 B는 409 `DISPUTE_ALREADY_DECIDED`이고, 조정은 1건입니다.
- **지급 먼저**: U10 `record_payout`이 커밋된 뒤 승인합니다. 결과는 409 `STATEMENT_ALREADY_PROCESSED`이고 조정 0건, 이의는 SUBMITTED입니다.
- **승인 먼저**: 승인 커밋 뒤 옛 version으로 지급을 기록하면 409(U10 version 충돌)입니다.
- **이의 제기 둘**: 두 스레드가 동시에 제기하면 201 1건, 409 `DISPUTE_ALREADY_OPEN` 1건이고 500이나 교착이 없습니다.
