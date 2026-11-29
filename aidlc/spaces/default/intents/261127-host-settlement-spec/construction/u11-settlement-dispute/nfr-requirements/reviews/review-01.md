## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-requirements/reliability-requirements.md > NFR4.4, 그리고 tech-stack-decisions.md > 정합성 행 | NFR4.4는 "DISPUTE 조정마다 승인 이의가 있다"는 불변식을 "모든 정산 DB 시험 끝의 자동 점검"에 넣으라고 합니다. 그런데 U10의 자동 점검(`tests/db/statement/conftest.py`의 autouse `consistent`)은 `tests/db/statement/` 시험에만 걸리고, 그 시험 중 `test_payout_and_concurrency.py`(184~221행)와 `test_reflection.py`(140·151행)는 이의 행 없이 `source_type="DISPUTE"` 조정을 직접 만듭니다. U10 자동 점검이나 U10 `reflection.py`가 끝에 부르는 `integrity_violations`(371행)에 U11 불변식을 넣으면 이 U10 시험 6곳이 실패하고, 운영의 반영 작업도 위반 로그를 남깁니다. 반대로 U11 시험에는 U10 conftest가 적용되지 않아 점검 방법이 비어 있습니다. 이는 NFR8.22(기존 U10 시험 통과, U10 동작 불변)와도 충돌합니다. 또 U10 `statement` 패키지가 U11 `dispute` 모듈을 불러야 하면 U11이 U10을 부르는 방향과 맞물려 순환 의존이 생깁니다. FD BR3.2는 "반영 작업 끝"도 점검 대상이라고 적었습니다. | NFR4.4와 tech-stack-decisions.md에 점검 위치를 정하십시오. 예: (a) U11 점검은 `dispute` 패키지의 별도 함수로 두고 U11 DB 시험 conftest의 자동 점검에서만 부릅니다. U10 conftest와 `reflection.py`는 바꾸지 않고, "DISPUTE 조정마다 승인 이의" 방향은 U11 시험 범위에서만 검사합니다. (b) U10 쪽에 넣는다면 U10의 DISPUTE 조정 시험 데이터를 함께 고친다는 점과 순환 의존을 피하는 방법(함수 주입 등)을 명시합니다. FD BR3.2의 "반영 작업 끝" 문구와의 관계도 정리하십시오(반영 작업에는 넣지 않는다면 FD 반영 필요 여부를 적습니다). | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-requirements/reliability-requirements.md > NFR4.4 | 정산서당 SUBMITTED 이의는 많아야 하나(BR1.4)라는 불변식은 MySQL에서 DB 제약으로 막을 수 없는데 점검 항목에 없습니다. 이의 상태와 결정 필드의 조합(entities.md의 entity_constraints, 예: REJECTED에 조정 ID가 있는 경우)도 점검되지 않습니다. 모두 NFR3.25와 이중 방어가 되는 항목입니다. | NFR4.4에 "같은 정산서의 SUBMITTED 이의 2건 이상은 위반"과 "상태별 결정 필드 조합 위반은 위반"을 넣거나, 시험으로만 확인한다고 적으십시오. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-requirements/performance-requirements.md > NFR1.8 | "목록 1,000건 중 한 쪽(200건)"이 모호하고(한 쪽은 limit 200인 한 페이지로 읽힘), U10 NFR1.6·1.7이 쓰는 성능 시험 표시(`perf`)와 `[perf]` 출력 방식을 이 요구사항은 적지 않았습니다. 측정 기준도 "경합 없는 한 건"이라 승인(U10 정산서 재계산 포함)의 시험 데이터 크기가 정해져 있지 않습니다. | "limit=200인 한 페이지"로 고치고 `perf` 표시를 적으십시오. 승인 시험의 정산서 항목 규모(예: 항목 1,000건인 정산서)를 한 줄로 정하십시오. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-requirements/security-requirements.md > NFR6.33 | 입력 검사 요구사항이 "모르는 필드 400"과 "정수만"에 그칩니다. FD가 정한 금액 절댓값 상한(2^31−1)과 0 거부, REJECT에 금액이 있을 때 400, 이의 내용 2,000자·사유 500자·공백만 거부는 NFR 쪽 검증 방법에 나오지 않습니다. 금액 상한은 합계 계산에 쓰이는 값이라 누락하면 정산서 합계 오버플로 시험이 빠질 수 있습니다. | NFR6.33의 검증 방법에 위 경계값(±2^31−1과 그 바깥, 0, REJECT+금액, 2,000자·2,001자, 500자·501자)을 넣거나 "FD BR1.3·BR2.1·BR2.2 경계 시험을 포함"이라고 적으십시오. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/nfr-requirements/observability-requirements.md > NFR7.74, NFR7.75 | 결정 요청에서 이의가 없을 때(404)의 로그 분류가 없어 NFR7.74의 `not_found`와 비대칭입니다. 또 `result=approved`·`submitted`를 커밋 전에 남기면 커밋이 실패한 경우 거짓 기록이 됩니다. | NFR7.75에 `decision_refused reason=not_found`를 더하고, 성공 로그는 커밋 뒤에 남긴다고 적으십시오. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| ID 충돌 점검(NFR1.8, NFR3.23~25, NFR4.4, NFR5.7, NFR6.31~35, NFR7.72~75, NFR8.22 대 최고 ID NFR1.7, NFR3.22, NFR4.3, NFR5.6, NFR6.30, NFR7.71, NFR8.21) | PASS | 모두 다음 번호이고 충돌·빈 번호 없음. 각 ID는 한 파일에만 있음 |
| traceability.json 대 U10 형식 | PASS | NFR1~NFR8 모두 매핑. NFR2는 N/A에 사유가 있음. U10과 같은 구조 |
| FD 대조(BR1.1~BR4.1, 상태 기계, 409·404 코드) | PASS | 요구사항이 FD의 오류 코드·잠금 순서(이의 → 정산서)와 일치. 오류 400 변환은 `errors.py`의 422→400 처리로 실현 가능 |
| U10 코드 실현 가능성(`service.add_adjustment`, `aggregate.attach`, `statement_session_factory`) | PASS(NFR4.4 제외) | add_adjustment가 정산서 잠금·합계·상태·이력·version 갱신을 하고 PAID·RECOVERED에서 `StatementAlreadyProcessed`를 냄. NFR7.72·7.73·3.24와 맞음. NFR4.4만 위 Major에 걸림 |
| 시험을 실제로 실행하지는 않음 | 해당 없음 | NFR 단계라 코드 산출물이 없어 실행 대상이 없음. 위 Major는 U10 시험 소스를 읽어 확인한 사실 |

### Summary

NFR 8개 묶음이 모두 FD·계약·U10 NFR과 맞고 측정 가능하며 ID 충돌도 없습니다. 다만 NFR4.4의 "자동 점검에 이의 불변식 추가"는 U10 시험과 반영 작업에 그대로 넣으면 U10 DISPUTE 조정 시험 6곳이 실패하거나 U10→U11 순환 의존이 생기므로, 점검 위치를 U11 시험 쪽으로 정해 두어야 합니다(Major 1건, 나머지는 Minor).
