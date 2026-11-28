## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-requirements/reliability-requirements.md > NFR7.66 | (F-1) 검증 방법이 "끝단 간 검증 확장" 한 줄뿐이고 통과 조건이 없습니다. 지금 `scripts/e2e/run-e2e.sh`는 마이그레이션과 고객 API로 예약을 만들 뿐 배치 앱(yeogi-batch)을 띄우지 않고, `test_skeleton.py`에도 만료 시나리오가 없습니다(`EXPIRED`는 순번 빈틈 얘기뿐). 그래서 어떤 입력으로 어떤 결과를 확인하는지 정해져 있지 않으면 구현자가 임의로 정하거나 건너뛸 수 있습니다. 이 요구사항은 FR14.4(만료는 정산에서 제외)와 계약 C2를 끝단에서 이어 주는 유일한 항목이라 가볍게 넘길 수 없습니다. | 통과 조건을 적습니다. 예: 만료 배치를 한 번 실행한 뒤 (1) 정산 서비스에 만료 기록이 1건 생기고, (2) 원천 거래(source transaction)는 0건이며, (3) 정산 대상 선정 결과에 그 예약이 없다. 배치 앱 기동을 `run-e2e.sh`가 맡을지, 배치 통합 테스트가 아웃박스 행을 만들고 Python 쪽이 그 행을 받는 두 단계로 나눌지 정합니다(`scripts/verify.sh`의 단계 추가 방식은 project.md 규칙을 따름). | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-requirements/performance-requirements.md > NFR8.17, scalability-requirements.md > NFR3.21 | (F-2) NFR8.17은 한 실행에서 1,000건 처리를 요구하는데, FD BR1.2의 "한 실행의 전체 처리 건수 상한"과 페이지 크기는 값이 Code Generation으로 미뤄져 있습니다. 상한이 1,000보다 작게 잡히면 NFR8.17의 "한 번의 실행에 끝난다"가 성립하지 않고, NFR3.21의 "페이지 크기를 작게 설정"도 설정 이름이 없어 시험을 쓸 수 없습니다. | 두 값을 설정 속성으로 두고 기본값 조건을 적습니다. 예: 전체 상한은 1,000건 이상, 페이지 크기는 시험에서 바꿀 수 있는 속성. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-requirements/observability-requirements.md > NFR7.71, reliability-requirements.md > NFR8.20 | (F-3) 건별 실패가 있었던 실행의 작업 종료 상태가 정해져 있지 않습니다. 실패 1건이면 FAILED로 두면 FR9.3의 "다른 건 처리를 되돌리지 않음"과 헷갈리고, COMPLETED로 두면 실행 기록만 봐서는 실패를 알기 어렵습니다. 또 NFR7.71의 "BATCH_STEP_EXECUTION 조회"가 어느 열(READ/WRITE/SKIP 수 또는 EXIT_MESSAGE)을 말하는지 없어 검증 쿼리를 쓸 수 없습니다. BA1은 `ReservationExpireJob=COMPLETED`를 요구하므로 정상 실행은 COMPLETED여야 합니다. | "건별 실패가 있어도 작업은 COMPLETED이고, 실패 수·ID는 단계 실행 기록의 지정 열에 남는다"처럼 한 줄로 정하고, 남기는 열(예: skip 수 = 건너뜀, EXIT_MESSAGE = 실패 ID 앞부분)을 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-requirements/reliability-requirements.md > NFR8.21, tech-stack-decisions.md > 주기 실행 | (F-4) 현재 `yeogi-batch`에는 `@EnableScheduling`도 `@Scheduled`도 없고, 기존 Runner는 실행마다 `time` 파라미터를 넣어 새 작업 실행을 만듭니다. 주기 실행에서도 같은 파라미터 방식을 유지해야 5분마다 새 실행이 만들어진다는 점, 그리고 5분 주기·초기 지연을 시험에서 짧게 바꿀 설정 속성이 필요하다는 점이 NFR에 없습니다. NFR8.21 시험이 "주기를 짧게 설정"한다고만 되어 있어 속성 이름이 정해지지 않았습니다. | tech-stack-decisions.md에 "주기는 설정 속성(기본 5분), 매 실행마다 고유한 작업 파라미터를 넣는다"를 한 줄 추가합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-requirements/tech-stack-decisions.md > 상태 전이·재고, 사건 / traceability.json | (F-5) `ReservationLifecycle`·`ReservationInventory`·`SettlementEventRecorder`는 `yeogi-common`에 있고 batch는 `yeogi-common`만 의존하므로 새 의존성 없이 가능합니다(확인함). 다만 NFR7.62·NFR7.63의 시험이 고객 앱 쪽 시험(`ReservationLifecycleIntegrationTest`)과 배치 쪽 시험 중 어디에서 도는지 적혀 있지 않고, traceability.json은 U5처럼 NFR8만 올렸습니다(U5와 같은 방식이라 일관됨). NFR7.67 "API 시험(고객 앱)"은 배치 모듈 시험이 아니라 고객 앱 모듈 시험이 필요합니다. | 시험이 속할 모듈(batch 통합 테스트, customer API 시험)을 검증 방법 칸에 한 단어씩 적습니다. 이 항목만으로는 막지 않습니다. | New |

### 확인한 사항

- ID 충돌 없음: U6은 NFR7.60~7.71, NFR8.17~8.21, NFR3.19~3.22, NFR5.6을 씁니다. U5 최대값(NFR7.59, NFR8.16, NFR3.18, NFR5.5) 바로 다음 번호이고, 같은 단계에 NFR3.19 등 중복이 없습니다. 스타일(근거 문서 머리말, 표 4열)도 U5와 같습니다.
- FD 일관성: BR1.1(5분, 기동 직후 1회) = NFR8.21, BR1.2 키셋·15분 경계·created_at NULL = NFR3.21·NFR7.65, BR2.1 건별 트랜잭션·3초 = NFR8.18·NFR7.63, BR2.3 = NFR7.68, BR2.4(Q1 A, 환불 기록 없음, 409 r0002) = NFR7.67, BR3.1 = NFR7.63, BR4.1 = NFR8.19, C2 필드 두 개 = NFR7.62(계약에 reservationId, cancelType만 있음, 확인함)로 맞습니다. Q1 A와 어긋나는 요구사항은 없습니다.
- 과도한 범위 없음: 새 의존성·스키마·권한이 없고 1,000건 시험 규모도 사이드 프로젝트에 맞습니다. 성능 60초는 건당 60ms로 여유가 있어 실현 가능합니다.
- 기준선 BA1(`run-batch.sh`)은 `ReservationExpireJob=COMPLETED`와 로그 `ReservationExpireJob]] completed`를 보므로, 기동 직후 첫 실행을 유지하는 NFR8.21·NFR8.20과 맞습니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (단계 정의에 검증 도구 없음) | 실행 안 함 | 파일 읽기와 ID 대조로만 확인했습니다. |

### Summary

NFR 7개 문서는 승인된 FD, ADR-010, 계약 C2와 일관되고 U5와 ID 충돌도 없으며 구현 가능한 수준입니다. 고칠 점은 끝단 간 항목 NFR7.66의 통과 조건(Major 1건)과 설정 속성·실행 기록 열을 정하는 Minor 4건이라 READY로 판정합니다. F-1은 Code Generation 전에 보완하길 권합니다.
