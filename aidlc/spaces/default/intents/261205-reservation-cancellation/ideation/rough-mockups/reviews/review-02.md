## Review

**Verdict:** READY
**Reviewer:** aidlc-product-lead-agent
**Date:** 2026-12-05T08:17:53Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/wireframes.md > 상호작용 목록 > I-2 셀프 취소 (고객) 및 I-1 | Q7에서 "고객이 확인한 예상 환불액을 취소 요청에 반드시 보낸다"로 정했습니다. 그러면 최소 동작 묶음인 IB-03(Must)이 사실상 IB-08 예상 환불액 미리보기(Should)에 기대게 됩니다. 그런데 의도 백로그는 IB-03의 선행 항목을 IB-01, IB-02로만 적고 IB-08을 Should로 둡니다. 백로그의 IB-08 완료 기준은 "미리보기 금액이 실제 취소 시 환불액과 같음"입니다. 반면 이 산출물은 "미리보기는 금액을 보장하지 않는다"고 합니다. 범위 문서와 백로그의 우선순위, 의존 관계, 완료 기준이 이 결정과 어긋난 채로 남아 있습니다. | 승인 전에 둘 중 하나를 정하고 기록하세요. (a) 고객이 금액을 알 수 있는 경로(미리보기 또는 같은 계산)가 IB-03 완료의 전제임을 명시하고, 백로그에서 IB-08의 우선순위·의존 관계를 조정하거나 변경 사항을 요구사항 분석으로 넘기는 항목으로 적습니다. (b) IB-08 완료 기준을 "금액 보장 없음, 확정 시점 재계산"과 맞게 고칩니다. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/wireframes.md > 응답 상태 정리, I-3 및 Assumptions & Open Questions | 호스트 대리 취소는 "언제든 취소"라고 하면서, 같은 문서에서 숙박 종료 시 거절 여부, 환불액 확인 여부, 호스트 취소 시 환불 정책을 모두 "미정"으로 둡니다. 표의 호스트 열 3곳이 "(미정)" 또는 "요구사항 분석에서 정함"입니다. 호스트가 취소를 요청했을 때 고객이 환불을 받는지, 얼마인지가 흐름도에 없습니다. 이 때문에 호스트 쪽 성공 응답(환불액)과 불일치 0건 지표를 흐름만으로는 확인할 수 없습니다. 미정으로 둔 것은 의도 정의서가 허용한 사항이지만, 그 결정이 필요하다는 사실이 상위 문서에서 하위 단계로 이어지는 형태가 약합니다. | 호스트 취소의 환불 규칙(전액 환불 등 가정이라도)을 `[assumption]`으로 명시하거나, 요구사항 분석 첫 질문으로 올릴 결정 목록(최소 상태 조건, 환불 정책, 금액 확인 여부)을 한곳에 모아 적으세요. | Resolved (reviewer) |
| R-03 | Minor | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/user-flow.md > 흐름 1(D 분기, 텍스트 대체 4번), 흐름 3 | "자동 만료가 먼저 처리하면 고객에게 '이미 취소됨'"을 [Q3] [Q6]을 근거로 사실처럼 적었습니다. Q3의 답은 같은 주체 반복과 다른 주체의 선취소만 다루며, 자동 만료는 언급하지 않습니다. wireframes.md는 이를 `[assumption]`으로 표시했지만 user-flow.md에는 그 표시가 없습니다. | user-flow.md의 해당 문장에도 `[assumption]` 표시를 붙이고 Assumptions & Open Questions에 같은 항목을 올리세요. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/wireframes.md > I-2, I-3 취소 불가 사유 구분 [Q4] | 사유를 구분해 알려주면 "본인 예약 아님"이 다른 사람의 예약 존재 여부를 드러냅니다. 호스트는 호스트 번호만으로 확인되는 구조(R-3 수용)라서 이 노출이 더 커질 수 있습니다. 사용자가 Q4에서 A를 고른 것이라 결정은 존중하지만, 이 절충이 기록돼 있지 않습니다. | 이 결정의 절충(정보 노출 위험, 수용 근거)을 한 줄로 적어 요구사항 분석에서 다시 볼 수 있게 하세요. | Resolved (reviewer) |
| R-05 | Minor | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/wireframes.md > I-1 예상 환불액 미리보기, I-5 | (1) 미리보기에서 "본인 예약이 아님", "이미 취소됨" 같은 거절 사유는 "취소 불가일 때 사유를 구분"이라는 한 줄뿐이고, 결제 대기 예약의 미리보기(환불 0)도 적혀 있지 않습니다. (2) I-5 고객 취소 내역이 환불액을 보여주는데, 범위 문서 IB-11의 고객 취소 내역은 "취소 시각·환불 상태"까지만 정의하고 있습니다. 환불액 추가가 의도된 것인지 불명확합니다. | 미리보기의 거절 사유와 결제 대기 예약 처리를 I-1에 한 줄씩 보태고, I-5의 환불액 표시가 범위 확장인지 확인해 백로그와 맞추세요. | Resolved (reviewer) |
| R-06 | Minor | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/user-flow.md > 성공 지표와의 연결, Assumptions & Open Questions | "금액 변경은 시스템 오류가 아니라 분모에서 제외된다"고 쓴 뒤, 같은 문서 끝에서는 분모에서 뺄지를 요구사항 분석에서 확정한다고 적어 서로 충돌합니다. 의도 정의서의 분모 제외 기준은 "정책상 취소 불가로 거절된 요청"뿐이며 금액 변경 응답은 거기에 명시되어 있지 않습니다. | "분모에서 제외된다"는 단정 문장을 가정으로 바꾸거나 삭제해, 확정되지 않은 사항으로만 남기세요. | Resolved (reviewer) |
| R-07 | Minor | aidlc/spaces/default/intents/261205-reservation-cancellation/ideation/rough-mockups/wireframes.md > Assumptions & Open Questions | "D-1~D-8은 아직 정해지지 않았습니다"라고 쓰여 있지만, D-1은 사람이 방향(IB-08을 Must·IB-03 선행으로)을 이미 정했고 백로그 반영만 남았습니다. 승인된 범위 정의서와 백로그는 여전히 IB-08을 Should로 적고 있어, 넘김 항목을 놓치면 두 문서가 어긋난 채 남을 수 있습니다. | 문구를 "D-1은 방향 결정 완료, 백로그 반영은 요구사항 분석에서 수행, D-2~D-8은 미정"으로 구분해 적으세요. | New |

