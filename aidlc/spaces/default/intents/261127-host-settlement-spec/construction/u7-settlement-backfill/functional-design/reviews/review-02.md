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
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/functional-spec.md > 6절 "실행 중 고객 취소" | 취소 시각이 T 이후라는 근거("T는 실행 시각보다 미래일 수 없다")는 취소 시각을 찍는 고객 앱과 배치 앱의 시계가 같고, 취소 트랜잭션이 T 직전에 시작해 T 직후에 커밋되지 않는다는 가정에 기댑니다. BR1.1은 T가 실행 시각과 같아도 허용하고, 절차 3은 "T가 지난 뒤"라고만 적어 여유 시간이 없습니다. 이 틈에서는 T 전 환불이 초기 반영 뒤에 커밋될 수 있고, 그러면 BACKFILL 거래에 대한 T 전 환불이 충돌로 격리됩니다. | 5절 절차 3에 "T가 지나고 진행 중인 결제·취소가 모두 끝난 뒤(예: 수 분 뒤) 실행"을 적고, 6절 근거에 앱 사이 시계 오차를 한계로 한 줄 추가하세요. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 1.3절 "중복 차감 방지 기준" (U7 rules.md BR6.2 rationale) | BR6.2는 T 전 환불 충돌 검사를 BACKFILL·ADMIN 원천 거래로 좁히는데, 계약 1.3절은 아직 모든 원천 거래에 적용되는 문구입니다. rationale은 "Main에 요청"이라고만 적었고 추적할 항목이 없습니다. | 계약 문구 갱신을 받을 담당과 시점(U7 Code Generation 전)을 github-tracking.md나 이 단위 기록에 한 줄로 남기세요. | New |
| R-09 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/functional-spec.md > 5절 관리자 지정 표와 3절 상태도 | 상태도에는 "관리자 제외"가 있으나 5절 표에 없습니다. 제외하면 이후 PaymentRefunded가 REFUND_WITHOUT_PAYMENT 충돌이 되고(U9 `_payment_certainly_absent`), OPEN으로 두면 T 이후 취소의 PaymentRefunded는 지정 전까지 HELD로 대사의 미처리(held)에 남습니다. 둘 다 5절에 안내가 없습니다. | 5절 표에 "제외" 행(정산에서 빠지고 이후 환불은 충돌로 격리됨)을 추가하고, OPEN 건의 보류 환불이 대사 미처리 수에 보인다는 점을 4번 확인 절차에 적으세요. | New |
| R-10 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/rules.md > BR3.3 (1)과 BR3.5 | BR3.3 (1)의 "환불 기록이 없음"과 4절 표의 "환불 기록이 모두 T 이후 → CONFIRMED"가 같은 상황을 다르게 읽을 여지가 있습니다. 문자 그대로는 T 이후 기록만 있는 건도 기록이 있으므로 (1)에 해당하지 않아 표와 맞지만, 구현자가 BR3.5의 T 전 합과 섞어 "T 전 환불 기록이 없음"으로 읽을 수 있습니다. | BR3.3 (1)을 "결제가 CANCELED인데 환불 기록이 전혀 없음(T 이후 기록만 있는 건은 해당하지 않음)"으로 고치세요. | New |
| R-11 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/functional-design/traceability.json > coverage·reverse | 이번 수정으로 핵심이 된 BR3.3(Q3 A)이 reverse에서 FR23.3 N/A로만 연결되고, FR23.2의 coverage target에도 BR3.x가 없습니다. Q3 A는 COMPLETED 건을 자동 반영하지 않으므로 FR23.2의 "복원해 원천 거래로 반영"이 관리자 지정에 기대게 된 변경인데 추적 기록에는 드러나지 않습니다. | coverage의 FR23.2 target에 BR3.3을 더하거나, Q3 A로 FR23.2의 자동 반영 범위가 줄었다는 비고를 추가하세요. | New |

> R-01 Not re-checked this round

> R-02 Not re-checked this round

> R-03 Not re-checked this round

> R-04 Not re-checked this round

> R-05 Not re-checked this round

