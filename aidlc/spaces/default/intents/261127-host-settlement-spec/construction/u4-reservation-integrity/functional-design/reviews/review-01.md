## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/rules.md > BR5.1 rationale, BR5.4; functional-spec.md > 2.1 step 4, 7 | "교착이 생기지 않습니다"는 U4 전이 기능과 예약 생성처럼 날짜 오름차순으로 잠그는 쪽에만 성립합니다. U6 전까지 도는 기존 만료 배치(`ReservationExpireJobConfig`)는 chunk 100건을 한 트랜잭션에서 처리하고, 예약별 재고 행을 날짜 순서 보장 없이 flush 시점에 갱신합니다. 기존 `PaymentService.cancelPayment`도 같은 방식입니다. 이 쓰기들이 재고·객실 행 잠금을 예약 생성과 반대 순서로 잡으면 InnoDB 교착이 생길 수 있습니다. 교착 피해자는 BR5.4가 다루는 잠금 대기 초과와 다른 예외(교착 패자)로 올라와 409 l0001로 매핑되는지 불명확해 500이 될 수 있습니다. 7절은 음수 재고·이중 배정만 보장한다고 쓰지만, 교착 가능성은 다루지 않습니다. | 기존 취소·만료 코드와 예약 생성 사이의 잠금 순서를 분석해 기록하세요. 교착 가능성이 남는다면 교착 패자와 잠금 대기 초과를 모두 409 l0001로 응답한다고 BR5.4에 명시하고, "교착 없음" 주장은 U4 전이 기능 사이로 한정하세요. 예약 생성과 기존 만료·취소를 겹쳐 돌리는 테스트를 계획에 넣으세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/rules.md > BR1.2; functional-spec.md > 1절, 6절 | BR1.2는 숙소나 호스트 없는 객실 유형의 예약 생성을 새로 거부합니다. V1 스키마에서 `accommodation.host_id`는 null 허용이라 현실적으로 일어날 수 있는 경로이고, 기존에는 성공하던 요청이 실패하게 되는 행동 변경입니다. 명세 변경과 새 비즈니스 정책은 사람에게 묻는다는 오케스트레이터 제약 대상일 수 있는데, 설계는 사람 확인 없이 확정했습니다. 응답 상태와 오류 코드도 "4xx(충돌)... Code Generation에서 정함"으로 비어 있어 테스트로 검증할 수 없습니다. 호스트 없이 예약을 받고 hostId를 비워 두는 대안은 기록되지 않았습니다. | 거부 대신 hostId 없이 예약을 허용하는 대안과 비교해 근거를 남기고, 사람의 확인을 받으세요. 확정되면 응답 상태와 오류 코드를 이 단계에서 정하고 테스트 가능한 형태로 적으세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/functional-spec.md > 7절 세 번째 항목 | 기존 취소·만료 코드는 재고를 읽은 값에 +1 해서 저장하므로(락 없음), 예약 생성의 조건부 차감과 겹치면 갱신이 유실되어 재고 값이 실제 객실 수와 어긋날 수 있습니다. 7절의 "음수 재고나 이중 배정은 생기지 않습니다"는 맞지만, 재고 값 어긋남은 적혀 있지 않습니다. 또 U5·U6 전환 전까지 기존 경로로 CANCELED가 된 예약은 취소 유형과 상태 변경 사건이 없습니다. | 7절에 두 가지 한계를 명시하고, 어긋남이 U5·U6 전환으로 해소됨을 적으세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/rules.md > BR5.4 | MySQL(InnoDB)은 쿼리별 잠금 대기 시간 제한을 JPA 힌트로 지원하지 않습니다. "정해진 시간"과 409 매핑이 어떤 설정(세션 `innodb_lock_wait_timeout` 등)과 예외 변환으로 이뤄지는지 정해져 있지 않습니다. 값은 NFR 단계로 미뤘지만 메커니즘의 실현 가능성은 이 단계의 판단입니다. | 대기 제한을 거는 방법과 변환할 예외 종류를 한 줄로 적고, 값만 NFR 단계로 넘기세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/functional-spec.md > 5절 | RS2·RS3은 통과하는 특성 테스트로 고정하지 않고 고친 뒤 기대만 먼저 실패시키는 방식입니다. 이는 baseline 문서 6절의 "현재 동작을 고정한 뒤 교체" 방식과 다르고, 경합 테스트는 실행마다 결과가 흔들립니다. 동시성 재현 방법(스레드 수, 래치 등)과 실패 기록이 NFR8 근거로 충분한지가 불명확합니다. 숙소 객실 유형이 같은 날짜 재고 행이 없는 오류 사례도 고정 대상에 없습니다. | 결정적으로 재현하는 방식(래치로 동시 시작 등)과 반복 횟수를 적고, baseline 6절과 다른 방식을 택한 이유를 명시하세요. 오류·경합 두 건 이상의 NFR8 기준 충족을 표로 대응시키세요. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/functional-design/entities.md > Reservation attributes | `reservation.guest_count`(NOT NULL)가 속성 목록에 없고, `created_at`·`updated_at`도 없습니다. 엔티티는 Flyway 스키마와 정확히 같아야 하므로 누락은 구현자가 추측하게 합니다(예약 생성 흐름도 guestCount를 저장합니다). 또 상태 전이 기능을 어느 모듈(yeogi-common 또는 customer)에 둘지 정해져 있지 않아, 배치(U6)가 쓸 수 있는 위치인지 불명확합니다. | 누락한 기존 열을 기존 표시로 추가하고, 전이 기능이 customer와 batch 양쪽에서 쓸 수 있는 위치(공통 모듈)에 있어야 함을 한 줄로 적으세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| traceability sensor | PASS (브리프 기준, 재실행하지 않음) | 추적성 문제 없음 |
| 마이그레이션·코드 대조 | V1 스키마와 `ReservationService`, `PaymentService`, `ReservationExpireJobConfig`, `DistributedLockExecutor`를 읽어 대조 | 위 Major 두 건과 Minor 근거 |

### Summary

잠금 방식(재고 행 날짜 순 배타 잠금, 조건부 갱신, Redis 제거)은 RS2·RS3 원인을 바로잡고 C2 사건 계약과도 맞습니다. 다만 기존 취소·만료 쓰기와의 교착·오류 매핑 분석이 비어 있고, BR1.2 거부는 사람 확인과 응답 정의 없이 확정된 새 정책입니다. Major가 2건이라 READY이며, 두 건은 Code Generation 전에 반영하길 권합니다.
