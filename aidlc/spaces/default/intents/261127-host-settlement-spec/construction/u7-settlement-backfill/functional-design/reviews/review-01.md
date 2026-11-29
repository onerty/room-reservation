## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/functional-spec.md > 6절 "알려진 한계", 5절 운영 절차 | 한계를 "취소가 저장되지 않았을 수 있습니다"로 적었는데, 실제로는 가능성이 아니라 확정입니다. U5 이전 `PaymentService.cancelPayment`(fbc36d9의 부모 커밋)는 `@Transactional`도 `save`도 없어 결제·예약·재고 변경이 DB에 남을 경로가 없습니다. 따라서 U5 이전 고객 취소는 전부 유실되어 RESERVED·COMPLETED로 남고, 이 작업은 그 예약을 CONFIRMED로 보내 호스트에게 정산합니다. 금전 영향은 호스트 과다 지급입니다. 또 4절의 "CANCELED·환불 기록 없음 → CANCEL_UNCERTAIN" 행은 U5 이전 취소 경로로는 생기지 않는 행이라, 이 사유가 옛 취소를 걸러 준다는 인상을 줍니다. 5절 운영 절차에는 "시스템 밖 기록 확인" 단계, 담당, 통과 기준, 확인 대상 목록이 없습니다. | 한계를 확정 사실로 고쳐 쓰고 근거(옛 취소 코드의 저장 경로 부재, 갭 B1)와 금전 영향(취소된 예약의 호스트 과다 지급)을 적습니다. 5절에 실행 전 필수 단계를 추가합니다(고객 문의 등으로 취소 의사가 있었던 예약을 사람이 확인하고, 있으면 실행 전에 예약·결제 상태를 바로잡거나 실행 뒤 귀속 확인에서 제외 처리). 요약 로그가 CONFIRMED 예약 ID 목록(또는 조회 질의)을 낼 수 있게 하고, 4절 CANCEL_UNCERTAIN 행의 설명을 "옛 취소는 이 사유로 잡히지 않음"으로 정정합니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/functional-spec.md > 6절 "T 전 환불의 PaymentRefunded가 초기 반영보다 먼저 들어옴" | 이 경우를 예외 상황처럼 적었지만 항상 일어납니다. U5 배포 뒤 T 전에 취소된 이전 결제는 환불 사건의 순번이 초기 반영 사건(T 이후 기록)보다 늘 앞섭니다. 그래서 U9에서 항상 HELD 뒤 REFUND_BEFORE_OPERATION_START 충돌(BACKFILL 거래)이 되어 대사의 미처리에 남습니다. 5절 4번의 검증 기준에는 이 건수가 없어 사람이 정상 잔여물과 실제 오류를 구분할 수 없고, 잘못 "재처리"하면 환불이 이중 반영될 수 있습니다(누적 환불 초과 검사가 막기는 합니다). | 5절 4번에 "T 전 환불 충돌 N건은 예상된 잔여물이며 반영 제외로 닫는다"를 넣고, 요약 로그에 `canceled=true` 건수를 남겨 충돌 건수와 대조할 수 있게 합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/rules.md > BR1.1, BR6.2 | 배치의 T와 정산 서비스의 `SETTLEMENT_OPERATION_STARTED_AT`이 같은지는 사람이 눈으로만 확인합니다. 배치 T가 더 이르면 두 T 사이의 환불은 합산에도 없고 U9에서는 충돌이 되어 반영되지 않아 과다 지급이 됩니다. 배치 T가 더 늦으면 같은 환불이 합산에도 들어가고 U9 환불로도 들어옵니다(전액 환불이라 초과 검사에 걸려 충돌로 드러남). 둘 다 사후에 충돌로만 드러납니다. | 요약 로그에 사용한 T(UTC)와 운영 시작 월을 반드시 남기고, 5절 1번에서 실행 직후 같은 값인지 대조하는 항목으로 명시합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 1.1절 대사, 1.2절, 1.3절 (참조: rules.md BR6.1, BR6.2, BR2.2) | 승인된 계약과 이 명세가 어긋난 채 남습니다. 1.3절은 "T 전 환불은 모두 충돌"로, 1.2절은 "U7은 현재 숙소 호스트를 추정해 채우지 않는다"로 적혀 있는데, 이 명세는 EVENT 거래의 T 전 환불을 정상 반영하고(BR6.2) 연결로 복원한 호스트를 CONFIRMED로 보냅니다(Q1 A). 계약 갱신은 "Main에 요청합니다"로만 적혀 있고, U9의 BR5.3·BR9.1 규칙 문서와 이미 합쳐진 U9 시험의 수정 범위도 명시되어 있지 않습니다. 사람 결정 자체는 다시 따지지 않습니다. | 고쳐야 할 계약·U9 문서 위치(1.1 대사 표, 1.2, 1.3, U9 BR5.3·BR9.1)와 U9 시험 중 바꿀 항목을 명세 7절 1번에 목록으로 적고, 계약 반영 요청을 완료 조건에 넣습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/functional-spec.md > 2.1절 3번, rules.md BR1.3·BR5.2 | "결제 완료 사건이 있는 예약"을 페이지 조회가 읽는지 건별 확인에서만 세는지 Code Generation으로 미뤘습니다. 읽음 = … + 결제 사건 있음 + … 항등식은 조회 방식에 따라 성립하지 않습니다. BR1.2의 아웃박스 조건에는 집계 유형과 사건 유형이 적혀 있지 않아 BR6.1(`PAYMENT`, 결제 ID, `PAYMENT_COMPLETED`)과 같은 조건인지 읽는 사람이 확인해야 합니다. | 하나를 정합니다(권장: 페이지 조회에서 제외하고 별도 건수 질의로 셈). BR1.2의 아웃박스 조건을 BR6.1과 같은 문구로 맞추고 두 질의가 같은 술어를 쓰는지 시험 항목에 넣습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/rules.md > BR5.1 | 건별 실패가 아웃박스 INSERT 뒤에 일어나 롤백되면 AUTO_INCREMENT 순번이 비어 U9에 PENDING 빈틈이 생깁니다. 10분 뒤 EXPIRED 빈틈이 되어 관리자의 롤백 확인이 필요합니다(계약 1.1절). 명세에는 이 경로와 대처가 없습니다. | BR5.1에 "순번 빈틈이 생길 수 있고, 재실행 뒤 대사의 빈틈 수를 확인한다"를 적고 실패 주입 시험 항목(7절 3번)에서 빈틈 발생을 기대값으로 둡니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 검증 도구 | 이 단계에 지정된 도구가 없어 실행하지 않음 | 계약과 U9 소스(handlers.py, reconciliation.py, source.py, events.py, admin.py)와 U5 PaymentService, U2 outbox V3 SQL을 직접 대조했습니다. 빌드와 DB는 건드리지 않았습니다. |