> R-06 Not re-checked this round

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 문서 3건의 `CONFIRMED` 잔존 검색(수동 확인) | 통과 | functional-spec 1·3·4·5·6·7·8절, entities.md, rules.md 모두 COMPLETED는 NEEDS_REVIEW(CANCEL_UNCERTAIN)로 일관됩니다. "COMPLETED가 CONFIRMED가 되는 경우 0건"이 7절 시험에도 들어 있습니다. |
| U9 코드 대조 `handlers.py`, `admin.py`, `reconciliation.py`, `source.py`, `events.py`, `statement/calculation.py`, V3 인덱스(읽기 전용) | 통과 | 아래 요약 참조. 검증 명령(빌드·시험)은 지시에 따라 실행하지 않았습니다. |

**코드 대조 결과**

- 보류 환불의 재처리: `resolve_attribution`이 ADMIN 거래를 만든 뒤 `_after`로 `retry_held_for`를 호출하므로 T 이후 PaymentRefunded는 지정 직후 반영됩니다. 귀속 확인 건의 BackfillMarker가 has_payment=true여서 REFUND_WITHOUT_PAYMENT가 아니라 HELD(PAYMENT_NOT_INGESTED)가 됩니다. 5절 표 3행과 일치합니다.
- REFUND_EXCEEDS_PAYMENT: `refunded_total`이 backfilled_refund_amount를 더하므로 전액 환불로 지정한 뒤 전액 환불 사건이 오면 충돌입니다. 5절 표 3행과 일치합니다.
- 전액 환불의 지급 0원: `payout`은 결제 − 환불 − 수수료이고 수수료는 순결제에 비례하므로 0입니다.
- 대사 등식(BR6.1): 정산 쪽은 BACKFILL 거래 수와 귀속 확인 건 총수(`reviews_total`)의 합입니다. 관리자 지정·제외된 건도 확인 건 수에 남고 ADMIN 거래는 BACKFILL 수에 안 들어가므로 이중 계산이 없습니다. 원천 쪽 조건(`paid_at < T`, `check_out >= 운영 시작 월 1일`)은 BR1.2와 같고, 결제 완료 사건 제외만 BR6.1이 더합니다. `settlement_event`의 (aggregate_type, aggregate_id) 인덱스가 있어 NOT EXISTS 비용은 문제 없습니다. 수수료율 없음 충돌(NO_COMMISSION_RATE)이 남으면 등식이 깨지는 것은 5절 절차 2에 적혀 있습니다.
- null 규칙: `SettlementBackfilled` 모델은 amount·paidAt·canceled·backfilledRefundAmount·hostId·accommodationId를 모두 nullable로 받고, NEEDS_REVIEW 경로는 null을 검증하지 않습니다. AMOUNT_MISMATCH에서 금액을 null로 두는 BR4.2는 Amount ≥ 0 검증에 걸리지 않게 하므로 맞습니다. CONFIRMED는 결제 값과 귀속이 모두 있어야 하며 BR3.1·BR4.2가 이를 보장합니다.
- 실행 중 취소 경합: 예약 행 잠금 순서에 따라 두 경우 모두 지급 0원으로 수렴합니다. 취소가 먼저이면 PaymentRefunded가 HELD였다가 BACKFILL 거래 생성 뒤 반영됩니다(T 이후라 BR6.2 충돌 없음). 초기 반영이 먼저이면 NEEDS_REVIEW 뒤 관리자 지정으로 같은 결과가 됩니다.
- 알려진 운영 부담(결함 아님): U5 배포 뒤 T 전에 취소된 결제 완료 사건 없는 건은 보류된 T 전 PaymentRefunded가 BACKFILL 거래 생성 뒤 충돌이 되어 관리자가 제외로 닫아야 하며, 6절이 이를 이미 적고 있습니다.

### Summary

Q3 A 수정 뒤 세 문서는 서로 모순이 없고(COMPLETED는 어디에서도 CONFIRMED가 아님), 5절 귀속 표·대사 등식·null 규칙·취소 경합이 U9 코드와 일치합니다. Critical·Major는 없고 구현자가 추측하지 않아도 되는 수준이며, 위 Minor 5건은 문구와 운영 절차 보완입니다.