> R-01 Reviewer note: wireframes.md I-1에 미리보기가 셀프 취소(IB-03)의 선행 Must라고 명시했습니다. 백로그는 수정하지 않고 D-1에 IB-08 우선순위 상향과 완료 기준 변경을 넘김 항목으로 적었습니다. "금액을 보장하지 않는다"와 모순되지 않는 기준으로 바꿨습니다.

> R-02 Reviewer note: 호스트 최소 상태 조건(D-2), 환불 규칙(D-3), 금액 확인 여부(D-4)를 한 표에 모았고, 응답 표의 호스트 열에도 미정 항목을 연결했습니다.

> R-03 Reviewer note: 자동 만료 선취소 시 "이미 취소됨"에 [assumption] 태그를 달고 D-5와 두 문서의 Assumptions에 기록했습니다.

> R-04 Reviewer note: I-2에 "사유 구분의 절충"을 기록했고 D-7로 넘겼습니다.

> R-05 Reviewer note: I-1에 취소 불가 사유와 결제 대기 예약(환불액 0)을 추가했습니다. I-5는 IB-11 범위(취소 시각·환불 상태)로 줄였고 환불액 표시는 D-6으로 넘겼습니다.

> R-06 Reviewer note: user-flow.md가 금액 변경 응답의 분모 제외를 "아직 정하지 않았다"로 바꾸고 D-8에 연결했습니다.

### Summary

이전 지적 R-01~R-06은 모두 해소됐습니다. API 전용 상호작용 문서로서 요청과 응답, 오류 상태, 근거와 가정 표시가 갖춰져 있습니다. 남은 것은 D-1 문구를 구분하는 사소한 정리뿐이라 요구사항 분석으로 넘길 수 있습니다.