**대조 결과 요약**

- 경계 T: BR3.5(`canceledAt < T` 합산)와 U9 `event.canceledAt < started` 충돌 검사가 같은 경계입니다. T와 같은 시각은 합산에서 빠지고 U9 환불로 들어옵니다.
- 이전 결제(결제 사건 없음)의 T 전 환불: 합산에 들어가고 환불 사건은 BACKFILL 거래에서 충돌합니다. 금액은 이중 반영되지 않습니다.
- 사건 있는 결제(EVENT)의 T 전 환불: BR6.2 변경으로 정상 반영합니다. 대사에서는 환불 사건의 occurredAt이 T 이전이라 원천·정산 양쪽에서 모두 빠져 일치합니다. 결제 건수도 같습니다.
- BR6.1의 `source_backfill_targets` 변경은 대사의 정산 쪽(BACKFILL 거래 + 귀속 확인 건)과 짝이 맞습니다.
- HELD 환불: 결제가 없는 동안 HELD, 거래가 생기면 재처리, T 전 환불이면 충돌입니다. ADMIN 거래도 BACKFILL과 같이 충돌이며, 관리자가 입력한 환불액이 기준입니다.
- 필드 null 처리: U9 `SettlementBackfilled`의 `Amount`(0 이상, int 범위)와 BR3.4·BR4.2의 null 규칙이 맞습니다. CONFIRMED에서 U9가 요구하는 값(paymentId, amount, paidAt, 숙소·호스트)은 모두 채워집니다. U9는 `canceled`를 쓰지 않아 금액에는 `backfilledRefundAmount`만 영향을 줍니다.
- 멱등·동시성: 예약 행 배타 잠금 안에서 사건 유무 확인 후 기록하고, U5와 첫 잠금이 같습니다. 두 번째 방어선은 U9의 `BackfillMarker` 지문입니다. `idx_settlement_event_aggregate`가 있어 사건 존재 확인 질의는 색인을 탑니다.
- 실행 중 고객 취소: 취소 시각이 T 이후라 어느 순서든 사건 값이 같다는 설명이 맞습니다.

### Summary

금전 경계(T 전후 환불, 결제 사건 있는 결제, HELD, ADMIN 거래)와 멱등·null 규칙은 U9 코드와 모순 없이 구현할 수 있고 Critical은 없습니다. 가장 큰 문제는 U5 이전 취소가 전부 유실된다는 사실을 "있을 수 있다"로 낮춰 쓰고 운영 절차에 확인 단계가 없다는 점이어서, 이를 고친 뒤 구현에 들어가는 것을 권합니다(Major 1건, 이 한 건은 READY를 막지 않습니다).
