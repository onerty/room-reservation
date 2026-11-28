# 코드 생성 계획: U5 u5-payment-integrity

## Summary

- Builds:
  - 결제 시도와 확정 결제 분리(결제 시도 표), 금액 불일치는 시도만 기록하고 재결제 허용
  - 결제·취소의 원자적 처리(예약 행 잠금, 한 트랜잭션, 명시적 flush, 409 변환)와 환불 기록
  - 결제 완료·환불 사건(계약 C2), 결제 생성·수정 시각(UTC)
  - 토큰 기반 본인 확인(POST·DELETE `/api/payment`, 401·403 p0002)
  - Flyway V7: 결제 시도 표, 기존 FAILED·PENDING 행 복사, FAILED만 연결 해제(사람 결정 Q1), 열 추가, 남은 PENDING 로그
  - 귀속 스냅샷이 없는 예약 결제 409 r0006(사람 결정 Q2)
- Touches:
  - yeogi-common: `Payment`, `PaymentCancel` 변경, 새 `PaymentAttempt`·`PaymentAttemptResult`, 사건 본문 두 개, `ErrorType` p0002·p0003
  - yeogi-customer: `PaymentService` 다시 씀, `PaymentController`, 새 리포지토리, `ReservationRepository` 잠금 조회, `JwtAuthenticationFilter`·`SecurityConfig`
  - yeogi-migration: V7, `LegacyPaymentCheck`, `MigrationTest`
  - scripts: `verify.sh`(Flyway 이력 7), `migration/post-baseline-entity-tables.txt`·`post-baseline-entity-revert.sql`, `baseline/run-scenarios.sh`(토큰)
  - 끝단 간: `SettlementE2eProducerTest`, `settlement-service/tests/e2e/test_skeleton.py`
  - U9 질의: `source_ingestion/source.py`의 `source_backfill_targets`
- Tests:
  - Java 새 시험 클래스 7개(특성, 흐름, 인증, 동시성, 잠금·교착, 실패 주입, 사건 본문)
  - `MigrationTest`에 V7 데이터 처리 시험
  - 끝단 간 Python 2건, Spring 생산자 시나리오 2개

## 근거

