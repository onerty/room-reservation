## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29T00:00:00Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/reliability-requirements.md > 요구사항 표 전체 (NFR7.19~NFR7.22, NFR8.6) | 교착(MySQL 1213)에서 진 요청이 409 l0001로 끝나고 롤백된다는 정책(BR5.1 근거, BR5.4)을 확인하는 요구사항이 없습니다. NFR8.4는 대기 초과(1205)만 검증합니다. 기존 만료 배치와 결제 취소는 잠금 순서가 보장되지 않아 이 교착이 실제로 생길 수 있는 경로인데, 500이 되거나 부분 저장이 남아도 지금 요구사항으로는 잡히지 않습니다. | 교착 패자도 409 l0001, 예약·재고·객실·사건 0건 변경임을 검증하는 요구사항을 추가하세요. 예를 들어 두 트랜잭션이 재고 행을 반대 순서로 잡게 하는 통합 테스트로 확인합니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/performance-requirements.md > NFR8.4, scalability-requirements.md > NFR7.18 | `innodb_lock_wait_timeout=3`은 잠금 한 번(행 하나)당 한도입니다. 숙박일마다 행을 차례로 잠그므로 N박이면 최악 대기가 약 3초×N입니다. 4박 이상이면 "모든 응답 10초 안" 기준을 넘을 수 있습니다. 한도가 요청 전체인지 행마다인지도 적혀 있지 않습니다. | 대기 한도가 행마다임을 명시하고, 10초 기준을 "2박 기준"으로 한정하거나 최대 숙박 일수에 맞게 기준을 고치세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/tech-stack-decisions.md > 잠금 대기 한도 | 세션 변수를 거는 위치를 NFR Design으로 미뤘습니다. 커넥션 풀의 연결에 값이 남아 기존 다른 흐름(만료·취소 등)의 대기 시간까지 바뀔 수 있다는 제약이 요구사항으로 적혀 있지 않습니다. | NFR Design이 지켜야 할 제약을 한 줄로 적으세요. 예를 들어 "예약 생성 트랜잭션에만 적용하고 연결을 풀에 돌려줄 때 원래 값으로 되돌린다". | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/security-requirements.md > NFR7.14 | 오류 코드 r0001과 r0002는 `ErrorType`에서 두 종류씩 쓰이고 있습니다. ROOM_TYPE_NOT_FOUND와 RESERVATION_NOT_FOUND가 둘 다 r0001이고, ROOM_STOCK_NOT_FOUND와 RESERVATION_ALREADY_PAID가 둘 다 r0002입니다. 코드만 비교하는 테스트로는 구분되지 않습니다. 또 r0006은 아직 `ErrorType`에 없는 새 코드라는 점이 적혀 있지 않습니다. | 검증 방법에 "코드와 상태 코드, 메시지(또는 ErrorType 항목)를 함께 확인한다"를 추가하고, r0006은 새로 추가하는 항목이라고 명시하세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/performance-requirements.md > NFR8.3 | 1초 목표의 검증이 "응답 시간을 측정해 출력"뿐입니다. 표본 수와 통과 판정(10초 이내만 실패 조건)이 불분명해 측정 1회로는 지켜지는지 알 수 없습니다. 이 프로젝트의 U3·U8 방식과 같아 큰 문제는 아닙니다. | 표본 수(예: 10회)와 판정 기준(중앙값 등)을 한 줄로 정하세요. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/security-requirements.md > NFR7.11 | 잠금 없이 읽고 저장하는 기존 취소 코드가 섞이면 재고가 오래된 값으로 덮어써져 실제보다 늘어날 수 있습니다. 이 요구사항은 음수와 이중 배정만 보장하므로, 이 한계를 이 요구사항이 다루지 않는다는 점이 적혀 있지 않습니다. | "재고 증가 방향 오차는 U5·U6 전환 전까지의 알려진 한계"라고 명시하세요. | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-requirements/traceability.json | NFR7.10~7.24는 inception의 NFR7(원천 데이터 연동 일관성)과 의미가 다른 요구사항에 같은 번호를 씁니다. 추적 파일에도 없습니다. 이후 단위(U5 등)가 같은 번호를 이어 쓰면 충돌하기 쉽습니다. | 의도된 번호 규칙이라면 `performance-requirements.md` 머리말처럼 한 줄 설명을 추가하세요. 센서는 통과하므로 필수는 아닙니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| sensors (traceability.json) | PASS (보고받음, 직접 재실행하지 않음) | NFR8 하나가 NFR8.3~8.7로 연결되어 있음 |
| 소스 대조 | `ErrorType`의 b0001, r0001, r0002, l0001 존재 확인. r0006 없음. 예약 생성의 `DistributedLockExecutor` 사용 확인 | r0006은 새 코드입니다. BR5.5와 NFR7.17은 실제 제거 대상과 일치합니다. |

### Summary

보안·성능·확장성 요구사항은 데이터 무결성(귀속 위조 방지, 재고 0 미만과 이중 배정 방지), 개인정보 최소화, 보안 파일 미변경을 기능 설계 및 계약 C2와 맞게 다루고, 대부분 측정과 테스트가 가능합니다. 교착 경로 검증 하나가 빠져 있어 Major 1건이고, 나머지는 Minor라서 READY입니다.
