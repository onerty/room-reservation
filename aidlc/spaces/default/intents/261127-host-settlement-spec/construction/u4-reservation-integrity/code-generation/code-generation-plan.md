# 코드 생성 계획: U4 u4-reservation-integrity

## Summary

- Builds:
  - 예약 생성 흐름 수정: 귀속 스냅샷, DB 트랜잭션과 재고 행 잠금, 조건부 차감·배정, 생성 사건
  - 공통 상태 전이 기능(U5·U6용)과 숙박 완료 판단
  - `reservation` 열 3개를 추가하는 Flyway V5
  - 변경 전 특성 테스트
- Touches:
  - yeogi-common: `room`(Reservation 엔티티·열거), 새 `reservation` 패키지, `ErrorType`
  - yeogi-customer: `reservation/ReservationService`, `utils/DistributedLockExecutor`(삭제)
  - yeogi-migration: 새 `V5__reservation_attribution_cancel_type.sql`, `MigrationTest`
  - 스크립트·문서: `scripts/verify.sh`, 새 `scripts/migration/post-baseline-entity-revert.sql`, `scripts/migration/README.md`
- Tests: JUnit 약 40개
  - DB 없는 단위 약 15개: 숙박 완료 판단, 잠금 실패 판정, 전이 규칙
  - 실제 MySQL 통합 약 25개: 특성, 동시성, 잠금 대기·교착, 전이, 마이그레이션

## 근거

> 근거 문서:
> - `construction/u4-reservation-integrity/functional-design/`(entities.md, rules.md, functional-spec.md)
> - `nfr-requirements/`(전체), `nfr-design/`(전체)
> - `infrastructure-design/`(infrastructure-specification.md, cicd-pipeline.md)
> - `inception/contract-design/contract-summary.md`(C2 ReservationStatusChanged, C3)
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR3.2, FR4.1, FR5.1, FR8.1, FR8.2, NFR8)
> - `verification/baseline-existing-features.md`(RS1~RS4)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR7.x·NFR8.x)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치 `feature-5/u4-reservation-integrity`입니다. 최신 `origin/feature-try-ai-dlc`(`de70f57`, U3·#18·#19 포함)를 병합한 상태(`bc0d639`)이고, PR 전에 한 번 더 병합합니다.
- 검증 격리 값은 `VERIFY_DB_NAME=yeogi_verify_u4`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`입니다. 변경 전 실행은 `yeogi_verify_u4_pre`(cicd-pipeline 4절)를 씁니다. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
- 다음은 바꾸지 않습니다.
  - 고객 보안 파일(`JwtAuthenticationFilter`, `SecurityConfig`)과 예약 API의 요청·응답 형식
  - 기존 결제·취소(`PaymentService`)와 만료 배치 코드(U5·U6 범위)
  - 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md`)
- 범위 밖입니다. 결제·취소에서 전이를 부르는 일(U5), 만료 배치 전환(U6), 기존 예약 데이터 보정, 예약 API 인증, checkIn ≥ checkOut 검증(functional-spec 7절).

## 단계

### Step 1: 테스트 실행기 확인과 변경 전 특성 테스트 (커밋 A, 제품 코드 변경 없음)
- [ ] 테스트 지원 클래스 `ReservationTestFixture`(yeogi-customer 테스트)를 만듭니다.
  - 고유 이름으로 호스트·숙소·객실 유형·날짜별 객실 2개·재고 2와 사용자를 SQL로 만듭니다.
  - 테스트마다 서로 다른 날짜를 써서 행이 섞이지 않게 합니다.
- [ ] `ReservationCharacterizationTest`(`@SpringBootTest`+MockMvc, 실제 MySQL)를 만듭니다.
  - RS1(2박): 200, PENDING, 객실 2개 연결, 날짜별 재고 1 감소, 금액 = 2 × 1박 요금, 응답 필드 8개.
  - r0001: 없는 객실 유형이면 404, 메시지, 변화 없음.
  - r0002: AVAILABLE 객실이 없는 날짜면 404, 메시지, 재고 그대로.
  - 근거: NFR8.5, NFR8.7, RS1, RS4
- [ ] `ReservationConcurrencyTest`(실제 MySQL)를 만듭니다.
  - RS2 재현: 객실 2개·재고 2인 날짜에 3건을 `CountDownLatch`로 동시에 보내고, 이를 10회 되풀이합니다. 매번 성공 2건, 객실 연결 2개, 재고 0, 남은 1건은 4xx여야 합니다.
  - RS3: 이어서 같은 날짜에 1건을 보내면 4xx이고, 예약·재고 변화가 없어야 합니다.
  - 근거: NFR8.6, NFR7.11, FR8.1, FR8.2
