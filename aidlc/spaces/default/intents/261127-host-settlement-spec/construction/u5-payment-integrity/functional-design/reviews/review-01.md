## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/functional-spec.md > 3.1 결제 7단계·9단계, rules.md > BR1.6 | 금액 불일치 시 "시도만 저장하고 커밋한 뒤 400"이라고만 쓰고 커밋 방법은 정하지 않았습니다. 서비스 메서드 하나를 `@Transactional`로 감싸 예외(YeogiException)를 던지면 시도 기록도 함께 롤백되어 PY3의 "시도 이력 보존"이 깨집니다. 그렇다고 시도만 `REQUIRES_NEW`로 따로 저장하면, 바깥 트랜잭션이 예약 행을 배타 잠금한 상태에서 `payment_attempt.reservation_id` 외래 키 검사가 같은 예약 행의 공유 잠금을 기다려 자기 자신과 교착합니다(3초 뒤 l0001 409). 어느 쪽이든 PY3의 1차 4xx가 400 r0003이 아니게 되거나 시도 행이 없어집니다. | 같은 트랜잭션 안에서 시도를 저장해 커밋한 뒤 오류를 알리는 방식으로 못박습니다. 예를 들어 서비스가 결과 값(불일치)을 돌려주고 트랜잭션이 정상 커밋된 다음 컨트롤러가 400 r0003으로 바꿉니다. `REQUIRES_NEW` 금지 사유를 적고, 불일치 후 `payment_attempt` 1건 존재, `payment`·`reservation` 변화 없음, 응답 400 r0003을 확인하는 시험을 BR1.6 또는 BR4.3에 추가합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/functional-spec.md > 6 구현 순서 10단계, 5절 PY2·PY3·PY4 / rules.md > BR1.1·BR2.1 | 기준선 키트(`scripts/baseline/run-scenarios.sh`)의 PY1~PY3 호출은 결제·취소 요청에 토큰을 붙이지 않습니다(148~151, 156~157행). 토큰 인증을 필수로 바꾸면 PY1~PY3 모두 401이 되어, PY1은 PASS에서 FAIL로 회귀하고 PY2·PY3은 FAIL에서 PASS로 바뀔 수 없습니다. 명세는 "PY2~PY4가 PASS로 바뀐다"고만 하고 키트 갱신 작업이 없습니다. project.md의 병합 조건(PASS→FAIL 회귀 0건, 대상 FAIL→PASS)을 충족할 수 없습니다. | 구현 순서에 키트 갱신 단계를 넣습니다. PY1~PY3는 예약자 본인 토큰(`$(tok $U)`)으로 결제·취소를 호출하게 고치고, PY4는 토큰 없음(401)과 다른 회원 토큰(403 p0002) 두 경우를 모두 확인하게 합니다. 변경한 시나리오와 기대값, README·`baseline-existing-features.md` 반영 대상을 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/entities.md > PaymentAttempt.reservationId, "Flyway V7 데이터 처리" 2단계 | `payment_attempt.reservation_id`는 필수인데, 기존 `payment.reservation_id`는 NULL 허용이라(V1 baseline) 이미 NULL인 FAILED·PENDING 행이 있으면 복사 INSERT가 실패해 V7 전체가 실패합니다. Flyway는 MySQL DDL을 롤백하지 못해 실패 뒤 `CREATE TABLE`·`ADD COLUMN` 재실행도 막힙니다. "다시 실행해도 두 번 복사하지 않는다"는 복사 단계만 다룹니다. | `reservationId`를 NULL 허용으로 하거나 `reservation_id IS NOT NULL` 행만 복사하도록 정하고, NULL 행이 있을 때의 시험을 BR4.3에 더합니다. V7을 실패했을 때는 사람이 repair 후 다시 실행한다고 적거나 `IF NOT EXISTS` 가능한 구문으로 만듭니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/rules.md > BR1.2, functional-spec.md > 5 결제와 만료가 겹침 | 구현 순서가 U5, U6 순이라 U5 배포 뒤에도 기존 만료 배치는 예약 행을 잠그지 않습니다(U4 BR5.1 메모). 이때 겹침은 행 잠금이 아니라 `@Version` 충돌로만 잡히고, 충돌은 `save` 시점이 아닌 커밋 시점 `ObjectOptimisticLockingFailureException`으로 올라옵니다. 오류 표에는 l0001만 있어 어떤 응답이 나가는지 정해져 있지 않습니다(500 가능). 전체 롤백이라 돈 정합성은 유지됩니다. | 커밋 시점 낙관적 잠금 충돌도 409(기존 `CONCURRENT_RESERVATION_CONFLICT` l0003)로 바꾸고 결제·시도·사건이 모두 남지 않는다는 내용을 규칙과 시험에 넣습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/rules.md > BR2.3 | 취소는 예약 행 잠금 뒤 재고 행을 잠급니다(`ReservationInventory.release`). 예약 생성의 "재고 날짜 오름차순" 잠금 순서(U4 BR5.1)와 같은 순서임을 U5 규칙이 확인하지 않고, 결제·취소가 객실·재고에 쓰는 순서도 적혀 있지 않습니다. 오름차순을 따르지 않는 구현이 나오면 교착 위험이 있습니다. | BR2.3에 "예약 행 잠금, 이어서 U4 BR5.1 순서로 재고·객실 갱신"과 동시 취소·만료 시험을 명시합니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/rules.md > BR5.1 | `source_backfill_targets`는 `payment.status`를 거르지 않고 `paid_at IS NOT NULL`만 봅니다. 예약에 연결을 유지한 PENDING 행에 `paid_at`이 있으면 초기 반영 대상에 잡히는데, BR5.1은 "질의를 바꿀 필요가 없다"고만 결론 냅니다. 연결을 끊은 FAILED 행이 빠진다는 설명은 맞지만 PENDING은 확인하지 않았습니다. | PENDING·`paid_at` 있음/없음 두 경우의 대사·초기 반영 영향을 BR5.1에 적고 시험에 포함합니다(없다면 "해당 행 0건을 V7 로그로 확인"). | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/rules.md > BR3.1, BR3.2 | 사건의 `paidAt`·`canceledAt`은 U9 엄격 모델에서 시각 값입니다. DB 열은 `DATETIME(6)`(마이크로초)인데 Clock 시각은 나노초일 수 있어, 사건 값과 저장 값이 달라질 수 있습니다. 또한 `ReservationLifecycle`은 자기 Clock으로 상태 변경 사건의 `occurredAt`을 따로 얻으므로 한 요청의 모든 사건이 같은 시각이라고 읽히면 틀립니다. | 시각을 마이크로초로 자른 값 하나를 쓰고, 상태 변경 사건 `occurredAt`은 별도라는 점을 적습니다. 고정 Clock 시험은 결제 사건 두 건 기준으로 비교합니다. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/functional-spec.md > 2 API 새 오류 코드, BR1.5 | 신규 `p0002`는 U4가 이미 둔 `r0007`(다른 회원의 예약, 403)과 같은 의미입니다. BR1.5가 쓰는 `r0006`의 기존 문구는 "예약할 수 없습니다"라 결제 응답으로는 어색합니다. 기존 `r0002`·`r0003`은 여러 오류가 같은 코드를 쓰고 있어 코드만으로는 구분이 안 됩니다(기존 문제). | `p0002`를 따로 둘지 `r0007`을 재사용할지 정하고 근거를 적습니다. r0006은 문구를 결제용으로 바꾸거나 같은 코드로 문구만 다르게 둔다고 명시합니다. | New |
| R-09 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/traceability.json | `upstream_ids`에 NFR8(특성 시험, BR6.1), FR5.1, NFR3이 없습니다. BR6.1·BR1.5는 이 항목들을 근거로 삼지만 `coverage`에는 없고, BR4.3의 로그 확인(WARN 로그)은 시험 항목에 없습니다. | NFR8·NFR3을 `coverage`에 추가하고, V7 후 PENDING 수 WARN 로그를 확인하는 시험을 BR4.3에 더합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 직접 대조(check-destructive.sh 규칙) | V7은 `CREATE TABLE`, `INSERT…SELECT`, `UPDATE`, `ALTER TABLE ADD COLUMN`만 사용 | DELETE·DROP·MODIFY·CHANGE가 없어 통과 가능. 실제 실행은 Code Generation에서 확인 |
| 직접 대조(C2 vs `events.py`) | PaymentCompleted·PaymentRefunded 필드명과 타입이 BR3.2·BR3.3과 일치 | 일치. 정수 범위와 날짜 형식만 구현 때 확인 |
| 직접 대조(U9 질의) | `source_payments_by_day`는 상태로 거르고 `source_refunds_by_day`는 `payment_cancel` 기준 | 연결 끊긴 FAILED 행 영향 없음. `source_backfill_targets`만 상태를 거르지 않음(Minor) |

### Summary

사람이 정한 Q1·Q2 결정은 계약 C2·C6, ADR 및 U9 엄격 모델과 충돌하지 않고, 결제·취소의 한 커밋 구조, 사건 필드, V7 합법성도 대체로 건전합니다. 다만 Major 두 건은 구현 전에 고쳐야 합니다. 하나는 금액 불일치 시도를 "커밋 후 400"으로 남기는 방법이 모호해 롤백 또는 외래 키 교착으로 PY3가 깨질 수 있는 점이고, 다른 하나는 기준선 키트 PY1~PY3가 토큰 없이 호출해 인증 필수화 뒤 회귀가 생기는데 키트 갱신 계획이 없는 점입니다. Major가 2건 이하이고 Critical이 없어 READY로 판정하되, 두 Major를 명세에 반영한 뒤 구현을 시작하기를 권합니다.
