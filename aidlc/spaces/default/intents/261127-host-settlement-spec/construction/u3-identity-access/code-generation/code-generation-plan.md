# 코드 생성 계획: U3 u3-identity-access

## Summary

- Builds: 호스트·관리자 계정 표(Flyway V4)와 로그인(C5), yeogi-common의 RS256 공통 토큰 발급·검증기(C4), 고객 토큰의 공통 발급기 전환, 환경 변수 시드, Java 발급 토큰을 정산 서비스가 검증하는 교차 테스트
- Touches: `yeogi-common/.../common/identity/`(새 패키지), `yeogi-host`·`yeogi-admin` 로그인 컨트롤러와 설정, `yeogi-customer`의 `auth`·`security`, 새 `V4__identity_accounts.sql`, `MigrationTest`, `scripts/verify.sh`·`verify-settlement.sh`·`baseline/env.sh`, 새 `scripts/identity/dev-keys.sh`, 루트·모듈 `build.gradle`, 앱 `application.yaml`, 새 Python 계약 테스트
- Tests: JUnit 약 60개(DB 없는 단위 약 35개: 키·발급·검증·로그인 서비스·시드 검증·비밀 검색, 실제 MySQL 통합 약 25개: 마이그레이션·시드·로그인 API·고객 흐름), pytest 계약 테스트 3개

## 근거

