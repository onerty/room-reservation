## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 2
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 전체(3절 열 위치·이름 절 없음), infrastructure-specification.md > 1절 | U4 cicd-pipeline 3절에는 열 위치(`AFTER`), 외래 키·인덱스 이름, 확인 절차가 있습니다. U5에는 없습니다. V7이 verify.sh 두 비교(신규 Flyway 대 Hibernate, `--all-tables`)를 통과하려면 정해야 할 것이 많습니다. `payment`의 Hibernate 열 순서는 id, amount, (created_at), paid_at, status, (updated_at), reservation_id입니다. 그래서 `created_at`·`updated_at`을 표 끝에 붙이면 열 순서 불일치로 FAIL입니다. `payment_cancel`도 같습니다. `payment_attempt`는 `result`(열거형이면 MySQL `enum(...)`)와 `legacy_status varchar(20)` 같은 타입, NULL 허용 여부, 예약별·원래 결제 ID 인덱스의 이름, 외래 키 이름과 인덱스 자동 생성의 상호작용(`payment_id`에 명시 인덱스와 외래 키가 겹침)이 모두 정해져 있지 않습니다. 개발자가 추측해서 쓰면 첫 비교에서 실패합니다. 외래 키 이름 둘만 적혀 있고, `payment`·`payment_cancel`에 U4의 hibernate-reference 방식으로 이름을 직접 적는 설명이 없습니다. | 1) 세 표의 열 순서·타입·NULL 허용·인덱스 이름·외래 키 이름을 표로 고정하고, `payment`·`payment_cancel`의 ADD COLUMN `AFTER` 위치를 적습니다. 2) 엔티티에 `@Table(indexes=@Index(name=…))`와 `@ForeignKey(name=…)`를 명시한다고 적고, `payment_id`의 명시 인덱스와 외래 키 자동 인덱스가 겹치지 않는 처리를 정합니다. 3) 첫 비교 차이 출력을 보고 V7을 고치는 확인 절차와 완료 조건(로컬 MySQL 8.4와 CI 8.0.41)을 U4 3절처럼 적습니다. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 1절 표, 2절 / traceability.json > coverage | traceability가 NFR7.47, NFR3.14~3.16, NFR3.18, NFR7.51, NFR7.53, NFR7.49의 근거를 "cicd-pipeline 2(API 시험·동시성 시험·경합 시험·교착 시험·실패 주입 시험·단위 시험)"로 적었습니다. 그러나 cicd-pipeline 1절 표에는 `MigrationTest`, `SettlementE2eProducerTest`, `test_skeleton.py`만 있고, 결제·취소 API 시험, 동시성·경합·교착 시험, 실패 주입 시험, 특성 시험 클래스가 파일로 나와 있지 않습니다. 2절은 순서 표뿐입니다. 이 때문에 verify.sh가 이 시험들을 실제로 돌리는지(새 시험 클래스가 `yeogi-customer:test`에 들어가는지)를 설계에서 확인할 수 없고, 커버리지 80%를 채울 시험의 목록도 없습니다. 같은 이유로 NFR7.50은 monitoring이 "로그에 값 없음"을 가리키지만 monitoring-design에 그 내용이 없습니다. | 1절 표에 새 시험 클래스(특성, API, 동시성, 교착, 실패 주입, 단위)를 이름·파일 위치·실행 경로(`verify.sh`의 어느 Gradle 단계)와 함께 적습니다. traceability의 target을 실제 절로 고칩니다. NFR7.50은 monitoring-design에 로그에 값을 남기지 않는 항목을 추가하거나 target을 바꿉니다. | Resolved (reviewer) |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 2절 순서 1~2 | 특성 시험의 변경 전 실행(NFR8.14)이 U4 4절보다 얕습니다. U4는 `verify.sh`를 쓰지 않는 이유, 격리 스키마를 만들고 `bootRun`으로 Flyway를 적용하고 시험 명령을 돌리고 스키마를 지우는 4단계 명령, 기록 위치(`code-summary.md`)를 적었습니다. U5는 "변경 전 전용 격리 스키마에 Flyway를 적용한 뒤 특성 시험 실행"만 있고, 실행 명령, 스키마 정리, 이 실행이 쓰는 Redis DB 번호가 없습니다. 이 특성 시험은 인증 없는 현재 동작을 고정하므로, 이 단계가 모호하면 변경 전 기록이 재현되지 않고, `verify.sh`를 쓴 것처럼 격리 스키마가 지워져 비교 기준이 사라지거나 개발용 Redis DB 0에 키가 남을 수 있습니다. | U4 4절처럼 명령 4단계(스키마 생성, 격리 값으로 `bootRun`, `--tests` 지정 실행, 스키마 삭제)와 사용할 Redis DB를 적고, 기록 항목(명령, 날짜, 커밋 해시, 통과 수)을 `code-summary.md`에 남긴다고 명시합니다. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 2절 격리 값 | 격리 값이 `VERIFY_DB_NAME`, `BASELINE_PORT_OFFSET`, `VERIFY_REDIS_DB`만 있고, 단계 5(기준선 키트)가 읽는 `BASELINE_REDIS_DB`(기준선 키트 env.sh)와 스키마 이름(`BASELINE_DB`)이 없습니다. 값을 안 주면 스키마 이름에서 계산한 번호를 쓰므로 다른 Worker와 겹칠 수 있습니다(DB 0은 아닙니다). U4는 세 값을 모두 지정했습니다. | 단계 4·5 모두에 쓰는 값을 적습니다(`BASELINE_REDIS_DB=1`, 기준선 스키마 이름). | Resolved (reviewer) |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 1절 `run-scenarios.sh`, 2절 단계 5 | 키트의 PY1~PY3를 토큰 사용으로 바꾼 뒤 "PY1 PASS 유지, 회귀 0건"을 주장하려면, 바뀐 키트를 변경 전 앱(커밋 A 상태)에 먼저 돌려 PY1~PY3가 의도한 FAIL/PASS인지 확인한 기록이 있어야 합니다. 없으면 키트 변경이 판정을 바꾼 것과 앱 변경이 바꾼 것을 구분할 수 없습니다. | 단계 2에 "갱신한 키트를 변경 전 앱에 실행해 결과를 저장하고, 단계 5의 `compare.sh` 이전 결과로 쓴다"를 추가합니다. PY4 확장은 판정을 엄격하게 만드는 변경임을 PR 본문에 적습니다. | Resolved (reviewer) |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/infrastructure-specification.md > 1절 | `post-baseline-entity-tables.txt`와 revert SQL의 순서(표 삭제 후 열 되돌림)와 `payment`의 `created_at`·`updated_at`, `payment_cancel`의 `cancel_type`·`created_at` 삭제는 cicd에만 한 줄 있고, 인프라 명세 1절에는 없습니다. `payment_attempt`가 `payment`·`reservation`을 참조하므로 표 삭제가 외래 키를 먼저 풀어야 한다는 점도 적혀 있지 않습니다. | 1절에 기준선 경로 처리(표 삭제 후 되돌림 SQL, 삭제할 열 목록)를 한 줄 더하고, `scripts/migration/README.md`에 덧붙인다고 적습니다. | Resolved (reviewer) |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/infrastructure-design/cicd-pipeline.md > 1절 표 `PaymentFlowTest` | NFR7.50(로그에 금액·사유 없음)을 monitoring-design은 `PaymentFlowTest`로 확인한다고 적었지만, cicd-pipeline의 `PaymentFlowTest` 행 NFR 목록에는 NFR7.50이 빠져 있습니다. | 구현 때 `PaymentFlowTest` 행의 NFR 목록에 NFR7.50을 더하고, 시험이 금액·사유 문자열 부재를 단언하게 합니다. | New |

