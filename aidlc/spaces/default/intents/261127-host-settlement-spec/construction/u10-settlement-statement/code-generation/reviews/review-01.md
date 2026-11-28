## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | settlement-service/src/settlement/statement/__main__.py > `generate` 명령 (35~40행), generation.py > `generate_month` | API(`POST /admin/statements/drafts`)는 "끝난 달이면서 운영 시작 월 이후"만 받지만, 명령줄 `generate --month`는 이 검사 없이 `generate_month`를 부릅니다. 운영자가 진행 중인 달이나 운영 시작 전 달을 넘기면 그 달의 초안이 만들어지고 생성 실행이 `COMPLETED`로 기록됩니다. 이후 그 달에 들어오는 거래는 초안 갱신이 아니라 확정 후 늦은 거래 조정 경로로 처리되고, 운영 시작 전 달의 정산서가 생깁니다. 금액은 맞지만 BR3.1·BR3.5 의도와 어긋나는 운영 실수 경로입니다. | 월 검사(끝난 달, 운영 시작 월 이후)를 `generate_month` 안이나 공용 함수로 옮겨 API와 명령줄이 같은 검사를 쓰게 하세요. 또는 명령줄에서 같은 검사를 하고 위반 시 종료 코드 2로 끝내세요. | New |
| R-02 | Minor | settlement-service/src/settlement/statement/views.py > `_adjustments` (101~122행), `detail(admin=False)` | 호스트 상세 응답의 조정 항목에 `createdBy`(관리자 주체 ID)와 `originStatementId`가 그대로 들어갑니다. BR7.3은 조정에 원인 유형·ID, 원천 거래 ID, 직전·재계산 지급액, 원인 정산서만 요구하고 작성자 식별자는 요구하지 않습니다. 호스트에게 내부 관리자 식별자가 노출됩니다. | `admin=False`일 때 `createdBy`를 응답에서 빼세요. 관리자 응답은 그대로 둡니다. 호스트 응답에 넣을 필드를 테스트로 고정하세요. | New |
| R-03 | Minor | settlement-service/src/settlement/statement/consistency.py > `recompute_confirmed`, `check_statements` | 정합성 점검은 모두 정산서 안에 저장된 값(항목의 `paid_amount`, 적용 수수료율, 조정 금액)으로만 다시 계산합니다. 원천 거래 기준의 불변식, 즉 "거래별 항목 지급액 + 그 거래의 조정 합 = payout(원천 금액, 반영된 누적 환불)"은 점검하지 않습니다. FR18.3·FR18.4가 깨지는 경우(이월 대기 기준선 오류, 중복·누락 반영)는 시나리오 시험의 기대값으로만 잡히고, 운영 중 점검 6번으로는 잡히지 않습니다. 현재 코드에서 이 불변식이 깨지는 경로는 찾지 못했습니다. | 거래별 불변식을 점검 항목으로 추가하세요. 반영된 환불 합으로 payout을 다시 계산해 항목과 조정(이월 대기 포함)의 합과 비교합니다. 이번 병합을 막을 사항은 아니며 후속 단위에서 해도 됩니다. | New |
| R-04 | Minor | settlement-service/src/settlement/statement/warnings.py > `_from_quarantine` (109~127행), `_from_reviews` | 확정과 관리자 상세 조회마다 열린 격리 사건과 귀속 확인 건을 전부 읽고, 숙소 정보가 없는 사건은 사건마다 `SourceTransaction` 조회를 합니다(N+1). 확정은 정산서 행 잠금을 쥔 채 이 조회를 하므로 열린 사건이 많으면 잠금 시간이 늘어납니다. NFR 상한(상세 10초)을 넘는다는 측정은 없습니다. | 열린 사건 수가 의미 있게 늘면, 예약 ID 목록을 한 번에 조회하도록 바꾸거나 숙소 ID를 사건에 저장하세요. 당장은 열린 사건 수 지표만 관찰하세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| `./scripts/verify.sh` (Main이 실행, 보고 값) | 종료 코드 0, Python 410 통과, 커버리지 95.42% | 보고된 값입니다. 이 검토에서는 다시 실행하지 않았습니다. |
| 코드·시험 직접 읽기 | 결함 없음 (Critical·Major 0건) | 아래 요약의 범위를 확인했습니다. |

### Summary

핵심 확인 사항은 모두 코드로 따라가 확인했고 Critical·Major는 없습니다. 범위는 금액 정확성(FR15, FR18.3, FR18.4, FR14.5), 동시성, API 보안, 시험, 계획과 다른 점입니다. 이 검토에서 DB 실행과 시험 재실행은 하지 않았습니다.

- **금액**: `reflected_payout`은 반영 기록 기준 누적 환불로 직전 지급액을 다시 계산하므로 초기 반영 합산 환불, 이월 대기 연속 부분 환불, 늦은 거래 기준선이 이어집니다. 조정 금액은 `recalculated − previous`로 모두 같은 기준선에서 이어져 합이 맞습니다.
- **중복·누락**: 환불 반영 기록(원천 환불 키)과 조정·이월 대기 유일 키가 정확히 한 번 처리를 막습니다. 늦은 거래와 이월 대기 거래도 후보 조회에서 제외됩니다.
- **동시성**: 변경은 모두 첫 SQL이 정산서 행 잠금이고, 판단은 `populate_existing`으로 잠금 뒤에 읽습니다. 잠금 전에 읽은 상태가 바뀌면 `process_key`가 다시 판단합니다. 한 트랜잭션은 정산서 행을 하나만 잠급니다. 정산서 생성은 저장점으로 유일 키 경합을 처리하고, 이월 대기 경합은 작업 잠금이 막습니다. `session.begin()` 안의 `rollback()` 뒤 `continue`는 SQLAlchemy 종료 처리상 오류가 나지 않습니다.
- **API**: `require_admin`·`require_host`, 호스트 404, `If-Match` 파싱과 순서(version 다음 상태), `overrideReason` strip, 오류 코드가 functional-spec과 맞고 로그와 응답에 본문이 남지 않습니다.
- **시험**: 시험은 구체적 기대값을 검증하고(예: −27,000·−18,000 연속 조정, 이월 대기 재현) 동시 확정 스레드 시험이 있습니다. 항상 통과하는 단언은 찾지 못했습니다. 자동 정합성 픽스처는 정상적으로 동작하지만 위 Minor 3번처럼 원천 기준 불변식은 검증하지 않습니다.
- **계획과 다른 점**: 6건 모두 받아들일 만합니다. `jobs_lock.py` 분리, `attempts` 열, 반영 기록 기반 재계산(값이 같음), 503 `STATEMENT_JOBS_UNAVAILABLE`, DRAFT에 대한 `add_adjustment` 거부(`INVALID_STATUS`)입니다.

위 Minor 4건은 병합을 막지 않습니다.
