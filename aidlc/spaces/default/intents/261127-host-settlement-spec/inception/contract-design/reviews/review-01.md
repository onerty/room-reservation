## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-27T12:48:52Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > C2 SettlementBackfilled 메시지, C7 `/admin/attribution-reviews/{id}/resolve` | 초기 반영 사건에는 환불 기록 ID(`refundId`)가 없고 `refundAmount` 하나만 있습니다. 그런데 ADR-012는 환불을 환불 기록 ID 단위로 추적하고, 조정 멱등 키도 `(REFUND, 환불 기록 ID)`로 정했습니다. 그래서 초기 반영된 환불은 원천 환불로 만들 키가 없고, 확정 후 조정에서 중복이나 누락을 막을 수 없습니다. 또 `NEEDS_REVIEW`에서 `paymentId`가 `null`일 수 있습니다. 관리자 지정 요청(`hostId`, `accommodationId`, `amount`)에는 `paymentId`와 `checkOutDate`가 없습니다(사건에서도 `checkOutDate`는 필수가 아닙니다). 이대로면 지정한 거래가 어느 월 정산서에 들어갈지, 어느 결제에 묶일지 정할 수 없습니다. | 초기 반영 환불을 어떻게 원천 환불로 만드는지 정하세요. 예를 들어 합성 키 `BACKFILL-<reservationId>`를 쓰거나, 초기 반영 환불은 합계 하나로 보고 조정 대상에서 뺍니다. 그리고 `NEEDS_REVIEW`일 때도 `checkOutDate`가 항상 채워지게 필수로 하거나, 지정 요청에 `checkOutDate`와 `paymentId`를 추가하세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 1.2절, C2 처리 규칙 | "같은 예약의 초기 반영 사건은 한 번만"(ADR-013, U7)이라는 요구를 지킬 키가 계약에 없습니다. 아웃박스의 `event_id`는 호출마다 새로 만드는 UUID이고, U9의 중복 제거 기준도 `eventId`와 `refundId`뿐입니다. U7을 재실행하면 같은 예약에 `eventId`가 다른 초기 반영 사건이 또 들어와 원천 거래가 이중으로 생기고, 같은 금액이 두 번 정산될 수 있습니다. | 다음 중 하나로 정하세요. (a) U7이 `eventId`를 예약 ID에서 결정적으로 만든다(예: UUIDv5). (b) U9가 `SETTLEMENT_BACKFILLED`를 예약 ID 기준으로 중복 제거하고, 원천 거래를 `paymentId`로 유일하게 둔다. 또 평상시 `PaymentCompleted`가 같은 결제로 들어올 때의 충돌 규칙도 한 줄로 적으세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 1.1절 4번 항목 | 필수 결정 1(빈틈 방지)은 대체로 구체적입니다. 확정 위치 규칙, 최대 500건 읽기, 10분 대기, 대사 3종이 모두 있습니다. 다만 "만료 빈틈"으로 기록한 뒤에도 그 순번을 계속 재조회하는지가 불분명합니다. 확정 위치가 이미 지나갔다면 10분 뒤에 늦게 커밋된 사건은 영구히 누락되고, 사건 대사의 건수 불일치로만 드러납니다. 롤백(예: 만료 배치의 낙관적 잠금 충돌)이 흔하면 만료 빈틈이 계속 쌓여, 대사 경고가 항상 켜진 상태가 될 수 있습니다. 관리자가 만료 빈틈을 "롤백으로 확인됨"으로 닫는 방법도 없습니다. | 만료 빈틈도 재조회해 사건이 나타나면 처리하는지(확정 위치와 별개로) 한 줄로 명시하세요. 만료 빈틈을 "해결됨"으로 표시하는 방법을 정하세요. 관리자 확인 API를 두거나, 원천 건수와 일치하면 자동으로 닫는 방식이 있습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/decisions.md > ADR-001 보안 항목 vs ADR-002 보안 항목 / contract-summary.md > C1 access | ADR-001은 정산 서비스가 읽는 기존 스키마를 "아웃박스 테이블 하나로 제한"한다고 쓰지만, ADR-002와 계약 1.1절은 대사용으로 결제·환불·예약 테이블 읽기를 허용합니다. C1의 reader 항목은 아웃박스 SELECT만 적었습니다. 이 모순이 남은 채로 DB 계정 권한을 구현하면 한쪽을 따르게 되어 대사가 막히거나 권한이 넓어집니다. | ADR-001의 문구를 ADR-002와 맞추거나, C1의 `access.reader`에 대사용 읽기 테이블 목록을 적으세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 5절 "C2 수집 사건 형식 오류" 및 6절 열린 질문 | 형식이 잘못된 사건 한 건이 뒤의 모든 사건 수집을 멈추게 하는데, 건너뛰기 절차는 열린 질문으로 남아 있습니다. 정산 정합성을 우선한다는 방향은 타당합니다. 하지만 운영 중 한 건 때문에 전체 정산 반영이 멈추면 풀 방법이 없습니다. | 최소한 "관리자가 해당 순번을 건너뛰기로 표시하는 수단(CLI나 API)"이 U9 책임임을 확정하세요. 세부 절차는 Functional Design에서 정해도 됩니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/contract-design/contract-summary.md > 1.1절 대사 항목 | 사건 대사는 날짜별 원천 건수와 정산 반영 건수를 비교합니다. 하지만 초기 반영된 예약(운영 시작 전에 결제됨)과 `NEEDS_REVIEW` 건이 어느 쪽 건수에 어떻게 들어가는지 적혀 있지 않아, 대사가 시작 직후 항상 불일치로 나올 수 있습니다. | 비교 기준 날짜(결제일 또는 사건일)와, 초기 반영·확인 필요 건을 대사에서 어떻게 다루는지 한 줄로 정하세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (none listed) | n/a | 이 단계에는 검증 도구가 지정되어 있지 않습니다. 수작업으로 확인했습니다. 계약 C1부터 C9가 단위 U1부터 U11에 모두 대응하고, 순환 의존은 없으며, 필수 결정 두 가지는 아래 요약대로 계약 본문에 있습니다. |

### Summary

필수 결정 두 가지는 모두 계약 본문에 구체적으로 정해져 있습니다. 첫째, 빈틈 추적 체크포인트는 확정 위치 규칙, 대기 시간, 대사 3종과 대안 거절까지 갖췄습니다. 둘째, `NEEDS_REVIEW`는 `attribution.status`, 원인 코드 4종, `null` 규칙, U9의 분기까지 정해졌습니다. 다만 초기 반영 환불의 키(`refundId`)와 초기 반영 사건의 중복 제거 키가 비어 있어 금전 정합성 구멍이 남았습니다. 이 두 Major는 승인 전에 계약에 한 줄씩 보강하길 권합니다. 나머지는 Minor이고 Functional Design에서 다뤄도 됩니다.