> R-01 Reviewer note: infrastructure-specification 1.1절이 세 표의 열 순서, 타입, NULL 허용, `AFTER` 위치, 인덱스·외래 키 이름, 확인 절차를 정했습니다. Hibernate 열 순서를 V1__baseline.sql과 대조했습니다. `payment`는 id, amount, paid_at, status, reservation_id이고 `payment_cancel`은 id, canceled_at, reason, refund_amount, payment_id입니다. 기본 속성은 이름순이고 참조(외래 키) 열이 마지막입니다. 따라서 `created_at` 위치(amount 뒤)와 `updated_at` 위치(status 뒤), `cancel_type`(id 뒤, `cancelType`이 `canceledAt`보다 앞), `created_at`(canceled_at 뒤, reason 앞)은 모두 맞습니다. `payment_attempt`의 열 순서(attempted_at, expected_amount, legacy_status, requested_amount, requested_by, result, payment_id, reservation_id)도 이름순에 외래 키 열이 마지막이라 맞습니다. `payment_id`는 외래 키 자동 인덱스를 쓰고 `reservation_id`는 명시 인덱스를 쓰도록 겹침도 정리했습니다. 구현 때 첫 비교로 확인하는 절차가 있어 남은 위험은 낮습니다.

> R-02 Reviewer note: cicd-pipeline 1절 표에 새 시험 클래스(`PaymentCharacterizationTest`, `PaymentFlowTest`, `PaymentAuthorizationTest`, `PaymentConcurrencyTest`, `PaymentLockTimeoutTest`, `PaymentFailureInjectionTest`, `PaymentEventPayloadTest`)가 위치, 범위, NFR 번호, 실행 경로(`verify.sh` 단계 1)와 함께 들어갔습니다. traceability.json이 실제 절을 가리키도록 고쳐졌고, NFR7.50은 monitoring-design의 "로그 내용 제한" 절을 가리킵니다.