- [ ] 커밋 A를 만들고 변경 전 실행을 합니다.
  - `yeogi_verify_u4_pre`에서 두 테스트를 실행합니다. 특성 테스트는 통과하고, 동시성 테스트는 실패해야 합니다.
  - 명령, 날짜, 커밋 해시, 결과(10회 중 실패 횟수)를 `code-summary.md`에 기록합니다(cicd-pipeline 4절).
- 추적: NFR8.5, NFR8.6, NFR8.7

### Step 2: 데이터 모델과 마이그레이션 - 구현
- [ ] 새 `V5__reservation_attribution_cancel_type.sql`을 만듭니다(ALTER TABLE ADD만, entities.md 물리 타입).
  - `cancel_type enum('CUSTOMER_CANCEL','UNPAID_EXPIRED') NULL AFTER updated_at`
  - `accommodation_id bigint NULL AFTER version`, `host_id bigint NULL AFTER accommodation_id`
  - 외래 키 `fk_reservation_accommodation` → `accommodation(id)`, `fk_reservation_host` → `host(host_id)`
  - 근거: BR1.1, BR1.3, BR2.1, BR2.2
- [ ] 열거형 `CancelType`(CUSTOMER_CANCEL, UNPAID_EXPIRED)과 `ReservationStatusCause`(CREATED, PAID, CUSTOMER_CANCEL, UNPAID_EXPIRED)를 `yeogi-common room.enums`에 둡니다.
- [ ] `Reservation` 엔티티에 필드를 추가합니다.
  - `accommodation`(`@ManyToOne(LAZY)`, `@JoinColumn(name="accommodation_id", updatable=false, foreignKey=@ForeignKey(name="fk_reservation_accommodation"))`)
  - `host`(같은 방식, `fk_reservation_host`)
  - `cancelType`(`@Enumerated(STRING)`)
  - 열 순서는 Hibernate 기준 스키마와 비교해 맞춥니다(cicd-pipeline 3절). 근거: NFR7.10
- [ ] `ErrorType.ACCOMMODATION_HOST_NOT_FOUND("r0006", CONFLICT, "숙소의 호스트 정보가 없어 예약할 수 없습니다")`를 추가합니다. 근거: BR1.2
- [ ] `MigrationTest` 기대값을 고칩니다.
  - 실행 수 5→6, 버전 집합에 `'5'`, 기준선 후 4→5, `copyMigrations`에 V5
  - 표 수는 25 그대로입니다. `reservation` 제약·인덱스 단언이 있으면 새 외래 키 두 개를 넣습니다.
- [ ] `scripts/verify.sh`를 고칩니다.
  - Flyway 이력 기대값 두 개에 `\n5:SQL:1`을 추가합니다.
  - 기준선 경로에서 표 삭제 뒤 `post-baseline-entity-revert.sql`을 `$hibernate_schema`로 실행합니다.
- [ ] 새 `scripts/migration/post-baseline-entity-revert.sql`을 만듭니다. V5 외래 키 2개 삭제 → 같은 이름 인덱스 삭제 → 열 3개 삭제 순서입니다. `scripts/migration/README.md`에 한 줄 덧붙입니다.
- 추적: FR3.1, FR5.1, BR1.1, BR1.3, BR2.1, BR2.2

### Step 3: 데이터 모델 - 테스트 작성·실행
- [ ] `MigrationTest`에 추가합니다.
  - 새 열 세 개의 타입·빈 값 허용·위치를 확인합니다.
  - 외래 키 이름과 참조 대상을 확인합니다.
  - 없는 숙소 ID를 넣으면 거부되는지 확인합니다.
  - V5를 적용해도 기존 예약 행의 값이 그대로(NULL)인지 확인합니다(BR1.3, BR2.2).
- [ ] 실행합니다. `./gradlew :yeogi-migration:test`(격리 스키마), `check-destructive.sh`
- 추적: BR1.3, BR2.2, NFR7.10

