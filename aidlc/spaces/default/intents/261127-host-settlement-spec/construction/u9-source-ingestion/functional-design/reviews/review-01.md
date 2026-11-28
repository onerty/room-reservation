## Review

**Verdict:** NOT-READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/rules.md > BR4.2 (NO_COMMISSION_RATE), functional-spec.md > 5절 | 결제 시각에 유효한 수수료율이 없으면 CONFLICT로 격리하고 "관리자가 수수료율을 등록한 뒤 RETRY"한다고 했습니다. 그러나 U8 `register_rate_version`은 첫 버전을 빼고는 `effective_from > now`만 허용합니다(BR2.2). 이미 버전이 있는데 결제 시각이 그보다 이르면 어떤 등록으로도 `effective_rate_at(paidAt)`가 성공하지 않아 재처리가 영구히 실패합니다. 그 예약의 이후 사건(환불·만료)은 BR3.2로 계속 보류되고 대사 미처리에 영원히 남습니다. 돈의 계산에 닿는 정책인데 `기본값`으로 정해졌습니다. | 이 상황의 해소 경로를 정합니다. 예: 첫 버전의 소급 적용 시점 규칙을 확정하거나, 관리자 EXCLUDE만 허용한다고 명시하거나, 수수료율 없는 거래를 반영하는 대안을 비교합니다. 돈에 영향을 주는 정책 선택이므로 사람에게 확인받고, 확정한 내용을 BR4.2·BR8.1에 반영합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/functional-spec.md > 3.1 마지막 문단, rules.md > BR1.1, BR3.1 | 롤백 대상이 "DB 오류"뿐이고 실행이 하나의 트랜잭션이라, 검증을 통과했지만 저장에서 실패하는 사건 하나가 수집 전체를 영구히 멈춥니다(독 사건). 예를 들어 금액 검증은 "0 이상 정수"인데 `amount`는 32비트 정수라 2^31 이상이면 저장 오류가 납니다. ID의 64비트 상한, 문자열 길이(상태 20자·사유 30자), `cancelType` 허용값도 검증 항목에 없습니다. 같은 사건을 매 주기 다시 읽으면 다시 실패하고 확정 위치는 움직이지 않습니다. | 검증에 저장 컬럼의 상·하한과 길이를 넣습니다. 사건 단위 처리(세이브포인트)에서 예상 못 한 오류가 나면 그 사건만 `MALFORMED(UNEXPECTED_ERROR)`로 격리하고 실행은 계속하는 규칙을 더합니다. 연결 끊김 같은 실행 전체 오류와 사건 오류를 구분해 적습니다. | New |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/rules.md > BR3.3, BR3.4, BR5.2, functional-spec.md > 3.3 | 보류(HELD) 처리가 서로 어긋납니다. (1) BR3.4는 "OPEN·HELD 행"을 실행마다 다시 처리한다고 하는데, OPEN은 상태이고 HELD는 종류라 MALFORMED·CONFLICT도 매 실행 자동 재시도하는지 알 수 없습니다. 이는 BR3.3의 관리자 재처리와 충돌합니다. (2) 3.3의 목록 API는 HELD도 보여 주지만 BR3.3은 "HELD 행은 관리자 대상이 아니다"라고 합니다. (3) 귀속 확인 건을 정산 제외하거나 결제 없는 초기 반영이 되면, 그 예약의 `PAYMENT_NOT_INGESTED` 환불이 영구 HELD로 남고 관리자가 풀 방법이 없습니다. | BR3.4의 재시도 대상을 "kind=HELD이고 status=OPEN인 행"으로 확정합니다. HELD 행에 대한 관리자 동작(제외 가능 여부)과 목록 표시를 정합니다. 귀속 확인 해결(지정·제외) 뒤에도 그 예약의 HELD를 다시 처리한다고 쓰고, 영구 HELD의 종결 경로를 정의합니다. | New |
| R-04 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/rules.md > BR9.1, functional-spec.md > 3.4 | 대사 원천 쪽 확정 결제 수를 `payment.status=COMPLETED`로 셉니다. 기존 스키마의 `payment.status` 열거에는 `CANCELED`가 있어(V1 baseline), 전액 환불 등으로 상태가 바뀐 결제는 `PaymentCompleted` 사건은 있는데 원천 쪽 수에서 빠져 매번 거짓 불일치가 납니다. 미결제 만료도 `reservation.updated_at` 기준이라 이후 갱신이 있으면 날짜가 달라집니다. 계약 1.1절은 "원천 상태 변경 시각" 기준을 요구합니다. | 원천 쪽 질의를 결제 이후 상태가 바뀌어도 변하지 않는 기준(`paid_at IS NOT NULL` 등)으로 바꾸고, 만료는 사건 시각과 같은 기준을 쓰도록 정합니다. 어떤 상태·시각 열을 쓰는지와 U5가 바꿀 부분을 명시하고, 이 질의의 시험 사례(환불된 결제, 만료 뒤 갱신된 예약)를 둡니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/functional-spec.md > 3.1 단계 4 | 확정 위치가 대기 빈틈에서 멈추면 매 실행이 `sequence > P`의 500건을 이미 처리한 사건으로 다시 읽습니다. 빈틈 뒤 사건이 500건을 넘으면 새 사건이 최대 10분 동안 읽히지 않습니다. 정확성은 유지되지만 지연이 생깁니다. | 읽기 기준을 "이미 처리한 순번을 건너뛰고 500건"으로 하거나, 지연 한계를 NFR 단계에서 측정할 항목으로 적습니다. 격리 수준과 잠금을 첫 문장으로 잡은 뒤 스냅샷을 만든다는 점도 같이 적습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/rules.md > BR3.3, BR4.3, BR5.4, BR6.1 | 충돌 사유 대부분(`SOURCE_TRANSACTION_MISMATCH`, `REFUND_EXCEEDS_PAYMENT`, `EXPIRED_BUT_PAID` 등)은 같은 사건을 다시 읽어도 결과가 같아 RETRY가 항상 실패합니다. 원천 거래를 고칠 방법도 없어, 사실상 EXCLUDE만 가능합니다. | 사유 코드별로 RETRY가 의미 있는지(`NO_COMMISSION_RATE` 등)와 EXCLUDE만 가능한지를 표로 적고, 기존 값이 틀렸을 때의 정정 경로(U10 조정 등)를 한 줄로 밝힙니다. | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/functional-spec.md > 6절 4번 | 끝단 간 검증은 한 번의 수집, 한 번의 재실행만 확인합니다. 스켈레톤이 존재하는 이유인 "낮은 순번이 늦게 커밋되는" 경로(두 연결, 먼저 커밋한 높은 순번과 늦게 커밋한 낮은 순번)는 단위 시험에만 있고 끝단 간에는 없습니다. 또 `PaymentCompleted`는 실제 결제 API가 아니라 시험이 기록 기능을 직접 부릅니다(U5 전이라 타당하지만 한계로 적혀 있지 않음). | 끝단 간 시험에 늦은 커밋 시나리오 하나를 더하거나 단위 시험이 그것을 맡는다고 명시합니다. 결제 사건이 시험 호출인 한계와 수집 주기·진입점이 어디서 도는지(스케줄러 위치)도 적습니다. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/functional-design/entities.md > ProcessedEvent·QuarantinedEvent, rules.md > BR7.3 | `processed_event.outcome`에 EXCLUDED가 있는데 3.2절 값 목록은 다섯 가지입니다. 격리 사건의 kind가 HELD→CONFLICT로 바뀌고 outcome이 덮어써져 이력이 남지 않습니다(NFR5와 긴장). 결제 없는 초기 반영은 기록 행이 없어 같은 예약의 재수신을 멱등으로 판별하지 못합니다. | 값 목록을 맞추고, kind·outcome 변경 이력을 어떻게 남길지(별도 이력 열 또는 감사 기록)와 결제 없는 초기 반영의 멱등 기준을 정합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| traceability.json 점검(수동) | FR13.1·FR14.4·FR22.1·FR23.3 모두 OK, NFR 파생 규칙은 `reverse`에 있음 | 구조 문제 없음 |
| 코드 대조 | `settlement-service` `register_rate_version`은 첫 버전 외 `effective_from > now`만 허용, V1 `payment.status`는 `CANCELED` 포함, `scripts/verify.sh`의 `stage_e2e`는 자리 표시자 | 첫째·넷째 Major의 근거. e2e 단계는 설계대로 새로 채워야 함 |
| 테스트 실행 | 해당 없음(설계 단계) | 실행할 명령이 없음 |

### Summary

수집 알고리즘 자체(확정 위치, 빈틈 재조회, 이름 잠금, 한 실행 한 트랜잭션)는 계약 1.1절과 맞습니다. 다만 수수료율 없음 처리가 풀 수 없는 상태를 만들고, 독 사건 하나가 수집 전체를 멈출 수 있으며, 보류 규칙이 서로 어긋나고, 대사 원천 쪽 질의가 거짓 불일치를 만드는 네 가지 주요 결함이 있어 NOT-READY입니다.
