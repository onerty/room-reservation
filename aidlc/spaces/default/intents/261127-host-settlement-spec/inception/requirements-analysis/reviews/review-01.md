## Review

**Verdict:** READY
**Reviewer:** aidlc-product-lead-agent
**Date:** 2026-11-27T12:02:30Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/requirements-analysis/requirements.md > FR18.2, FR19.1, FR21.1 | 확정 후 조정의 분기 기준이 "지급 완료 전/후"뿐입니다. 합계가 음수라 "회수 대기/회수 완료" 상태인 정산서에 추가 취소나 이의 승인이 생기면 어디에 반영할지 정해져 있지 않습니다. 이의 제기 후 승인 전에 지급 완료가 기록되는 경합도 정해져 있지 않습니다. 이의 제기 가능 여부(FR21.1)도 회수 상태에서는 불명확합니다. | 회수 대기·회수 완료 상태의 조정 반영 규칙(해당 정산서에 추가할지, 다음 정산서로 넘길지)을 정합니다. 이의 승인 시점에 이미 지급 완료인 경우의 처리(다음 정산서로 이월하거나 승인 거부)를 Given/When/Then으로 추가합니다. 이번 단계에서 정하기 어려우면 열린 질문에 올려 둡니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/requirements-analysis/requirements.md > FR14.5, FR16.4, NFR7 | 누락 없음(FR14.5)을 요구하지만, 연동 지연으로 정산서 확정 뒤에야 도착하거나 발견된 대상 예약을 처리하는 경로가 없습니다. NFR7의 미반영 거래 감지는 초안 생성 시점에만 적용됩니다. 확정된 정산 항목은 변경할 수 없고(FR17.2), 초안 재생성도 확정 전까지만 가능합니다. 같은 문제로 확정 뒤에 결제 완료 시각이나 체크아웃 월이 달라지는 경우도 정해져 있지 않습니다. | 확정 이후 늦게 발견된 정산 대상 예약을 조정 항목(또는 다음 정산서의 추가 항목)으로 반영하는 규칙을 FR로 추가합니다. 확정 시점에 미반영 거래가 있으면 확정을 막는지, 경고만 하는지도 명시합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/requirements-analysis/requirements.md > FR18.3, FR2.2 | 확정 후 조정 금액이 "해당 예약의 지급액만큼"으로 정의돼 있어 전액 환불만 다룹니다. FR2.2와 FR15.2는 부분 환불로 확장할 수 있다고 하지만, 부분 환불 시 조정 금액(환불분의 수수료 환급 포함) 공식이 없습니다. | 조정 금액을 원 지급액과 환불 반영 후 지급액의 차이로 일반화해 적습니다. 또는 부분 환불은 현재 전액 환불 정책에서 발생하지 않으므로 이번 범위에서 정의하지 않는다고 명시합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/requirements-analysis/requirements.md > FR17.1, FR17.4 | 확정 기한(지급 예정일 10일 전)이 정해져 있지만, 기한 안에 확정하지 못했을 때의 동작(지연 표시, 지급 예정일 순연, 알림)이 없습니다. 이 기한은 테스트로 검증할 수 없습니다. | 기한 초과 시 시스템이 하는 일(예: 확정 지연 표시와 지급 예정일 유지)을 한 줄로 정하거나, 관리자 업무 규칙이고 시스템은 강제하지 않는다고 명시합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/requirements-analysis/requirements.md > FR3.2, FR14.2, FR7.1 | 체크아웃 이후에도 고객이 취소할 수 있는지 정해져 있지 않습니다. 현행 코드는 언제든 취소할 수 있고, 그러면 숙박 완료 후 환불로 확정 정산마다 조정 항목이 반복해서 생깁니다. Q12는 정책 신설을 범위 밖으로 두었으므로 현행 유지는 일관되지만, 이 가정이 문서에 없습니다. | 가정 표에 "체크아웃 후에도 현행처럼 취소가 가능하며, 확정 후 취소는 FR18로 처리한다"를 추가합니다. | New |

### Summary

선행 보완(FR1~FR11)부터 정산(FR12~FR22), NFR까지 출처와 Given/When/Then, 계산 예시(합계까지 검산됨)가 갖춰져 있고, `traceability.json`의 ID는 `requirements.md`와 정확히 일치합니다. 개발에 착수할 수 있는 수준이라 READY입니다. 승인 전에 두 가지를 확인하는 것이 좋습니다. 하나는 회수 상태와 이의 승인 경합 때의 조정 반영 규칙이고, 다른 하나는 확정 후 늦게 발견된 대상 예약의 처리 경로입니다. 둘 다 금전 정합성에 직접 닿는 부분입니다.
