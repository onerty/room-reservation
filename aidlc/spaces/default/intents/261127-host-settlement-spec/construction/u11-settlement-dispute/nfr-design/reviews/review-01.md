## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-design/logical-components.md > 1. 구성 요소(마이그레이션 시험 반영 행) | 시험 정리 위치가 빠져 있습니다. U10 `tests/db/conftest.py`의 `_clear`는 시험마다 고정 목록(`_U10_TABLES`)으로 `DELETE FROM`을 합니다. U11 표 `settlement_dispute`와 이의 이력 표는 `settlement_statement`·`settlement_adjustment`를 외래 키로 참조합니다. 목록에 넣지 않으면 `DELETE FROM settlement_statement`가 외래 키 오류로 실패해, U11뿐 아니라 U10 DB 시험 전체가 깨집니다. 이 행에는 `env.py`, `test_schema.py`, `test_migrations.py`만 적혀 있습니다. | `tests/db/conftest.py`의 `_U10_TABLES` 맨 앞(참조하는 쪽부터)에 이의 이력 표, 이의 표를 넣는다고 구성 요소 표에 적으십시오. 이 변경이 U10 시험 지원 파일을 건드린다는 점(NFR8.22와의 관계)도 한 줄 적으십시오. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-design/security-design.md > 1. 권한(서비스 `submit`의 404 설명) | 404 오류 코드를 `STATEMENT_NOT_FOUND`라고 적었고 "U10 호스트 상세와 같은 코드"라고 했습니다. 실제 U10 코드(`statement/api.py`의 호스트 상세, `service._not_found`)와 계약 U10 오류 코드 표는 `NOT_FOUND`입니다. 설계대로 만들면 같은 상황에서 U10과 U11이 다른 코드를 내고, 계약과도 어긋납니다. 이의 없음(결정 경로)의 404 코드도 어디에도 정해져 있지 않습니다. | `NOT_FOUND`로 고치십시오. 결정 경로의 이의 없음 404도 같은 `NOT_FOUND`(U10 `StatementError(404, "NOT_FOUND", …)` 형식)로 명시하십시오. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-design/logical-components.md > 1. 구성 요소(시험 행), reliability-design.md > 2. 정합성 점검 | (1) `tests/db/statement/dispute/`에 `__init__.py` 언급이 없습니다. 기존 시험 폴더는 모두 `__init__.py`가 있고 U10 conftest가 `from ..conftest import …` 상대 임포트를 씁니다. 하위 폴더의 conftest 상속과 autouse 자동 점검 상속 자체는 pytest에서 됩니다. 그러나 `__init__.py`가 없으면 새 conftest가 `conftest`라는 이름으로 불러지고, 상대 임포트를 쓸 수 없어 U10 폴더와 규칙이 달라집니다. (2) U10 `consistent` 픽스처는 `allow_inconsistency` 표시가 있으면 점검을 건너뜁니다. U11 conftest의 `check_disputes` 자동 점검도 같은 표시를 따른다고 적혀 있지 않으면, 일부러 위반을 만드는 시험 네 종류가 자기 점검에서 실패합니다. | `dispute/__init__.py`를 만든다고 적으십시오. U11 conftest의 자동 점검도 `allow_inconsistency` 표시를 확인한 뒤 건너뛴다고 한 줄 더하십시오. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-design/security-design.md > 2. 입력 | 결정 본문에서 REJECT일 때 `adjustmentAmount: null`을 "없음"으로 볼지 "있음(400)"으로 볼지 정해져 있지 않습니다. `StrictInt` 하나에 `ge`/`le`를 쓰는 방식은 범위를 표현하지만 0 거부는 모델 검증기에서 해야 합니다(설계는 검증기를 쓴다고 했으므로 실현 가능). 공백 제거는 검증용으로만 하고 저장은 원문이어야 하므로 `str_strip_whitespace`를 쓰면 안 됩니다. | `StrictInt \| None`으로 두고 null은 "없음"과 같이 다룬다고 한 줄 적으십시오. `str_strip_whitespace`를 쓰지 않고 검증기에서 `strip()`으로 비교한다고 적으십시오. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 잠금 순서·교착 검토(코드 대조: `aggregate.lock_statement`, `service.add_adjustment`) | PASS | 이의 제기는 정산서 행 잠금 → 잠금 없는 SUBMITTED 조회 → INSERT입니다. 결정은 이의 행 → `add_adjustment`의 정산서 행입니다. U10 지급은 정산서 행만 잠급니다. 정산서를 잡은 채 이의 행을 기다리는 흐름이 없어 순환이 없습니다. 새 이의 INSERT는 결정이 잡은 이의 행과 겹치지 않습니다 |
| 열린 이의 하나의 직렬화(READ COMMITTED) | PASS | 정산서 행 `FOR UPDATE`로 직렬화되고, 둘째는 첫째 커밋 뒤 새 스냅샷에서 SUBMITTED를 봅니다. 결정 쪽 변경은 SUBMITTED를 줄이기만 해서 깨뜨리지 않습니다 |
| 실패 주입(이력 INSERT를 `monkeypatch`) | PASS | `with factory() as session, session.begin():`에서 예외가 나가면 `add_adjustment`의 조정·합계·상태·이력·version이 함께 되돌아갑니다. 주입 대상 `_history`는 U11 모듈 안의 함수이므로 U10 `add_history`는 그대로입니다 |
| U10 자동 점검(`check_statements`, `recompute_confirmed`, `integrity_violations`)과 U11 DISPUTE 조정 | PASS | 합계·장부 점검은 조정 합을 포함합니다. `integrity_violations`는 이월 조정과 TRANSACTION 조정만 봅니다. U10 시험도 이미 DISPUTE 조정을 만들어 통과하고 있어 U11이 만든 조정이 점검을 깨지 않습니다. 이의 쪽 불변식은 U11 별도 함수라 순환이 없습니다 |
| 하위 폴더 conftest 상속 | PASS(조건부) | `tests/db/statement/conftest.py`의 픽스처와 autouse는 하위 폴더에도 적용됩니다. `__init__.py` 권고는 위 Minor 참조 |
| 오류 변환·라우터 연결(`errors.py` 422→400, `startup.py`, `app.state.statement_session_factory`) | PASS | 요청 검증 오류는 400 `VALIDATION_ERROR`로 바뀌고, `include_router` 두 줄과 세션 팩토리 사용이 U10과 같은 방식입니다. 인증 오류(401·403)는 의존성에서 먼저 나와 본문 검증(400)보다 앞섭니다 |
| 마이그레이션 시험 반영(`env.py`, `test_schema.py`, `test_migrations.py`) | PASS(Major 1건 제외) | `env.py` 임포트, 리비전 목록(0004) 갱신이 필요한 위치가 맞습니다. 시험 정리 목록(`tests/db/conftest.py`)만 빠져 있습니다 |
| 성능 설계 현실성 | PASS | 승인은 이의 잠금, 정산서 잠금, 합계 재계산(항목 1,000건 합산), 쓰기 2건입니다. 합계 열이 BigInteger이고 단건 1초·10초 기준이 충분히 여유가 있습니다. 목록은 인덱스와 `limit ≤ 200`이라 문제없습니다 |
| 시험 실행 | 해당 없음 | NFR 설계 단계라 U11 코드가 없습니다. 위 판단은 U10 소스와 시험 지원 파일을 읽어 확인했습니다 |

### Summary

잠금 순서, 열린 이의 직렬화, 승인 원자성, U10 점검과의 공존은 U10 코드와 맞고 교착이나 정합성 위험이 없습니다. 다만 시험 정리 목록(`tests/db/conftest.py`)에 U11 표를 넣는 일이 설계에서 빠져 U10 시험까지 깨질 수 있고, 404 오류 코드는 U10과 계약의 `NOT_FOUND`로 고쳐야 합니다. 이 둘(Major 2건)을 고치면 구현할 수 있습니다.