### Step 4: 공통 재고·전이·판단 기능 - 구현
- [ ] `LockFailures.isLockFailure(Throwable)`를 만듭니다. 원인 사슬에서 `SQLException` 오류 번호 1205·1213, SQLState `40001`, Spring `PessimisticLockingFailureException`, JPA `PessimisticLockException`·`LockTimeoutException`을 찾습니다. 근거: security-design 3절, NFR8.4, NFR8.8
- [ ] `ReservationInventory`(`@Component`, `EntityManager`)를 만듭니다.
  - `lockStocks(roomTypeId, dates)`: 날짜 오름차순으로 한 건씩 `find(PESSIMISTIC_WRITE)`합니다. 행이 없거나 stock < 1이면 r0002입니다.
  - `pickAvailableRoom(roomTypeId, date)`: 일반 조회, ID가 가장 작은 객실입니다.
  - `assign(roomId, reservationId)`·`decrement(roomTypeId, date)`: 조건부 벌크 UPDATE이고, 바뀐 행이 1이 아니면 r0002입니다.
  - `release(reservation)`: 재고 행을 날짜 오름차순으로 잠근 뒤 +1하고, 객실을 해제합니다.
  - 근거: BR4.3, BR5.1~BR5.3
- [ ] `ReservationLifecycle`(`@Component`, `@Transactional(propagation=MANDATORY)`)을 만듭니다.
  - `recordCreated(reservation)`, `markPaid`, `cancelByCustomer`, `expireUnpaid`를 둡니다.
  - 허용 전이를 검사하고, 취소 전이에는 취소 유형을 정한 뒤 `release`를 부릅니다.
  - `SettlementEventRecorder.record(RESERVATION_STATUS_CHANGED, RESERVATION, id, clock.instant(), payload)`로 사건을 기록합니다.
  - 본문은 네 필드 record입니다.
  - 근거: BR2.1, BR4.1~BR4.4, NFR7.12, NFR7.20, NFR7.21, NFR7.22
- [ ] `StayCompletionRule`(`@Component`, `Clock`)을 만듭니다. `isStayCompleted(status, checkOut)`은 RESERVED이고 checkOut이 Asia/Seoul 오늘보다 앞이면 참입니다. 근거: BR3.1
- 추적: FR3.1, FR3.2, FR4.1, FR8.1, FR8.2

### Step 5: 공통 기능 - 테스트 작성·실행
- [ ] DB 없는 테스트를 만듭니다.
  - `StayCompletionRuleTest`: KST 자정 직전·직후(체크아웃 당일 23:59:59 KST 거짓, 다음 날 00:00 KST 참), PENDING·CANCELED는 거짓, UTC JVM과 Asia/Seoul JVM에서 같은 결과(`testKst`에 추가)
  - `LockFailuresTest`: 1205·1213·40001, 감싼 예외, 무관한 예외
  - `ReservationStatusChangeTest`: 허용·거부 전이 표, 본문 필드 4개
- [ ] DB 통합 테스트 `ReservationLifecycleIntegrationTest`(yeogi-customer `@SpringBootTest`)를 만듭니다.
  - 각 전이의 상태·취소 유형·사건 1건과 본문을 확인합니다.
  - 취소 전이는 숙박일별 재고 +1, 객실 해제를 확인합니다.
  - 재취소는 거부되고 재고가 두 번 돌아오지 않습니다.
  - 트랜잭션 없이 부르면 예외입니다.
  - 사건 기록이 실패하면 전이가 롤백됩니다.
  - 근거: NFR7.19~NFR7.22
- 추적: FR3.2, FR4.1, NFR7.12, NFR7.19~NFR7.22

### Step 6: 예약 생성 흐름 - 구현
- [ ] `ReservationService.reserveRoom`을 `@Transactional(isolation=READ_COMMITTED)` 하나로 바꿉니다. 순서는 logical-components 1절을 따릅니다.
  - `Session.doWork`로 대기 3초를 설정합니다.
  - 객실 유형·숙소·호스트를 확인합니다(r0001, r0006).
  - `lockStocks` → 날짜별 `pickAvailableRoom` → 사용자 확인 → 스냅샷을 넣어 예약 저장(saveAndFlush) → `assign`·`decrement` → `recordCreated` → flush
  - `finally`에서 `doWork`로 `DEFAULT`를 복원합니다. 복원이 실패하면 원래 예외의 suppressed로 붙이고 Hikari `evictConnection`을 부릅니다.
  - 근거: BR1.1, BR1.2, BR5.1~BR5.4, NFR8.4
- [ ] 잠금 실패를 변환합니다. 메서드 안에서 `RuntimeException`을 잡아 `LockFailures`가 참이면 `YeogiException(LOCK_ACQUISITION_FAILED)`으로 바꾸고, 아니면 그대로 던집니다. 근거: NFR8.8, NFR7.14
- [ ] `reservation.create` 로거로 결과 한 줄을 남깁니다(observability-design 1절). 근거: NFR7.13, NFR7.23
- [ ] `DistributedLockExecutor`를 삭제하고, 예약 생성에서 Redis 잠금을 제거합니다. `RedissonConfig`는 그대로 둡니다. 근거: BR5.5, NFR7.17
- [ ] 응답 DTO와 컨트롤러는 그대로입니다. 근거: NFR8.7
- 추적: FR5.1, FR8.1, FR8.2, FR4.1

