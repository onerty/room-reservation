# U3 CI/CD 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-design/`(logical-components.md 2절, security-design.md), `infrastructure-specification.md`, U1·U2·U8이 만든 `scripts/verify.sh`·`scripts/verify-settlement.sh`·`scripts/baseline/`·`.github/workflows/main.yml`

## 1. 바뀌는 것

| 대상 | 변경 | 근거 |
|---|---|---|
| `yeogi-migration/.../V4__identity_accounts.sql` | `host_credential`, `admin_user` 생성만. 데이터 변경 없음 | entities.md, ADR-009 |
| `yeogi-migration/src/test/.../MigrationTest.java` | 기대값: 실행 수 4→5, 표 수 23→25, 버전 집합에 4, 기준선 후 3→4, 복사 목록에 V4. 두 표의 콜레이션·유일 인덱스·외래 키 확인 테스트 추가 | U2와 같은 이유(고정 기대값) |
| `scripts/verify.sh` `stage_spring` | ① Flyway 이력 기대값에 `4:SQL:1` 추가 ② Hibernate 기준 앱(customer)을 띄우기 전에 `scripts/identity/dev-keys.sh build/verify/identity-keys`로 시험용 키를 만들고 `IDENTITY_JWT_*` 세 변수를 그 앱에 넘김. 다른 줄은 바꾸지 않음 | customer가 키 없이 시작하지 않음(NFR6.13) |
| 새 `scripts/identity/dev-keys.sh <dir> [kid]` | `openssl`로 RSA 2048 키 쌍 생성: `<dir>/<kid>.private.pem`(PKCS#8, 권한 600), `<dir>/public/<kid>.pem`(SPKI). 이미 있으면 그대로 둠. kid 기본값 `dev-1`. 키 내용은 출력하지 않고 변수 세 줄(`IDENTITY_JWT_...=경로`)만 출력 | NFR6.2, 로컬 실행 안내 |
| 루트 `build.gradle` | 작업 `generateTestIdentityKeys`(Gradle 안에서 `java.security.KeyPairGenerator`로 `build/test-identity-keys/`에 키 쌍 생성). customer·host·admin의 `test` 작업이 이 작업에 의존하고 `yeogi.identity.jwt.*` 시스템 속성을 받음 | 기존 `@SpringBootTest`가 키 없이 시작하지 않음(logical-components 2절). 테스트는 수동 준비 없이 실행돼야 함 |
| customer·host·admin `application.yaml` | `yeogi.identity.enabled: true`, `yeogi.identity.jwt.*: ${IDENTITY_JWT_...:}`. host·admin은 `yeogi.identity.seed.account-type`과 시드 변수 자리 표시 | infrastructure-specification.md |
| host·admin `build.gradle` | `spring-security-crypto` 추가 | #16 이슈 댓글 |
| yeogi-common `build.gradle` | `nimbus-jose-jwt` 추가 | tech-stack-decisions.md |
| customer `build.gradle` | `jjwt`, `jaxb-api` 제거 | tech-stack-decisions.md |
| `scripts/baseline/env.sh` | `.env`를 읽은 직후 `unset` `IDENTITY_SEED_*` 다섯 변수, 그다음 `dev-keys.sh "$OUT/identity-keys"`로 키를 만들고 `IDENTITY_JWT_*`를 내보냄(앱 시작 전) | 기준선 앱이 키 없이 시작하지 않음. 사람이 `.env`에 둔 시드 변수가 격리 스키마(없는 Host)에 적용되면 host 앱이 시작 실패하므로 지움. 기준선 시나리오는 고객 흐름만 확인 |
| `scripts/verify.sh` (위 행에 더해) | `.env`를 읽은 직후 `unset` `IDENTITY_SEED_*`(Gradle 테스트와 Hibernate 기준 앱에 새지 않게) | 같은 이유 |
| `scripts/verify-settlement.sh` | pytest 전에 `build/identity-token-fixture/`를 지우고 `./gradlew :yeogi-common:test --rerun --tests '*IdentityTokenFixtureTest'`를 실행한 뒤 `IDENTITY_TOKEN_FIXTURE_DIR`를 내보냄. `--rerun`이 없으면 UP-TO-DATE로 건너뛰어 30분 지난 토큰이 남을 수 있음 | 교차 검증(이슈 #4 완료 조건, 3절) |
| 새 `settlement-service/tests/db/test_identity_token_contract.py` | Java가 발급한 HOST 토큰과 공개 키로 U8 `TokenVerifier`가 통과, REFRESH·CUSTOMER 토큰의 typ 처리 확인. 변수가 없으면 건너뛰지 않고 실패 | 3절 |
| `.github/workflows/main.yml` | 바꾸지 않음. `openssl`은 ubuntu 러너에 있음 | - |

## 2. 기존 단계를 고치는 이유

- U1·U2의 고정 기대값(Flyway 이력, `MigrationTest`)은 새 마이그레이션이 생기면 반드시 바뀝니다. U2와 같은 방식으로, 기대값에 V4만 더합니다.
- `stage_spring`의 Hibernate 기준 앱과 기준선 키트의 앱은 이제 키 없이는 시작하지 않습니다. 그래서 두 곳 모두 앱을 시작하기 전에 시험용 키를 만들고 변수를 넘기는 줄을 추가합니다. 검사 방식은 바꾸지 않습니다.

## 3. 교차 검증: Java가 발급한 호스트 토큰을 정산 서비스가 검증

이슈 #4 완료 조건("발급한 호스트 토큰을 정산 서비스가 검증함")을 실제 두 구현으로 확인합니다.

1. `IdentityTokenFixtureTest`(yeogi-common, Spring 문맥 없음)
   - 실행 중에 키 쌍을 만들고 `TokenIssuer`로 HOST(hostId=7)·CUSTOMER·REFRESH 토큰을 발급합니다.
   - 결과를 루트 `build/identity-token-fixture/`에 씁니다: `public/<kid>.pem`, `host.jwt`, `customer.jwt`, `refresh.jwt`.
   - 토큰은 발급 후 30분 유효하므로 같은 검증 실행 안에서 씁니다.
2. `verify-settlement.sh`가 위 테스트를 실행하고 `IDENTITY_TOKEN_FIXTURE_DIR`를 pytest에 넘깁니다.
3. `test_identity_token_contract.py`가 확인합니다.
   - U8 `TokenVerifier(load_public_keys(dir/public))`가 `host.jwt`를 `Principal(sub, "HOST", 7)`로 받아들입니다.
   - `customer.jwt`는 typ=CUSTOMER로 받아들입니다(관리자 API에서는 403 대상).
   - `refresh.jwt`는 `AuthError`(typ 목록 밖)입니다.

`./scripts/verify.sh`는 `stage_spring` 다음에 `stage_python`을 실행하므로, 전체 실행에서도 같은 순서로 확인합니다.

## 4. 검증 순서 (`./scripts/verify.sh`, 바뀐 부분만)

| 단계 | 이 단위와의 관계 | 실패 조건 |
|---|---|---|
| 파괴적 구문 검사 | V4 포함 | 금지 구문 |
| 신규 설치·Hibernate 기준 비교 | `host_credential`, `admin_user`는 JPA 엔티티가 있으므로 비교 대상입니다(제외 목록에 넣지 않음). 비교는 컬럼 정의뿐 아니라 유일 인덱스·외래 키 이름까지 봅니다. 그래서 엔티티의 `@Table(uniqueConstraints = …name)`, `@JoinColumn(foreignKey = @ForeignKey(name = …))`, `@Column(columnDefinition = …)`에 V4와 같은 이름·정의(`uk_host_credential_login_id`, `uk_host_credential_host`, `fk_host_credential_host`, `uk_admin_user_login_id`, `utf8mb4_bin`)를 씁니다 | 구조 차이 |
| 저장소 비밀 검색 | 이 단위의 테스트(`IdentitySecretScanTest`)가 저장소에 `BEGIN PRIVATE KEY`·`BEGIN RSA PRIVATE KEY`가 든 추적 파일이 없는지 `git ls-files`로 확인 | NFR6.2 |
| 로그인 응답 시간 | 로그인 API 테스트가 성공·실패 응답 시간을 출력하고 10초 초과 시 실패(Gradle `test` 안) | NFR6.9 |
| Flyway 이력 | 1, 1.1, 2, 3, 4 | 불일치 |
| Gradle `test`·`testKst` | 이 단위의 테스트, 고친 `MigrationTest`, 키가 필요한 기존 앱 테스트 | 실패 |
| 변경 Java 줄 커버리지 80% | 이 단위의 Java | 미달 |
| Python 단계 | 교차 검증 테스트 포함 | 실패 |

이 단위 PR(`feature-try-ai-dlc` 대상)은 CI를 거치지 않습니다(#28). 관문은 로컬 `VERIFY_DB_NAME=yeogi_verify_u3 ./scripts/verify.sh` 종료 코드 0과 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) 회귀 0건입니다. 결과 요약은 PR 본문과 `code-summary.md`에 남깁니다.

## 5. 배포와 되돌리기

- **순서**:
  1. 마이그레이션을 실행합니다.
  2. 운영 키 파일과 변수를 세 앱에 넣습니다.
  3. 공개 키를 정산 서비스에 배포합니다.
  4. 앱을 재시작합니다.
- **배포 시점의 영향**: 기존 HS512 고객 토큰은 무효가 되므로 고객은 다시 로그인합니다(NFR8.1).
- **되돌리기**:
  - 이전 버전 앱을 배포하면 HS512 토큰으로 돌아갑니다. 이때 RS256 고객 토큰도 무효가 되므로 고객은 다시 로그인합니다.
  - 표는 남겨 둡니다. 하향 마이그레이션은 만들지 않습니다(파괴적 작업은 사람 승인).
- **키 교체**: security-design.md 7절 순서를 따릅니다.
