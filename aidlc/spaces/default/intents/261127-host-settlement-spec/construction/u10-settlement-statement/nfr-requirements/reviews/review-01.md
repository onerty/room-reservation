## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/scalability-requirements.md > NFR3.10, tech-stack-decisions.md > 동시성 | 인스턴스가 여럿이어도 한 번에 하나만 실행한다고 하지만, 그 잠금을 무엇으로 얼마나 오래 잡는지 정하지 않았습니다. 기존 `settlement_lock`은 `SELECT … FOR UPDATE` 행 잠금이라 트랜잭션이 끝나면 풀립니다. 그런데 FD 3.1은 묶음마다 별도 트랜잭션으로 커밋하고 실행 전체(최대 10분, NFR1.4)가 잠금 안에 있어야 합니다. 묶음 커밋에 잠금이 같이 풀리면 두 인스턴스가 같은 달을 겹쳐 처리하고, 이월 대기 조정(PENDING→APPLIED)과 확정 후 반영 작업의 직전 지급액 계산이 겹칩니다. 검증도 "한 프로세스의 두 스레드"뿐이라 다중 인스턴스를 증명하지 못합니다. `statement_jobs` 잠금 행을 0003 리비전에서 시드해야 한다는 요구도 없습니다. | NFR3.10에 다음을 추가합니다. (1) 잠금은 실행 전체 동안 유지되는 전용 연결/트랜잭션에서 잡고, 묶음 트랜잭션과 분리합니다. (2) 잠금 행 `statement_jobs`는 0003 리비전이 만듭니다(없으면 `LockNotFound`로 실패). (3) 대기 시간 설정(주기 작업은 즉시 건너뛰기, API는 5초)을 적습니다. (4) 검증은 별도 세션 두 개로 시험합니다. 이월 대기 조정은 정산서 행이 없어 행 잠금으로 보호되지 않으므로, 이 이름 잠금이 유일한 보호임을 근거에 적습니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/scalability-requirements.md > NFR3.13, reliability-requirements.md > NFR4.3 | 중복 방지가 시험(생성 2회, 반영 2회)으로만 서술돼 있습니다. FD entities.md는 정산 항목 원천 거래 ID, 조정 (sourceType, sourceId), 반영 기록 sourceRefundId를 유일 제약으로 두는데, 이름 잠금이 풀리는 경우의 마지막 방어선인 이 제약이 NFR에 없습니다. | NFR3.13 또는 NFR4.3에 "유일 제약이 중복의 최종 방어선"을 요구로 넣고, 마이그레이션 시험에서 제약 존재를 검사합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/security-requirements.md > NFR6.28 | 수행자는 토큰 sub로만 정의됩니다. 주기 작업이 만드는 이력(생성, 부호 전이, 반영 작업, U11 add_adjustment)의 수행자 값이 정해지지 않아, 이력 행 actorId가 NULL이거나 제각각이 될 수 있습니다. 확정 사유는 1~500자지만 공백만 있는 값 처리와 지급 기록 `memo` 길이 상한도 없습니다. | 시스템 수행자 값(예: `SYSTEM`)을 정하고 시험에 넣습니다. overrideReason은 공백 제거 뒤 1~500자, memo는 상한을 정합니다(기본값과 근거만 적으면 됩니다). | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/security-requirements.md > NFR6.27 | 호스트 API 시험 목록에 CUSTOMER·ADMIN 토큰이 호스트 경로에 오는 경우(BR7.1은 HOST가 아니면 403)가 없고, 호스트 목록이 다른 호스트·초안을 섞지 않는지(목록에서 빠짐)도 명시돼 있지 않습니다. 목록(NFR1.7의 1,000건)에 페이지 상한도 없습니다. | 시험 항목에 HOST 외 토큰 403과 목록 누출 없음을 추가하고, 목록 응답의 기본·최대 페이지 크기를 정합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/performance-requirements.md > NFR1.5 | "첫 생성보다 오래 걸리지 않고"는 측정 잡음 때문에 불안정한 시험이 됩니다. | "두 번째 실행 시간 ≤ 첫 실행 × 1.5 또는 10분 이하"처럼 허용 오차를 정하고, 필수 판정은 version 불변으로 합니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/nfr-requirements/observability-requirements.md > NFR8.10, (전체) | feature 범위의 80% 라인 커버리지 하한과 CI 실행이 어느 NFR에도 없습니다. 환불 재계산·이월 같은 금액 코드는 커버리지로 보호해야 합니다. 같은 이유로 NFR7.41의 "실패한 묶음이 계속 실패하는 경우" 알림은 ERROR 로그뿐입니다(사이드 프로젝트 범위에서는 허용). | 80% 하한을 신뢰성 또는 관찰성 요구로 한 줄 추가합니다. 반복 실패 알림은 현행 유지로 기록합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| traceability.json 대조(NFR1~NFR8 → 파생 ID) | 8건 모두 OK, 파생 ID 26개가 각 표에 존재 | 상위 NFR은 전부 파생 ID와 검증 방법으로 이어집니다. NFR8은 기준선 회귀만 있고 상위 NFR8의 "흐름별 정상 1·오류 2건" 시험은 U10이 기존 코드를 바꾸지 않아 해당 없음으로 봅니다. |
| 기존 코드 점검(`settlement-service/src/settlement/db.py`) | `settlement_lock`은 `FOR UPDATE` 행 잠금, 잠금 행은 Alembic으로만 추가 | 위 Major(NFR3.10)의 근거입니다. |

### Summary

목표 수치(10분, 1분, 1초, 5초)와 검증 방법이 대체로 정량적이고 시험 가능하며, 인증(401/403/404, FR11.3), 이력 수행자, 정수 연산, 삭제 금지, 이월·부분 환불 재계산의 멱등 요구가 FD·계약과 모순 없이 이어집니다. 기술 스택 선택도 대안과 근거가 있습니다. 돈의 정합성에 닿는 유일한 구멍은 NFR3.10의 이름 잠금 수명(묶음 커밋마다 잠금이 풀릴 수 있음)과 다중 인스턴스 검증 부재이며, 설계 단계에서 한 줄로 고정하면 됩니다. Critical은 없고 Major 1건, 나머지는 Minor라 READY로 판단합니다.