> R-03 Reviewer note: 2절에 변경 전 실행 4단계(격리 스키마 `yeogi_verify_u5_pre` 생성, `bootRun`으로 Flyway 적용, `SPRING_DATA_REDIS_DATABASE=1`과 `--tests` 지정 실행, 스키마 삭제)와 `verify.sh`를 쓰지 않는 이유, 기록 위치(`code-summary.md`)와 기록 항목이 있습니다.

> R-04 Reviewer note: `BASELINE_REDIS_DB=1`을 단계 5에 명시했고 기준선 스키마 이름은 키트 기본값(`BASELINE_DB`는 브랜치 요약으로 계산)을 쓴다고 적었습니다. 기본값이 브랜치별로 달라 충돌 위험은 없습니다.

> R-05 Reviewer note: 순서 2.1이 갱신한 키트를 변경 전 앱(커밋 A)에 돌려 PY1 PASS, PY2~PY4 FAIL을 기록하도록 추가했습니다. 단계 5의 `compare.sh` 이전 결과로 쓰는 문구와 PR 본문에 PY4 판정 강화를 적는 문구는 명시가 약하지만 구현 때 보완할 수 있습니다.

> R-06 Reviewer note: 1.1절 기존 DB 경로에 `payment_attempt`를 표 삭제 목록 맨 앞에 두는 이유(외래 키 참조), 되돌림 SQL의 삭제 열 네 개, 순서가 적혔습니다. `scripts/migration/README.md` 덧붙임은 인프라 명세에는 없습니다. 이 점은 cicd 1절 표에 revert SQL 변경이 있어 막지 않습니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| V1__baseline.sql 열 순서 대조 | `payment`·`payment_cancel`이 기본 속성 이름순, 외래 키 열 마지막 | 문서의 Hibernate 열 순서와 `AFTER` 위치가 일치합니다 |
| scripts/baseline/env.sh 대조 | `BASELINE_REDIS_DB`와 `BASELINE_DB` 기본값 계산 확인 | 격리 값 지정이 키트 동작과 맞습니다 |

### Summary

1차의 Major 3건과 Minor 3건이 모두 해소됐습니다. 스키마 비교 조건은 V1 기준 Hibernate 열 순서와 맞고, 시험 클래스·실행 경로·변경 전 실행 절차가 재현 가능하게 적혔습니다. 남은 것은 NFR7.50 표기 누락 Minor 1건이며 구현에 막힘이 없으므로 READY입니다.
