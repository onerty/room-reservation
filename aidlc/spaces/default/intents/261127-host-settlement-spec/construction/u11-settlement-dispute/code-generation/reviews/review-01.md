## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29 (지시서에 `Date for this review:` 줄이 없어 환경의 오늘 날짜를 적었습니다)
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | settlement-service/src/settlement/dispute/consistency.py > check_disputes 항목 (2) | BR3.2는 "DISPUTE 조정마다 APPROVED 이의가 있다"고 하지만, 코드는 원인 ID가 존재하는 이의를 가리킬 때만 검사합니다. 이의 행이 없는 DISPUTE 조정은 조용히 통과합니다. 이유(U10 시험이 이의 없이 DISPUTE 조정을 만듦)는 규칙 문서에만 있고 함수 docstring과 code-summary에는 없습니다. | docstring과 code-summary "알려진 한계"에 고아 조정은 검사하지 않는다는 점을 한 줄로 적습니다. | New |
| R-02 | Minor | settlement-service/src/settlement/dispute/consistency.py > `source_id.isdigit()` 뒤 `int(source_id)` | `str.isdigit()`은 `'²'` 같은 유니코드 숫자도 참으로 보는데 `int('²')`는 ValueError입니다. 지금은 원인 ID가 숫자 문자열뿐이라 닿지 않지만, 시험 전용 점검 함수가 예외로 죽을 수 있습니다. | `isascii() and isdigit()`로 바꾸거나 try/except로 감쌉니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/code-generation/traceability.json > coverage의 BR1.5, BR2.4, BR3.2, BR4.1 | 이 네 항목의 target이 시험이 아니라 소스 파일(service.py, consistency.py, api.py)입니다. 같은 문서 code-summary의 표에는 대응 시험(flow, api, consistency)이 있어 추적이 두 곳으로 갈립니다. 나머지 항목은 모두 시험 파일입니다. | target을 구현 소스에서 해당 시험 파일로 바꾸거나, 소스와 시험을 함께 적습니다. | New |
| R-04 | Minor | settlement-service/tests/db/statement/dispute/test_dispute_source.py | DB 데이터를 쓰지 않는 시험인데 `tests/db/` 아래라 폴더 공통 픽스처 때문에 DB 접속이 필요합니다. code-summary가 계획과 다른 점으로 적었지만, DB가 없는 환경에서는 소스 검사까지 건너뛰거나 실패합니다. | 이 시험을 DB 공통 픽스처가 없는 위치(예: `tests/`)로 옮기거나, 그대로 두려면 이유를 시험 docstring에 남깁니다. | New |
| R-05 | Minor | settlement-service/tests/db/statement/dispute/test_dispute_concurrency.py > `_blocked_until_commit` | `assert not done.wait(1.0)`로 "잠금 때문에 기다린다"를 1초 대기로 판정합니다. 느린 CI에서 스레드가 늦게 시작해 판정이 약해지거나, 반대로 잠금이 풀린 뒤에도 통과할 수 있습니다. 결과 코드로 순서를 확인해 실제로는 안전하지만 대기 증명은 시간에 기대고 있습니다. | 필요하면 `information_schema` 또는 `performance_schema`의 잠금 대기 조회로 바꿉니다. 지금 수준을 받아들이면 그대로 둡니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| `./scripts/verify.sh`(지시서에 기록된 실행) | 종료 코드 0, Python 470건 통과, 커버리지 95.79% | 80% 하한 이상입니다. 이번 검토에서는 다시 실행하지 않았습니다. |
| 기준선 키트(지시서에 기록된 실행) | 37 PASS, 회귀 0건 | 기존 기능 회귀 없음으로 받아들입니다. |
| 정적 대조(모델 대 마이그레이션 0004) | CHECK 세 개와 FK·인덱스 이름이 일치함 | `DECISION_FIELDS_CHECK` 문자열이 모델과 마이그레이션에서 같고, `in_check`와 마이그레이션 `_in`의 형식도 같습니다. 스키마 비교 시험이 U11 표를 포함합니다. |

### 확인한 사항 요약

- **BR1~BR4 정합성**
  - 이의 제기: 첫 SQL이 정산서 행 잠금(`lock_statement`)입니다. 남의 정산서와 초안은 404, PAID·RECOVERED는 409 `DISPUTE_NOT_ALLOWED`, 열린 이의는 409 `DISPUTE_ALREADY_OPEN`입니다.
  - 결정: 첫 SQL이 이의 행 잠금입니다. SUBMITTED가 아니면 409 `DISPUTE_ALREADY_DECIDED`입니다. 승인은 U10 `add_adjustment`를 같은 세션에서 부릅니다. `StatementAlreadyProcessed`는 409 `STATEMENT_ALREADY_PROCESSED`로 바뀌고 이의는 SUBMITTED로 남습니다. 반려는 정산서를 건드리지 않습니다.
  - 잠금 순서: 이의, 정산서 순서입니다. 이의 제기와 지급 기록은 정산서 행만 잠그므로 순환이 없습니다. 이의 제기의 열린 이의 확인은 잠금 없는 읽기이고 정산서 잠금 아래에서 하므로 READ COMMITTED에서 안전합니다.
- **원자성**: API가 `session.begin()` 안에서 서비스를 부르고, 예외가 나면 조정, 정산서, 이의, 이력이 모두 되돌아갑니다. 실패 주입 시험이 승인, 반려, 접수 세 경로를 모두 확인합니다.
- **입력 검사**
  - 본문 모델이 `extra="forbid"`와 `strict=True`이고 금액이 `StrictInt`이라 `true`, `"10"`, `10.0`이 거부됩니다.
  - 공백만 있는 값은 원문을 바꾸지 않고 거부합니다. 승인 금액이 null 또는 0이면 400, 반려에 금액이 있으면 400입니다.
  - 경로 ID 범위와 쿼리 범위도 400입니다. 검증 오류 핸들러가 입력값을 응답에 싣지 않습니다.
- **로그**: 이의 내용, 사유, 금액이 로그에 없고, 시험이 비밀 문자열 부재를 확인합니다. 성공 로그는 커밋 뒤에 남깁니다.
- **CHECK와 모델**: 모델과 마이그레이션의 결정 필드 CHECK가 같고 점검 함수 (4)와도 같은 규칙입니다. CHECK를 잠시 끄는 시험은 `finally`로 되돌립니다.
- **시험 정리 순서**: `dispute_status_history`, `settlement_dispute`가 `_U10_TABLES` 맨 앞에 있어 외래 키 참조 순서가 맞습니다.
- **시험 품질**: 동시성 시험이 잠금 보유 상태를 만들어 순서를 고정하고(결정 대 결정, 지급 대 승인 양방향, 접수 대 접수, 접수 대 승인), 실패 주입은 이전 상태와 건수를 비교합니다. 단순 통과 시험은 보이지 않습니다.
- **계획 대비 차이**: code-summary에 적은 두 가지(source 시험의 DB 픽스처 의존, 실패 주입 범위 확대)뿐이고, 둘 다 설계를 약화하지 않습니다.

### Summary

BR1~BR4, 잠금 순서, 같은 트랜잭션 승인, 오류 코드, 입력 검사, 로그 규칙이 승인된 설계와 U10 `add_adjustment`의 호출 형식에 맞고, 교착 위험과 원자성 결함은 찾지 못했습니다. Critical과 Major는 없고 Minor 다섯 건(점검 함수의 범위 설명, 유니코드 숫자, 추적 대상 표기, 시험 위치, 대기 판정)은 선택적으로 다듬을 수 있습니다.

READY