> 근거 문서:
> - `construction/u5-payment-integrity/functional-design/`(entities.md, rules.md, functional-spec.md, functional-design-questions.md)
> - `nfr-requirements/`(전체), `nfr-design/`(전체), `infrastructure-design/`(전체)
> - `inception/contract-design/contract-summary.md`(C2, C3, C6)
> - `inception/requirements-analysis/requirements.md`(FR1, FR2, FR3.1, FR4, FR6, FR7.1, AS7, NFR8)
> - `inception/domain-design/decisions.md`(ADR-008, ADR-009, ADR-010, ADR-012, ADR-015)
> - `inception/delivery-planning/bolt-plan.md`(B4, B6)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치는 `feature-8/u5-payment-integrity`이고, 설계 커밋은 `54e139c`입니다. 구현 전(Step 0)과 PR 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다.
- 격리 값은 다음과 같습니다. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
  - `VERIFY_DB_NAME=yeogi_verify_u5`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`, `BASELINE_REDIS_DB=1`
  - 변경 전 실행은 `yeogi_verify_u5_pre`를 쓰고 끝나면 지웁니다.
- 사람 결정(2026-11-29)
  - Q1은 조건부 A이고 보완 답변은 1번입니다(메시지 7bb0b4ab·3fa2f65e). FAILED만 연결을 끊고, PENDING은 연결을 유지한 채 결제를 막습니다. 원래 ID·이력을 보존하고, 전후 대조와 재결제 멱등을 시험합니다.
  - Q2는 A입니다(r0006).
- 바꾸지 않는 것
  - 미결제 만료 배치(U6 범위). U5는 배치와의 경합을 시험으로만 고정합니다.
  - U4 `ReservationLifecycle` 시그니처
  - 사람의 파일(루트 README 등), DB 계정·권한
  - 기준선 판정이 바뀐 줄은 PR 본문에 적고, README 반영은 Main에 요청합니다.

## 단계

### Step 0: 최신 통합 브랜치 병합
- [ ] `git fetch origin` 뒤 `git merge origin/feature-try-ai-dlc`. 고객 보안 파일 충돌을 확인합니다.

### Step 1: 특성 시험 먼저(커밋 A, 제품 코드 변경 없음)
- [ ] `PaymentCharacterizationTest`(yeogi-customer)를 만듭니다. 지금 동작을 고정합니다.
  - 정상 결제 응답 필드
  - 금액 불일치 400 r0003
  - 이미 결제된 예약 409 r0002
  - 결제 전 취소 400 r0004
  - 재취소
  - 응답 형식
  - 의도해서 바꿀 동작(인증, 재결제, DB 반영)은 시험 안에 "U5에서 바뀜"으로 표시하고, 변경 전에는 지금 값을 단정합니다.
- [ ] 커밋 A를 만들고, 변경 전 실행을 합니다(infrastructure-design cicd-pipeline 2절 4단계, `yeogi_verify_u5_pre`).
- [ ] 갱신한 기준선 키트를 변경 전 앱으로 실행합니다(2.1). 기대는 PY1 PASS, PY2~PY4 FAIL입니다.
- [ ] 커밋 해시·명령·결과를 기록합니다.
- 추적: NFR8.14, NFR8.15, BR6.1

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [ ] 기존 Gradle 시험 구성(`./gradlew :yeogi-customer:test`, `testKst`, `:yeogi-migration:test`)이 새 시험을 잡는지 확인하고, `unit-test-instructions.md`의 명령을 실행해 봅니다.
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델 - 구현
- [ ] V7 `V7__payment_attempt.sql`(infrastructure-specification 1·1.1절)
  - 표 → 인덱스 → 외래 키 순서로 만듭니다.
  - 복사 구간(`-- legacy-copy:begin/end`)과 FAILED 연결 해제를 둡니다.
  - `AFTER`로 열을 추가하고, 기존 값을 UPDATE로 채웁니다.
- [ ] 엔티티를 만들고 고칩니다.
  - `PaymentAttempt`·`PaymentAttemptResult`를 새로 만듭니다(외래 키 이름 `@ForeignKey`, `@Table(indexes)`, `legacy_status` 길이 20).
  - `Payment`에 `createdAt`·`updatedAt`을 더합니다.
  - `PaymentCancel`에 `cancelType`·`createdAt`을 더합니다.
- [ ] `LegacyPaymentCheck`(Flyway `Callback` 빈, `afterMigrate`, 예외는 잡아 로그만)
- [ ] `post-baseline-entity-tables.txt`·`post-baseline-entity-revert.sql`, `verify.sh` Flyway 이력 `7:SQL:1`
- 추적: entities.md, BR4.1, BR4.2, NFR5.5

### Step 4: 데이터 모델 - 테스트 작성·실행
- [ ] `MigrationTest` 기대값을 고칩니다(실행 수, 버전, 표 수 +1).
- [ ] V7 데이터 처리 시험(reliability-design 3절)
  - V6 상태에 FAILED·PENDING·COMPLETED·CANCELED, paid_at NULL 행, 환불 행을 넣고 V7을 적용합니다.
  - (1)~(5)를 확인합니다.
  - 복사 구간을 다시 실행해 (3)을 확인합니다.
  - `LegacyPaymentCheck`를 직접 실행해 WARN 로그를 확인합니다.
- [ ] `verify.sh` 단계 1의 두 스키마 비교를 확인합니다. 차이가 나면 V7·매핑을 고칩니다(1.1절 확인 절차).
- [ ] 실행: 단위 명령(마이그레이션 시험)
- 추적: NFR7.55, BR4.1~BR4.3

### Step 5: 데이터 접근 - 구현
- [ ] `ReservationRepository.findForUpdate`(JPQL `@Lock(PESSIMISTIC_WRITE)`, 예약 행만)
- [ ] `PaymentAttemptRepository`
- [ ] 사건 본문 `PaymentCompletedPayload`·`PaymentRefundedPayload`(계약 C2 필드)
- [ ] `ErrorType` p0002·p0003
- 추적: BR1.2, BR3.2, BR3.3, NFR7.49

### Step 6: 데이터 접근 - 테스트 작성·실행
- [ ] `PaymentEventPayloadTest`(yeogi-common): 직렬화 키 집합이 계약과 같은지, 개인정보가 없는지 확인합니다.
- [ ] 잠금 조회 SQL이 `reservation`에만 `FOR UPDATE`를 거는지 확인합니다(`PaymentLockTimeoutTest` 안).
- [ ] 실행: 단위 명령
- 추적: NFR7.49, BR1.2

### Step 7: 업무 규칙 - 구현
- [ ] `PaymentService`를 다시 씁니다.
  - 결제·취소마다 `@Transactional(READ_COMMITTED)`을 겁니다.
  - 잠금 대기 3초를 설정하고 `finally`에서 복원합니다.
  - 예약 행을 잠근 뒤 판단합니다(BR1.1~BR1.6, BR2.1~BR2.5).
  - Clock 시각 하나(마이크로초)를 씁니다.
  - U4 `markPaid`·`cancelByCustomer`를 부르고, U2 사건 2종을 기록합니다.
  - `try` 끝에서 `flush()`를 부르고, 잠금 실패는 409 l0001, 버전 충돌은 409 l0003으로 바꿉니다.
  - 금액 불일치는 `PayResult`로 돌려줍니다.
  - 결과 로그를 한 줄 남깁니다.
- [ ] 기존 취소의 재고 직접 복구 코드를 지우고 U4 전이 기능으로 바꿉니다.
- 추적: FR1, FR2, FR4, FR6, BR1, BR2, BR3

### Step 8: 업무 규칙 - 테스트 작성·실행
- [ ] `PaymentFlowTest`
  - 결제·취소 정상 경로: DB 상태, 사건 4건(생성 포함 5건)의 순서·본문, UTC 시각 일치(Clock 고정)
  - 금액 불일치: 시도가 커밋되고 400, 그 뒤 재결제 성공, 재전송 409(멱등)
  - p0003(기존 PENDING), r0006(귀속 없음)
  - 응답 형식, 1초 측정, 로그에 금액·사유 없음
- [ ] `PaymentConcurrencyTest`
  - 결제 10건 동시: 1건 성공
  - 취소 동시: 환불 1건, 재고 +1
  - 결제 대 만료 두 방향(순서 고정)
- [ ] `PaymentLockTimeoutTest`
  - 예약 행 대기 409
  - 재고 행 1205 결정적 경로(변경 0건)
  - 교착 불변식
  - 대기 설정 복원
  - flush 시점 버전 충돌 409(500 아님)
- [ ] `PaymentFailureInjectionTest`
  - 결제 3곳, 취소 3곳에서 실패시킵니다.
  - 각 경우 변경이 0건인지 확인합니다.
- [ ] `PaymentCharacterizationTest`를 변경 후 기대(의도한 변경)로 갱신합니다.
- [ ] 실행: 단위 명령(customer 결제 시험), `testKst`
- 추적: NFR7.51~NFR7.54, NFR7.57~NFR7.59, NFR3.14~NFR3.16, NFR3.18, NFR8.12, NFR8.13, NFR8.16

### Step 9: API·보안 - 구현
- [ ] `PaymentController`
  - `@AuthenticationPrincipal`로 회원 ID를 받습니다.
  - 금액 불일치 결과면 커밋된 뒤 400 r0003을 던집니다.
  - 요청 DTO에서 userId를 뺍니다.
  - reason은 255자 이하로 검증합니다.
- [ ] `JwtAuthenticationFilter` 경로에 `/api/payment`를 더합니다. `SecurityConfig`에서 POST·DELETE `/api/payment`를 `authenticated()`로 바꿉니다.
- 추적: FR7.1, C6, BR1.1, BR2.1, BR2.5

### Step 10: API·보안 - 테스트 작성·실행
- [ ] `PaymentAuthorizationTest`
  - POST·DELETE 각각 토큰 없음·만료·위조·로그아웃 토큰 401
  - 다른 고객 403 p0002와 변경 0건
  - 본문 userId 무시
- [ ] 실행: 단위 명령
- 추적: NFR7.46, NFR7.47

### Step 11: 정산 쪽 연결 - 구현과 시험
- [ ] U9 `source_backfill_targets`에 결제 상태 조건을 넣고, 기존 U9 대사 시험이 통과하는지 확인합니다.
- [ ] 끝단 간을 확장합니다(reliability-design 4절).
  - 생산자 R4·R5: 1단계에 실제 결제, 2단계에 R5 실제 취소
  - `fixture.json`을 확장합니다.
  - Python: 원천 거래 확인 → `ingest1.done` 전에 U10 생성·확정 → 2차 수집 뒤 원천 환불과 U10 환불 조정
  - 새 Python 시험 2건
- [ ] 실행: 단위 명령 3번(끝단 간만). `ingest1.done` 전의 U10 처리가 30초 안에 끝나는지 확인합니다.
- 추적: NFR7.56, BR5.1, BR5.2

### Step 12: 프런트엔드
- 해당 없음(화면 없음).

### Step 13: 환경·빌드 구성과 기준선 키트
- [ ] `scripts/baseline/run-scenarios.sh`를 고칩니다.
  - PY1~PY3: 예약한 고객 토큰을 씁니다.
  - PY4: 401과 403 p0002를 모두 확인합니다.
- [ ] `.github/workflows/main.yml`은 바꾸지 않습니다.
- 추적: NFR8.15

### Step 14: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 다음을 기록합니다.
  - 요구사항별 시험과 결과
  - 변경 전 실행 기록
  - 설계와 다른 점
- [ ] 최신 통합 브랜치를 다시 병합한 뒤 다음을 기록합니다.
  - `./scripts/verify.sh`(격리 값) 종료 코드 0
  - 기준선 키트: PY2·PY3·PY4 FAIL→PASS, PY1 유지, 회귀 0건
- [ ] `construction/github-tracking.md` U5 행을 갱신합니다.
- 추적: NFR8.15

## 설계와 다른 점

- 없음. 특성 시험은 구현보다 먼저 커밋합니다(NFR8.14). 이후 각 층은 Testing Contract의 test-after 순서(구현 → 그 층의 시험)를 따릅니다.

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