> 근거 문서: `construction/u3-identity-access/functional-design/`(entities.md, rules.md, functional-spec.md), `nfr-requirements/`(전체), `nfr-design/`(전체), `infrastructure-design/`(infrastructure-specification.md, cicd-pipeline.md), `inception/contract-design/contract-summary.md`(C4, C5), `inception/units-generation/unit-of-work.md`(U3), `inception/requirements-analysis/requirements.md`(FR7.1, FR11.1, FR11.2, NFR6, NFR8)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR6.x·NFR8.x)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치 `feature-4/u3-identity-access`(최신 `origin/feature-try-ai-dlc` `3c63961`, U2·#16·#17·#20·#21 포함).
- 검증 격리: `VERIFY_DB_NAME=yeogi_verify_u3`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
- 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md`)은 바꾸지 않습니다. 개인 키·비밀번호는 저장소에 두지 않습니다(시험용 키는 실행 중 `build/` 아래에 생성).
- 범위 밖: #18(로그아웃 블랙리스트 확인), #19(`/me` 500), 결제·취소 본인 확인 적용(U5).

## 단계

### Step 1: 의존성과 패키지 골격
- [x] `yeogi-common/build.gradle`: `implementation 'com.nimbusds:nimbus-jose-jwt'`(Boot 관리 버전) (tech-stack)
- [x] `yeogi-host/build.gradle`, `yeogi-admin/build.gradle`: `implementation 'org.springframework.security:spring-security-crypto'` (#16)
- [x] `yeogi-customer/build.gradle`: `jjwt`, `jaxb-api` 제거 (tech-stack)
- [x] 패키지 `com.onerty.yeogi.common.identity`의 `key`, `token`, `account`, `login`, `seed` 하위 패키지. `ErrorType.INVALID_CREDENTIALS`(401, "아이디 또는 비밀번호가 올바르지 않습니다") 추가 (security-design 4절)
- 추적: NFR6.1, NFR6.4

### Step 2: 테스트 실행기 준비와 단위 범위 명령 기록
- [x] 루트 `build.gradle`에 작업 `generateTestIdentityKeys`(Gradle 안에서 `KeyPairGenerator` RSA 2048 → `build/test-identity-keys/test-1.private.pem`(PKCS#8), `build/test-identity-keys/public/test-1.pem`). customer·host·admin `test` 작업이 의존하고 시스템 속성 `yeogi.identity.jwt.private-key-file`·`kid=test-1`·`public-keys-dir`를 받음 (cicd-pipeline 1절)
- [x] `./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.identity.*'`가 실행되는지 확인(`unit-test-instructions.md` 1번 명령)
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델과 마이그레이션 - 구현
- [x] 새 `yeogi-migration/src/main/resources/db/migration/V4__identity_accounts.sql`: 생성만(entities.md 물리 타입)
  - 표 `host_credential`: `id` bigint AUTO_INCREMENT PK, `host_id` bigint NOT NULL(UNIQUE `uk_host_credential_host`, FK `fk_host_credential_host` → `host.host_id`), `login_id` varchar(64) COLLATE utf8mb4_bin NOT NULL(UNIQUE `uk_host_credential_login_id`), `password_hash` varchar(100) NOT NULL, `created_at` datetime(6) NOT NULL (BR1.1, BR4.1~BR4.3)
  - 표 `admin_user`: `id` bigint AUTO_INCREMENT PK, `login_id` varchar(64) COLLATE utf8mb4_bin NOT NULL(UNIQUE `uk_admin_user_login_id`), `password_hash` varchar(100) NOT NULL, `created_at` datetime(6) NOT NULL (BR1.2, BR4.1, BR4.2)
- [x] JPA 엔티티 `HostCredential`, `AdminUser`(yeogi-common `identity.account`)와 Spring Data 리포지토리 `HostCredentialRepository`(`findByLoginId`, `findByHostHostId`), `AdminUserRepository`(`findByLoginId`). 컬럼 정의·인덱스·외래 키 이름을 V4와 같게 둠(`@Column(columnDefinition)`, `@Table(uniqueConstraints)`, `@ForeignKey`) (cicd-pipeline 4절)
- [x] `yeogi-migration/src/test/.../MigrationTest.java` 기대값: 실행 수 4→5, 표 수 23→25, 버전 집합에 `'4'`·개수 4→5, 기준선 후 3→4, `copyMigrations`에 V4
- [x] `scripts/verify.sh` `stage_spring` Flyway 이력 기대값 두 개에 `\n4:SQL:1` 추가
- 추적: FR11.1, FR11.2, BR4.1~BR4.3, NFR6.8

### Step 4: 데이터 모델 - 테스트 작성·실행
- [x] `MigrationTest`에 추가: 두 표의 `login_id` 콜레이션이 `utf8mb4_bin`, 유일 인덱스·외래 키 이름, "Admin"과 "admin" 두 행이 모두 저장됨, 없는 host_id 행 거부 (NFR6.8, BR4.2, BR4.3)
- [x] 실행: `./gradlew :yeogi-migration:test`(격리 스키마), `check-destructive.sh`
- 추적: NFR6.8, BR4.2, BR4.3

### Step 5: 키·토큰(데이터 접근이 없는 핵심 구성 요소) - 구현
- [x] `identity.key`: `IdentityKeyProperties`(`yeogi.identity.jwt.*`), `IdentityKeyException`, `SigningKeyLoader`(PKCS#8 개인 키, `<kid>.pem` 공개 키 디렉터리, RSA ≥ 2048, kid 형식 `^[A-Za-z0-9_.-]{1,64}$`, 발급 kid 짝 확인, `*.pem`만 공개 키), 불변 `IdentityKeys`, `IdentityKeyFailureAnalyzer`(+ `META-INF/spring.factories`) (BR3.1~BR3.3, NFR6.2, NFR6.6, NFR6.13)
- [x] `identity.token`: `TokenType`(CUSTOMER, HOST, ADMIN, REFRESH), `TokenIssuer`(`issueAccess`, `issueRefresh`, RS256, C4 클레임, `Clock`), `TokenVerifier`(`verify(token, expectedType)` → `VerifiedToken(type, subject, hostId, expiresAt)`, alg RS256만, kid 표, iss, exp 여유 0초, iat 미래 30초, 필수 클레임, sub 1~64자), `InvalidTokenException` (BR2.1, BR2.4, NFR6.1, NFR6.5, NFR6.18, NFR6.19)
- [x] `IdentityConfiguration`(`@ConditionalOnProperty(yeogi.identity.enabled=true)`): `IdentityKeys`, `TokenIssuer`, `TokenVerifier`, `AccountLoginService` 빈. `Clock` 빈이 없으면 `Clock.systemUTC()` (logical-components 2절)
- 추적: BR2.1, BR2.4, BR3.1~BR3.3, NFR6.1, NFR6.2, NFR6.5, NFR6.6, NFR6.10, NFR6.13, NFR6.18, NFR6.19

### Step 6: 키·토큰 - 테스트 작성·실행 (DB 없음)
- [x] `SigningKeyLoaderTest`: 정상 적재, 변수 누락 3종, 없는 파일, PEM 아님, 1,024비트, 잘못된 kid, 짝 불일치, 이전 kid 공개 키 함께 적재, 메시지에 키 내용 없음 (NFR6.2, NFR6.6, NFR6.13)
- [x] `TokenIssuerTest`: 헤더(alg·kid), 클레임(iss, sub, typ, iat, exp=iat+1800, jti UUID), HOST만 hostId 정수, REFRESH exp=7일, 고정 Clock (NFR6.1, BR2.1, BR2.4)
- [x] `TokenVerifierTest`: 정상, 기대 typ 불일치(REFRESH를 CUSTOMER로), alg none·HS256, kid 없음·모르는 kid, 다른 키 서명, 만료 1초 경과, iat 미래 31초 거부·29초 허용, iss 다름, 필수 클레임 누락, 이전 kid 토큰 통과·이전 kid 파일 제거 시 거부, 기존 HS512 고객 토큰 거부, 두 인스턴스 상호 검증 (NFR6.5, NFR6.11, NFR6.18, NFR6.19)
- [x] `IdentityTokenFixtureTest`: 실행 중 키 쌍으로 HOST(hostId=7)·CUSTOMER·REFRESH 토큰과 공개 키를 루트 `build/identity-token-fixture/`에 씀(교차 검증용) (cicd-pipeline 3절)
- [x] `IdentitySecretScanTest`: `git ls-files`의 추적 파일에 `BEGIN PRIVATE KEY`·`BEGIN RSA PRIVATE KEY`가 없음 (NFR6.2)
- [x] 실행: 단위 명령 1번
- 추적: NFR6.1, NFR6.2, NFR6.5, NFR6.6, NFR6.11, NFR6.13, NFR6.18, NFR6.19

### Step 7: 업무 로직(로그인·시드) - 구현
- [x] `identity.login.AccountLoginService`: `loginHost(loginId, password)`, `loginAdmin(...)` → `TokenResponse(accessToken, expiresIn=1800)`. loginId 형식·비밀번호 null/빈 값·72바이트 초과 검사, 없는 계정에도 `DUMMY_HASH` 비교(시작 시 무작위 값으로 생성), 실패는 `new YeogiException(INVALID_CREDENTIALS, message -> {})`, `identity.login` 로그 한 줄(비밀번호·토큰·loginId 원문 없음), DB 오류는 잡지 않음 (BR1.1~BR1.4, NFR6.4, NFR6.7, NFR6.15, NFR6.16)
- [x] `identity.seed`: `IdentitySeedConfiguration`(`@ConditionalOnProperty(yeogi.identity.seed.account-type)`) → `IdentitySeeder`(`ApplicationRunner`). 변수 전부 없음 → 건너뜀 로그, 일부만 → 시작 실패, 형식(loginId, 비밀번호 8~72바이트, host_id ≥ 1) 검사, 같은 loginId 있음 → `created=false`, 같은 host에 다른 loginId → 시작 실패, Host 없음 → 시작 실패, 저장은 `REQUIRES_NEW` 트랜잭션, `DuplicateKeyException`만 재조회, 로그 한 줄 (BR4.3, BR5.1, BR5.2, NFR6.3, NFR6.12, NFR6.14, NFR6.17)
- 추적: FR11.1, FR11.2, BR1.1~BR1.4, BR4.1, BR4.3, BR5.1, BR5.2, NFR6.3, NFR6.4, NFR6.7, NFR6.12, NFR6.14~NFR6.17

### Step 8: 업무 로직 - 테스트 작성·실행
- [x] `AccountLoginServiceTest`(DB 없음, 리포지토리 대역): 호스트·관리자 성공 토큰 클레임, 없는 계정·틀린 비밀번호·빈 값·형식 오류·73바이트가 모두 같은 예외, 없는 계정에서도 인코더 비교 1회, 실패 시 발급기 호출 없음, 로그에 비밀번호·토큰 없음 (BR1.1~BR1.4, NFR6.4, NFR6.7, NFR6.16)
- [x] `IdentitySeederTest`(DB 없음, 대역): 변수 없음 건너뜀, 일부만 실패, 짧은·긴 비밀번호 실패, 잘못된 loginId 실패, `DuplicateKeyException` 후 재조회로 정상, 외래 키 위반은 실패 (BR5.1, BR5.2, NFR6.12, NFR6.14)
- [x] `IdentitySeederIntegrationTest`(실제 MySQL): 관리자·호스트 시드 생성(해시만 저장, BCrypt 형식), 두 번 실행해도 1건·비밀번호 그대로, 없는 Host 실패·0건, 같은 Host에 다른 loginId 실패 (BR4.3, BR5.1, NFR6.3, NFR6.12, NFR6.14)
- [x] 실행: 단위 명령 1번(DB 없음)과 2번(DB)
- 추적: BR1.1~BR1.4, BR4.3, BR5.1, BR5.2, NFR6.3, NFR6.4, NFR6.7, NFR6.12, NFR6.14, NFR6.16

### Step 9: API·앱 연결 - 구현
- [x] `yeogi-host`: `HostAuthController`(`POST /api/v1/host/auth/login`, `@RequestBody(required = false)`, `HttpMessageNotReadableException` 처리기가 401 공통 오류 응답을 직접 반환), `application.yaml`에 `yeogi.identity.enabled: true`, `yeogi.identity.jwt.*: ${IDENTITY_JWT_...:}`, `yeogi.identity.seed.account-type: HOST`와 시드 변수 자리 표시 (C5, BR1.1, NFR6.4)
- [x] `yeogi-admin`: `AdminAuthController`(`POST /api/v1/admin/auth/login`), 같은 설정(`account-type: ADMIN`) (C5, BR1.2)
- [x] `yeogi-customer`:
  - `JwtTokenProvider`를 공통 발급·검증기의 어댑터로 바꿈: `generateAccessToken`(CUSTOMER, sub=userId), `generateRefreshToken`(REFRESH), `verifyAccess`, `verifyRefresh`. HS512 고정 키 제거
  - `AuthService`: 갱신은 REFRESH 검증 → 블랙리스트 → `findById`. 로그아웃은 CUSTOMER 검증 → `expiresAt − Clock` TTL
  - `JwtAuthenticationFilter`: CUSTOMER 검증 → `CustomerUserDetailsService.loadUserById`
  - `application.yaml`: `yeogi.identity.enabled: true`, `yeogi.identity.jwt.*`
  - 응답 DTO(#17)와 경로는 그대로 (BR2.2~BR2.4, NFR8.1, NFR8.2)
- 추적: FR7.1, FR11.1, FR11.2, BR1.1, BR1.2, BR2.2~BR2.4, NFR6.4, NFR8.1, NFR8.2

### Step 10: API·앱 연결 - 테스트 작성·실행 (실제 MySQL)
- [x] `HostAuthControllerTest`(yeogi-host `@SpringBootTest`+MockMvc): 성공 200 `{accessToken, expiresIn:1800}`과 토큰 클레임(typ HOST, hostId), 틀린 비밀번호·없는 계정·빈 본문·형식이 틀린 JSON·73바이트가 같은 401 본문, 성공·실패 응답 시간 출력(10초 초과 실패) (C5, BR1.1, BR1.3, NFR6.4, NFR6.9)
- [x] `AdminAuthControllerTest`(yeogi-admin): 성공(typ ADMIN, hostId 없음), 401 (C5, BR1.2)
- [x] customer: 기존 `AuthServiceLoginTest`·`AuthControllerLoginTest`를 새 어댑터에 맞춰 고침. `CustomerTokenFlowTest`(`@SpringBootTest`+MockMvc): 로그인 → 응답 형식(#17) → `/me` 200(새 토큰) → 갱신(REFRESH만) → 로그아웃, 갱신에 접근 토큰 거부, 필터가 REFRESH·HOST·이전 HS512 토큰을 인증하지 않음 (BR2.2~BR2.4, NFR6.5, NFR8.1, NFR8.2)
- [x] 앱 시작: host·admin·customer가 키 없이 시작하지 않음(`IdentityKeyException`), batch 문맥은 키 없이 시작 (NFR6.13)
- [x] 실행: 단위 명령 2번
- 추적: FR7.1, FR11.1, FR11.2, NFR6.4, NFR6.5, NFR6.9, NFR6.13, NFR8.1, NFR8.2

### Step 11: 프런트엔드
- 해당 없음(화면 없음).

### Step 12: 환경·빌드 구성
- [x] 새 `scripts/identity/dev-keys.sh <dir> [kid]`: `openssl genpkey`로 RSA 2048, `<dir>/<kid>.private.pem`(PKCS#8, 권한 600), `<dir>/public/<kid>.pem`(SPKI). 이미 있으면 그대로. 키 내용은 출력하지 않고 변수 세 줄만 출력 (NFR6.2)
- [x] `scripts/verify.sh`: `.env`를 읽은 직후 `unset IDENTITY_SEED_*`. `stage_spring`에서 Hibernate 기준 customer 앱을 띄우기 전에 `dev-keys.sh build/verify/identity-keys`로 키를 만들고 `IDENTITY_JWT_*` 세 변수를 넘김 (cicd-pipeline 1·2절)
- [x] `scripts/baseline/env.sh`: `.env`를 읽은 직후 `unset IDENTITY_SEED_*`, `dev-keys.sh "$OUT/identity-keys"`로 만든 키의 `IDENTITY_JWT_*`를 내보냄 (cicd-pipeline 1절)
- [x] `scripts/verify-settlement.sh`: pytest 전에 `build/identity-token-fixture/` 삭제 → `./gradlew :yeogi-common:test --rerun --tests 'com.onerty.yeogi.common.identity.IdentityTokenFixtureTest'` → `IDENTITY_TOKEN_FIXTURE_DIR` 내보냄 (cicd-pipeline 3절)
- [x] 새 `settlement-service/tests/db/test_identity_token_contract.py`: U8 `TokenVerifier`가 `host.jwt` → `Principal(sub, "HOST", 7)`, `customer.jwt` typ CUSTOMER, `refresh.jwt` → `AuthError`. 변수가 없으면 실패 (이슈 #4 완료 조건)
- [x] `.github/workflows/main.yml`은 바꾸지 않음
- 추적: NFR6.1, NFR6.2, NFR6.3, NFR6.13, NFR8.1

### Step 13: 문서와 추적
- [x] `code-summary.md`, `source-manifest.json`, `traceability.json` 작성. 요구사항별 테스트 명령과 결과, 실행하지 않은 테스트와 이유 기록
- [x] `./scripts/verify.sh`(격리 값)와 기준선 키트 결과를 `code-summary.md`에 기록
- [x] `construction/github-tracking.md` U3 행: 브랜치 `feature-4/u3-identity-access`, 상태 "구현 중"

## 설계와 다른 점

- 시드는 마이그레이션이 아니라 앱 시작 시 환경 변수로 만듭니다(rules.md BR5.1). 비밀번호를 커밋에 넣지 않으라는 지시에 따른 것입니다.
- customer의 `JwtTokenProvider` 클래스 이름은 유지하고, 내부만 공통 발급·검증기로 바꿉니다. `AuthService`와 기존 테스트의 변경을 줄이기 위해서입니다.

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
