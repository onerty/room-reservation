## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/functional-design/functional-spec.md > 3.1 이의 제기, 3.2 결정 (트랜잭션 시작) | 두 흐름이 "트랜잭션(READ COMMITTED)"이라고만 쓰고 어떤 세션 팩토리를 쓰는지 적지 않았습니다. U10의 READ COMMITTED 세션은 `app.state.statement_session_factory`(`aggregate.statement_session_factory`)이고, 기본 `get_session`은 이 격리 수준이 아닙니다. 기본 세션을 쓰면 U10 `add_adjustment`가 전제한 잠금 읽기 규칙(첫 읽기가 잠금 읽기, READ COMMITTED)이 어긋날 수 있습니다. U10 `record_payout`처럼 `with factory() as session: with session.begin():` 형태가 맞습니다. | 두 서비스 경로가 `statement_session_factory`를 쓰고 `session.begin()` 블록 안에서 `StatementError`를 잡아 `_error`로 응답한다고 한 줄 적습니다. 결정은 이의 행 잠금 읽기가 첫 SQL이고, 그 뒤 `add_adjustment`가 정산서를 잠근다는 점을 함께 적습니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/functional-design/rules.md > BR1.3 | 길이 기준이 모호합니다. "앞뒤 공백을 뺀 길이로 0이면 400, 2,000자 초과면 400"인데 "저장은 받은 그대로"입니다. 2,000자 검사가 원문 기준인지 공백 제거 기준인지 정해지지 않았고, 공백 제거 기준이면 원문이 열 길이(2,000)를 넘어 MySQL strict 모드에서 500이 날 수 있습니다. | 2,000자 검사를 원문 길이에 적용한다고 명시하거나, 공백을 제거해 저장한다고 정합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/functional-design/rules.md > BR3.2 (정합성 점검) | 불변식에 이의의 `statementId`와 조정의 `statement_id`가 같은지가 빠져 있습니다(금액만 비교). 점검을 어디서 어떻게 실행하는지(U10 `consistency.py`에 함수 추가인지, 별도 호출인지)도 없습니다. `entities.md`의 상태별 필드 제약(APPROVED면 결정 필드 모두 있음 등)을 점검하는지도 불명확합니다. | BR3.2에 정산서 ID 일치를 더하고, 점검을 `consistency.py`에 U11 함수로 더해 같은 방식으로 호출한다고 적습니다. 상태별 필드 제약은 DB CHECK 제약으로 둘지 Code Generation에서 정하도록 표시합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/functional-design/functional-spec.md > 3.2 4항 | `add_adjustment`가 `StatementAlreadyProcessed` 말고 `StatementError`(404 NOT_FOUND, 409 INVALID_STATUS)도 낼 수 있는데 매핑이 없습니다. 이의가 있는 정산서는 확정 이후라 정상 흐름에서는 나오지 않지만, 구현자가 처리 방식을 추측하게 됩니다. | `StatementError`는 코드·상태를 그대로 응답에 쓰고 트랜잭션을 되돌린다고 한 줄 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/functional-design/functional-spec.md > 1. 범위 (호스트용 조회 없음) | 호스트가 자기 이의의 반려 결과와 사유를 볼 방법이 없습니다. 승인은 정산서 조정으로 보이지만 반려는 보이지 않습니다. 이력 표(`dispute_status_history`)도 읽는 API가 없습니다(FR21.4는 기록 요건이라 충족). 계약에 없는 범위 결정이라 차단 사항은 아닙니다. | 후속 범위로 기록해 두거나, 호스트 정산서 상세에 이의 상태를 노출할지 사람이 정하도록 열린 항목으로 남깁니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 코드 대조(U10 `service.py`, `aggregate.py`, `models.py`, `api.py`, `errors.py`) | 설계 가정과 일치 | `add_adjustment`는 첫 SQL로 `lock_statement`(`FOR UPDATE`)를 호출하고, 같은 원인 키는 기존 조정을 돌려주며, PAID·RECOVERED면 `StatementAlreadyProcessed`(409 `STATEMENT_ALREADY_PROCESSED`)를 냅니다. `attach`가 합계와 부호 상태 전이를 다시 계산하고 `bump`로 version을 올립니다. `source_id`는 `String(64)`라 이의 ID 문자열이 들어가고, `(source_type, source_id)` 유일 키와 `SOURCE_TYPES`에 DISPUTE가 있어 이중 방어가 성립합니다. 마이그레이션 최신은 0003이라 다음은 0004가 맞습니다. 목록은 `limit` 1~200(기본 50)과 `offset`이고, 422는 400 `VALIDATION_ERROR`로 바뀝니다. |
| 잠금 순서·교착 분석 | 문제 없음 | 이의 제기는 정산서 행만 잠그고 이의 행을 잠그지 않습니다(중복 확인은 정산서 잠금 아래 비잠금 읽기). 결정은 이의 행, 정산서 행 순이고, 지급 기록과 반영은 정산서 행만 잠급니다. 이의 행을 잡은 쪽이 정산서를 기다리고 정산서를 잡은 쪽이 기존 이의 행을 기다리는 경로가 없어 순환이 없습니다. 같은 정산서의 이의 둘 승인도 정산서 잠금에서 직렬화됩니다. |
| 지급 대 승인 경합 | 설계 타당 | 지급이 먼저 커밋되면 승인은 PAID를 보고 409로 되돌아가 이의가 SUBMITTED로 남습니다. 승인이 먼저면 지급은 바뀐 version으로 If-Match 충돌이나 새 합계를 보며, FR19.5·decisions.md와 일치합니다. |
| 계약 대조(C7·C8·C9) | 일치, 추가 항목 문서화됨 | 409 `DISPUTE_ALREADY_OPEN`과 `DISPUTE_ALREADY_DECIDED`는 계약에 없는 추가이며 계약 반영을 Main에 요청한다고 적었습니다. 의미는 FR21.1과 충돌하지 않습니다. 목록 필터 `status`·`statementId`도 추가 항목입니다. |
| traceability.json | 정합 | FR21.1~FR21.4가 모두 규칙에 대응하고 BR3.x는 NFR 근거로 N/A 처리되어 있습니다. |

### Summary

이의 규칙은 FR21과 계약 C7·C8·C9에 맞고, U10 `add_adjustment`의 잠금·멱등·처리 완료 거부 동작과 잠금 순서(이의, 정산서)는 교착 없이 지급과의 경합을 정리합니다. Critical·Major는 없고, READ COMMITTED 세션 팩토리 명시와 입력 길이 기준 같은 다섯 가지 Minor는 Code Generation에서 정해도 되는 수준입니다.
