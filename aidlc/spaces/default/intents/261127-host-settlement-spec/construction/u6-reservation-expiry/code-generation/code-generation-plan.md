# 코드 생성 계획: U6 u6-reservation-expiry

## Summary

- Builds:
  - 미결제 만료 배치를 5분 주기로 실행합니다. 첫 실행은 기동 러너가 끝난 뒤이고, 겹치지 않습니다.
  - 만료 기준을 생성 시각으로 바꿉니다(없으면 수정 시각). 대상은 키셋 페이지로 이어 읽어, 건너뛴 건이 뒤 대상을 막지 않습니다.
  - 예약 한 건마다 독립 트랜잭션으로 만료합니다.
    - 예약 행 잠금(대기 3초) 뒤 다시 확인합니다.
    - U4 `expireUnpaid`와 `ReservationExpired` 사건을 같은 커밋으로 남깁니다.
  - 확정 결제가 연결된 PENDING 예약은 만료하지 않습니다(확인 필요 WARN).
  - 이전 PENDING 결제 행은 그대로 둡니다(사람 결정 Q1 A, 환불 기록 없음).
  - 실패한 건은 다음 실행에서 다시 처리합니다. 실행 기록에 수와 실패 ID를 남깁니다.
- Touches:
  - yeogi-common `reservation`: `ReservationExpiry`·`ExpiryOutcome`·`ReservationExpiredPayload`·`LockWaitScope` 신규
  - yeogi-batch `reservation`
    - 신규: `ReservationExpireTasklet`·`ExpiryTargetQuery`·`ReservationExpireScheduler`·`ReservationExpiryProperties`
    - 다시 씀: `ReservationExpireJobConfig`
    - 지움: `ReservationExpireJobRunner`, `ReservationRepository`의 쓰지 않는 조회
  - yeogi-batch `build.gradle`: 시험 작업에 스케줄러 끔 속성
  - 끝단 간: `SettlementE2eProducerTest`(R6 만료), `settlement-service/tests/e2e/test_skeleton.py`, `scripts/e2e/run-e2e.sh`(Python 최소 9)
- Tests:
  - yeogi-batch 새 시험 클래스 7개: 특성, 흐름, 동시성, 키셋, 실패 주입, 스케줄러, 성능
  - yeogi-common 사건 본문 시험
  - yeogi-customer `PaymentFlowTest` 1건(만료 뒤 결제 409 r0002)
  - 끝단 간 Python 1건과 Spring 생산자 R6

## 근거