### Step 7: 예약 생성 흐름 - 테스트 작성·실행
- [ ] `ReservationCharacterizationTest`(Step 1, 그대로)가 통과해야 합니다.
- [ ] `ReservationConcurrencyTest`(Step 1, 그대로)가 10회 모두 통과해야 합니다.
- [ ] 같은 클래스에 다음을 추가합니다.
  - 동시 10건(재고 2): 성공 2건, 나머지 404·409, 500 없음, 10초 안. 근거: NFR7.18
  - 다른 날짜 예약은 기다리지 않음(1초 안). 근거: NFR7.16
  - 기존 결제 취소 API와 예약 생성을 겹쳐 실행: 200 또는 409, 500 없음, 이중 배정 없음. 근거: NFR7.11, BR5.4
- [ ] `ReservationCreateFlowTest`(실제 MySQL)를 만듭니다.
  - 스냅샷 저장과, 숙소 호스트를 바꾼 뒤에도 그대로인지 확인합니다(FR5.1 Given/Then, NFR7.10).
  - 호스트 없는 숙소는 409 r0006이고 변화가 없습니다.
  - 생성 사건 1건과 본문(previousStatus null, PENDING, CREATED)을 확인합니다.
  - 사건 기록 실패를 주입하면 예약 0건이고 재고·객실이 그대로입니다(NFR7.19).
  - 결과 로그 형식을 확인하고, 로그에 사용자 정보가 없는지 확인합니다(NFR7.13, NFR7.23).
  - 응답 시간을 출력합니다(NFR8.3).
- [ ] `ReservationLockTimeoutTest`(실제 MySQL)를 만듭니다.
  - 대기 초과: 다른 트랜잭션이 재고 행을 잡은 동안 요청하면 3초 남짓 뒤 409 l0001이고 변화가 없습니다. 같은 연결의 세션 값이 기본값으로 돌아왔는지 확인합니다(NFR8.4).
  - 교착: 테스트 트랜잭션이 두 날짜 재고를 반대 순서로 잡아 교착을 만듭니다. 진 쪽 요청은 409이고 변화가 없습니다(NFR8.8).
- [ ] 실행합니다. 단위 명령 2번
- 추적: FR5.1, FR8.1, FR8.2, NFR7.10, NFR7.11, NFR7.13, NFR7.16, NFR7.18, NFR7.19, NFR8.3, NFR8.4, NFR8.8

### Step 8: 프런트엔드
- 해당 없음(화면 없음).

### Step 9: 환경·빌드 구성
- [ ] `yeogi-common/build.gradle`의 `testKst` 필터에 `StayCompletionRuleTest`를 추가합니다.
- [ ] 새 의존성은 없습니다. `.github/workflows/main.yml`은 바꾸지 않습니다.
- [ ] `git diff`로 고객 보안 파일이 바뀌지 않았는지 확인합니다(NFR7.15).
- 추적: NFR7.15, BR3.1

### Step 10: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 요구사항별 테스트 명령과 결과, 변경 전 실행 기록, 실행하지 않은 테스트와 이유를 적습니다.
- [ ] `./scripts/verify.sh`(격리 값)와 기준선 키트 결과(RS2·RS3 FAIL→PASS, 회귀 0건)를 `code-summary.md`에 기록합니다.
- [ ] 기준선 결과가 바뀌면 문서에 반영합니다. 정산 기록 안의 `verification/baseline-existing-features.md` RS2·RS3 판정과, README의 "기존 서비스 기능 검증 현황"이 대상입니다.
  - README는 사람의 파일이라, 바꿀 줄을 PR 본문에 적고 Main에 반영을 요청합니다.
- [ ] `construction/github-tracking.md` U4 행에 브랜치 `feature-5/u4-reservation-integrity`와 상태를 적습니다.
- 추적: NFR8.6

## 설계와 다른 점

- 없음. 테스트를 먼저 커밋하는 순서(커밋 A)는 cicd-pipeline 4절을 따릅니다.
- Step 1은 test-after 순서보다 앞서 테스트를 씁니다. 이것은 바꾸기 전의 기존 코드를 검증하는 특성 테스트입니다(NFR8). 새로 구현하는 층은 아래 Testing Contract의 test-after 순서(구현 → 그 층의 테스트)를 따릅니다.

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