> 근거 문서:
> - `construction/u6-reservation-expiry/functional-design/`(entities.md, rules.md, functional-spec.md, functional-design-questions.md, reviews)
> - `nfr-requirements/`(전체), `nfr-design/`(전체), `infrastructure-design/`(전체)
> - `inception/contract-design/contract-summary.md`(C2 ReservationExpired, C3)
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8)
> - `inception/domain-design/decisions.md`(ADR-010, ADR-015)
> - `inception/delivery-planning/bolt-plan.md`(B5)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치는 `feature-9/u6-reservation-expiry`이고, 기준은 `origin/feature-try-ai-dlc` 473c3b8입니다. 구현 전(Step 0)과 PR 전에 최신을 병합합니다(Main의 docs PR 포함).
- 격리 값은 다음과 같습니다. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
  - `VERIFY_DB_NAME=yeogi_verify_u6`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`, `BASELINE_REDIS_DB=1`
  - 변경 전 실행은 `yeogi_verify_u6_pre`를 쓰고 끝나면 지웁니다.
- 사람 결정: Q1 A(메시지 aa4f3967)입니다. Main은 `payment_cancel` 지시를 철회했습니다(메시지 ced32bce).
- 바꾸지 않는 것
  - 스키마(Flyway V8 없음), U4 `ReservationLifecycle`·`ReservationInventory` 시그니처
  - U4·U5의 잠금 대기 코드, 정산 서비스 코드
  - 사람의 파일(루트 README, `.env.sample` 등), DB 계정·권한
  - 기준선 판정이 바뀌면 PR 본문에 적고 Main에 반영을 요청합니다(예상: 변화 없음).

## 단계

### Step 0: 최신 통합 브랜치 병합
- [ ] `git fetch origin` 뒤 `git merge origin/feature-try-ai-dlc`. yeogi-batch 파일 충돌을 확인합니다.

### Step 1: 특성 시험 먼저(커밋 A, 제품 코드 변경 없음)
- [ ] `ReservationExpireCharacterizationTest`(yeogi-batch)를 만듭니다. 기존 작업을 `JobLauncherTestUtils`로 실행하고, 기동 러너 두 개는 `@MockitoBean`으로 막습니다.
  - 정상: 수정 시각이 15분 지난 PENDING 예약은 CANCELED가 되고, 객실이 해제되며 재고가 돌아옵니다.
  - 남김: 최근 예약, 이미 결제된(RESERVED) 예약
  - "U6에서 바뀜"으로 표시하고 지금 값을 단정할 것
    - 생성 시각은 오래됐지만 수정 시각이 최근이면 지금은 남김
    - 사건 0건
    - `cancel_type` 비어 있음
- [ ] 커밋 A를 만들고 변경 전 실행을 합니다(cicd-pipeline 2절, `yeogi_verify_u6_pre`, 환경 변수 명시).
- [ ] 커밋 해시·명령·결과를 기록합니다.
- 추적: NFR8.19, BR4.1

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [ ] `./gradlew :yeogi-batch:test`가 격리 스키마(`DB_URL`·`P6SPY_DB_URL`)로 새 시험을 잡는지 확인합니다. `unit-test-instructions.md`의 명령을 실행해 봅니다.
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델 - 구현
- 해당 없음. 스키마 변경이 없습니다(entities.md). 쓰는 표·열은 U4·U5가 만들었습니다.

### Step 4: 데이터 모델 - 테스트 작성·실행
- [ ] `verify.sh` 단계 1의 스키마 비교와 Flyway 이력(1~7)이 그대로 통과하는지 확인합니다(Step 14의 전체 실행에서).
- 추적: NFR5.6

### Step 5: 데이터 접근 - 구현
- [ ] `ExpiryTargetQuery`(yeogi-batch)
  - 키셋 질의(JPQL `COALESCE(createdAt, updatedAt)`, ID·키만, 잠금 없음, 페이지 크기)
  - `noCreatedAt` COUNT
- [ ] `ReservationExpiry` 안의 예약 행 잠금 조회(JPQL `PESSIMISTIC_WRITE`, 예약 표만)
- [ ] `ReservationExpiredPayload`(C2 두 필드)
- 추적: BR1.2, BR2.1, NFR7.62

### Step 6: 데이터 접근 - 테스트 작성·실행
- [ ] `ReservationExpiredPayloadTest`(yeogi-common): 키 집합 {reservationId, cancelType}, 값 UNPAID_EXPIRED
- [ ] `ReservationExpiryKeysetTest`(yeogi-batch)
  - 페이지 크기 2, 앞에 NEEDS_REVIEW 3건과 뒤에 정상 1건: 한 실행에서 만료
  - 같은 키 세 건이 페이지 경계에 걸림
  - `created_at` NULL과 정상 행 섞임
  - 둘 다 NULL은 대상 아님(`noCreatedAt` 1)
- [ ] 실행: 단위 명령(batch 키셋 시험, common 본문 시험)
- 추적: NFR3.21, NFR7.62, NFR7.65

### Step 7: 업무 규칙 - 구현
- [ ] `LockWaitScope`(yeogi-common): 설정 3초, DEFAULT 복원, 복원 실패 시 연결 제거
- [ ] `ReservationExpiry.expireOne(reservationId, cutoff)`
  - REQUIRES_NEW·READ COMMITTED
  - 잠금 → 다시 확인(NOT_PENDING·NOT_DUE·NEEDS_REVIEW) → Clock t → `expireUnpaid` → `ReservationExpired`(occurredAt t) → flush
  - 이전 PENDING 결제 ID를 결과에 담습니다.
  - 기준 시각은 JVM 시간대 `LocalDateTime`으로 넘깁니다.
- [ ] `ReservationExpireTasklet`
  - s와 기준 시각을 정합니다.
  - 페이지를 이어 읽고 `max-per-run`에서 멈춥니다.
  - 건마다 `try/catch`로 감쌉니다.
  - 단계 기록: READ·WRITE·FILTER·PROCESS_SKIP 수, EXIT_MESSAGE 실패 ID(2,000자에서 자름)
  - 로그: 요약·건별(observability-design)
- [ ] `ReservationExpireJobConfig`를 다시 씁니다.
  - Tasklet 단계 하나에 `new ResourcelessTransactionManager()`를 넘기고, 빈으로 등록하지 않습니다.
  - 기존 chunk 단계, 재고·객실 직접 갱신 코드를 지웁니다.
  - 배치 `ReservationRepository`의 쓰지 않는 조회를 지웁니다.
- 추적: FR3.1, FR4.1, FR9.2, FR9.3, BR1.2, BR2.1~BR2.6, BR3.1, BR3.2

### Step 8: 업무 규칙 - 테스트 작성·실행
- [ ] `ReservationExpiryFlowTest`
  - 만료 한 건: 상태, cancel_type, 객실, 재고, 사건 2건 순서·본문, 시각 UTC 일치
  - NOT_PENDING, NOT_DUE(15분 경계 정확히·1마이크로초 전)
  - 이전 PENDING 결제(행 불변, `payment_cancel` 0건)
  - 확정 결제 연결(NEEDS_REVIEW, 변경 0건)
  - 귀속 없는 예약 만료
  - KST·UTC JVM
  - 로그 형식(금액·회원 없음)
  - 실행 기록 수·EXIT_MESSAGE
- [ ] `ReservationExpiryConcurrencyTest`
  - 같은 예약 두 스레드: EXPIRED 1건, NOT_PENDING 1건
  - 결제 흉내 두 방향
  - 결제 진행 중(예약 행 잡힘): 3초 뒤 실패, 변경 0건
  - 잠금 범위: 회원·숙소·객실 유형·결제 행을 잡아도 2.5초 미만
- [ ] `ReservationExpiryFailureInjectionTest`
  - `release`, 상태 변경 사건, 만료 사건 기록을 각각 실패시키고, 그 건의 변경 0건
  - 세 건 중 가운데만 실패 → 나머지 두 건 만료 → 다음 실행에서 남은 건 만료
- [ ] `ReservationExpiryPerformanceTest`: 1,000건(2박) 한 번 실행 시간 출력, 600초 실패 조건
- [ ] 특성 시험을 변경 후 기대(의도한 변경)로 갱신합니다.
- [ ] 실행: 단위 명령(batch 시험)
- 추적: NFR7.61, NFR7.63~NFR7.65, NFR7.67~NFR7.71, NFR3.19, NFR3.20, NFR8.17, NFR8.18

### Step 9: API·스케줄러 - 구현
- [ ] `ReservationExpiryProperties`(기본값 infrastructure-specification 2절)
- [ ] `ReservationExpireScheduler`
  - `ApplicationReadyEvent` 뒤 `ThreadPoolTaskScheduler`(스레드 1)의 `scheduleWithFixedDelay`로 등록합니다.
  - 실행마다 `runAt` 파라미터를 줍니다.
  - 시작에 실패하면 ERROR를 남기고, 10초 뒤 한 번 다시 시도합니다.
  - `enabled=false`면 등록하지 않습니다.
- [ ] `ReservationExpireJobRunner`를 지웁니다. 같은 커밋에서 다음도 합니다.
  - `RoomGenerationJobTest`·특성 시험의 `@MockitoBean ReservationExpireJobRunner` 줄을 지웁니다.
  - `yeogi-batch/build.gradle` 시험 작업에 `systemProperty 'yeogi.batch.reservation-expiry.enabled', 'false'`를 더합니다.
- 추적: FR9.1, BR1.1, NFR3.22, NFR8.21

### Step 10: API·스케줄러 - 테스트 작성·실행
- [ ] `ReservationExpireSchedulerTest`(`enabled=true`, `fixed-delay=PT1S`)
  - 기동 뒤 첫 실행이 기동 러너 뒤에 시작합니다.
  - 몇 초 안에 작업 실행이 2건 이상 생깁니다.
  - 실행이 겹치지 않습니다.
- [ ] yeogi-customer `PaymentFlowTest`에 1건: 만료(`expireOne`) 뒤 결제 409 r0002
- [ ] 실행: 단위 명령(batch 스케줄러 시험, customer 결제 시험)
- 추적: NFR8.21, NFR3.22, NFR7.67

### Step 11: 정산 쪽 연결 - 구현과 시험
- [ ] `SettlementE2eProducerTest` 1단계(R4·R5 결제 뒤, R1 사건 앞)
  - R6을 실제 예약 API로 만들고, 생성·수정 시각을 20분 당깁니다.
  - `expireOne`으로 만료합니다.
  - `fixture.json`에 `expiredReservation`을 적습니다.
- [ ] `test_skeleton.py`에 `test_expiry_becomes_unpaid_expiry_without_source_transaction`을 더합니다. R6에 대해 다음을 확인합니다.
  - `unpaid_expiry` 1건
  - `source_transaction` 0건
  - 정산서 항목 0건
  - 격리 사건 0건
- [ ] `run-e2e.sh` Python 최소 건수를 9로 올립니다.
- [ ] 실행: 단위 명령 3번(끝단 간만)
- 추적: NFR7.66, FR14.4

### Step 12: 프런트엔드
- 해당 없음(화면 없음).

### Step 13: 환경·빌드 구성
- [ ] `yeogi-batch/build.gradle` 변경은 Step 9에 있습니다.
- [ ] `.github/workflows/main.yml`과 `application.yaml`의 기존 값(DB·로그)은 바꾸지 않습니다. 새 설정은 코드 기본값으로 둡니다.
- 추적: NFR7.60

### Step 14: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 다음을 기록합니다.
  - 요구사항별 시험과 결과
  - 변경 전 실행 기록
  - 성능 측정값
  - 설계와 다른 점
- [ ] 최신 통합 브랜치를 다시 병합한 뒤 다음을 기록합니다.
  - `./scripts/verify.sh`(격리 값) 종료 코드 0
  - 기준선 키트 세 번 연속: BA1·BA2 매번 PASS, `compare.sh` 회귀 0건
- [ ] `construction/github-tracking.md` U6 행을 갱신합니다.
- 추적: NFR8.20

## 설계와 다른 점

- 없습니다.
- 특성 시험은 구현보다 먼저 커밋합니다(NFR8.19). 이후 각 층은 Testing Contract의 test-after 순서(구현 → 그 층의 시험)를 따릅니다.
- 데이터 모델 층은 스키마 변경이 없어 구현 단계가 비어 있습니다.

## Testing Contract

```json
{
  "version": 1,
  "methodology": "test-after",
  "source": "org",
  "ordering": "implement each applicable testable layer, then write and run that layer's tests.",
  "scope": "feature",
  "test_strategy": "standard",
  "project_type": "brownfield",
  "applicable_notes": [
    {
      "layer": "org",
      "text": "We treat tests as a first-class deliverable in every Bolt. The specific\nmethodology (TDD, BDD, ATDD, or classic test-after) is affirmed at\npractices-discovery and recorded in `team.md` under this heading with explicit\n`Methodology` and `Ordering` fields; Code Generation resolves those fields\nindependently from coverage, tooling, and scope notes.\n\nWhen no posture has been affirmed, our default per scope is:\n- **Methodology**: test-after\n- **Ordering**: implement each applicable testable layer, then write and run\n  that layer's tests.\n- `mvp`, `enterprise`, `feature`, `infra` add an 80% line-coverage\n  floor and CI execution before merge.\n- `bugfix`, `security-patch` add a targeted regression for the specific\n  bug/vulnerability and require the existing suite to remain green.\n- `express` uses the Minimal strategy: requirement-driven unit tests (one per\n  requirement, with a happy-path floor per component); existing tests remain\n  green.\n- `poc`, `refactor`, `workshop`, `classic` add no extra new-test floor and require the\n  existing suite to remain green.\n\nThe active `Test Strategy` still applies in every scope and determines test\nvolume/types. Scope floors are additive; they never reduce or replace the\nselected strategy.\n\nBuild and Test verifies defined coverage floors and affirmed quality targets;\nthey may not be weakened to make a step pass.\n\nAffirm a stricter posture in `team.md` if the team commits to one."
    }
  ],
  "obligations": {
    "strategy": "standard",
    "strategy_volume": [
      "Five to eight tests per component.",
      "Unit tests plus integration tests for key boundaries.",
      "Add E2E, performance, or security tests when requirements demand them."
    ],
    "scope_floor": [
      "Meet an 80% line-coverage floor.",
      "Run the selected tests in CI before merge."
    ],
    "combination_rule": "Apply every selected-strategy obligation and every scope-floor obligation; neither replaces the other, and a targeted scope regression may add the narrowest necessary test type beyond the strategy default."
  },
  "plan_profile": {
    "methodology": "test-after",
    "runner_step": "Verify the existing test runner/configuration and record the exact unit-scoped command.",
    "runner_ready_before_first_test": true,
    "testable_layers": [
      "Data model / database behavior",
      "Repository / data access",
      "Business logic",
      "API / endpoint",
      "Frontend behavior"
    ],
    "steps": [
      "Project structure and production configuration skeleton.",
      "Verify the existing test runner/configuration and record the exact unit-scoped command.",
      "Data model / database behavior - implement.",
      "Data model / database behavior - write and run its tests after implementation.",
      "Repository / data access - implement.",
      "Repository / data access - write and run its tests after implementation.",
      "Business logic - implement.",
      "Business logic - write and run its tests after implementation.",
      "API / endpoint - implement.",
      "API / endpoint - write and run its tests after implementation.",
      "Frontend behavior - implement.",
      "Frontend behavior - write and run its tests after implementation.",
      "Environment/build configuration.",
      "Documentation and traceability."
    ]
  },
  "input_sha256": "sha256:7dbde3ca77e9f7ce143c4de857d93985b0a3faecc6a8bc2dd05119b6dc8d9d3a",
  "contract_sha256": "sha256:66787a58114c62b511e9c2dbcb406550f7e2b1015922959e7cc7e93e3abdde1e"
}
```
