# 코드 요약: U3 u3-identity-access

## 만든 것

호스트·관리자 계정 표(Flyway V4)와 로그인 API(계약 C5), 세 앱이 같이 쓰는 RS256 토큰 발급·검증기(계약 C4)입니다. 고객 JWT도 공통 발급기로 옮겼습니다.
정산 서비스(U8)의 검증기는 Java가 발급한 HOST 토큰을 받고, REFRESH 토큰은 거부합니다. 이것을 교차 검증 테스트로 확인했습니다.

- 위치: `yeogi-common` 패키지 `com.onerty.yeogi.common.identity`(`key`, `token`, `account`, `login`, `seed`), `yeogi-host`·`yeogi-admin`의 `auth` 패키지, `yeogi-customer`의 인증 코드
- 기술: Java 17, Spring Boot 3.4.3, nimbus-jose-jwt 9.37.3(RS256), Spring Security Crypto의 BCrypt(공통 `PasswordEncoder`, #16), JPA(`ddl-auto=validate`), Flyway

## 파일

### 새로 만듦

- 마이그레이션: `yeogi-migration/src/main/resources/db/migration/V4__identity_accounts.sql`. 생성만 합니다. 표는 `admin_user`, `host_credential`이고 `login_id`는 `utf8mb4_bin`입니다.
- 공통(`yeogi-common/src/main/java/com/onerty/yeogi/common/identity/`):
  - `key`: `SigningKeyLoader`, `IdentityKeys`, `IdentityKeyException`, `IdentityKeyFailureAnalyzer`. 분석기는 `META-INF/spring.factories`에 등록합니다.
  - `token`: `TokenType`, `TokenIssuer`, `TokenVerifier`, `VerifiedToken`, `InvalidTokenException`
  - `account`: `AdminUser`, `HostCredential`, 두 리포지토리
  - `login`: `AccountLoginService`, `LoginRequest`, `TokenResponse`
  - `seed`: `IdentitySeeder`, `IdentitySeedConfiguration`
  - `IdentityConfiguration`(`yeogi.identity.enabled=true`일 때만)
- 로그인 API:
  - `yeogi-host/.../host/auth/HostAuthController.java`(`POST /api/v1/host/auth/login`)
  - `yeogi-admin/.../admin/auth/AdminAuthController.java`(`POST /api/v1/admin/auth/login`)
- 스크립트:
  - `scripts/identity/dev-keys.sh`: 로컬·검증용 키 쌍을 `build/` 아래에 만듭니다.
  - `scripts/migration/post-baseline-entity-tables.txt`
- 테스트: 아래 "테스트와 결과" 표에 있습니다. Python 교차 검증은 `settlement-service/tests/db/test_identity_token_contract.py`입니다.

### 바꿈

- `ErrorType.INVALID_CREDENTIALS`(b0008, 401) 추가
- customer:
  - `JwtTokenProvider`를 공통 발급·검증기 어댑터로 바꿨습니다. HS512 고정 키(`TEMP_SECRET_KEY`)를 제거했습니다.
  - `AuthService`: 갱신은 REFRESH 검증 → 블랙리스트 → `findById`입니다. 로그아웃은 CUSTOMER 검증 후 남은 유효 시간만큼 블랙리스트에 둡니다.
  - `JwtAuthenticationFilter`: CUSTOMER 검증 → `CustomerUserDetailsService.loadUserById`
  - `application.yaml`
- host·admin `application.yaml`: 키 변수와 시드 계정 종류를 넣었습니다.
- 빌드:
  - 루트 `build.gradle`: 테스트용 키를 만드는 `generateTestIdentityKeys` 작업을 추가하고, customer·host·admin 테스트에 키 시스템 속성을 넘깁니다.
  - 각 모듈 `build.gradle`:
    - common: nimbus를 추가했습니다.
    - host·admin: `spring-security-crypto`와 테스트용 nimbus를 추가했습니다.
    - customer: jjwt·jaxb를 제거하고 테스트용 nimbus를 추가했습니다.
- `MigrationTest`: V4 기대값(실행 5, 표 25)과 구조 테스트 2건
- 스크립트:
  - `scripts/verify.sh`:
    - Flyway 이력 기대값에 `4:SQL:1`을 추가했습니다.
    - `.env`를 읽은 직후 `IDENTITY_SEED_*`를 지웁니다.
    - Hibernate 기준 customer 앱에 시험 키를 넘깁니다.
    - 기준선 경로에서는 V1 이후 엔티티 표를 지웁니다.
  - `scripts/baseline/env.sh`: 시드 변수를 지우고 시험 키를 내보냅니다.
  - `scripts/verify-settlement.sh`: pytest 전에 Java 토큰 고정 파일을 새로 만듭니다.

## 주요 구현 결정

- **키는 파일 경로와 kid로만 받음**:
  - 개인 키(PKCS#8)와 공개 키 디렉터리(`<kid>.pem`)는 환경 변수 `IDENTITY_JWT_PRIVATE_KEY_FILE`·`IDENTITY_JWT_KID`·`IDENTITY_JWT_PUBLIC_KEYS_DIR`로 받습니다.
  - 저장소·설정·로그·오류 메시지에 키 내용이 없습니다. 이것은 `IdentitySecretScanTest`와 메시지 테스트로 확인합니다.
  - 테스트 키는 Gradle이 실행 중에 `build/` 아래에 만듭니다.
- **시드 비밀번호도 환경 변수로만 받음**:
  - 변수는 `IDENTITY_SEED_HOST_*`, `IDENTITY_SEED_ADMIN_*`입니다.
  - 해시만 저장하고, 이미 있으면 덮어쓰지 않습니다.
  - 저장은 독립 트랜잭션(`REQUIRES_NEW`)입니다. 동시에 시작해 유일 위반이 나면 다시 조회하고, 계정이 있으면 정상으로 처리합니다.
- **로그인 실패는 모두 같은 401**:
  - 없는 계정, 틀린 비밀번호, 형식 오류, 73바이트 이상, 빈 본문, 깨진 JSON이 모두 같은 응답입니다.
  - 없는 계정에도 더미 해시로 BCrypt 비교를 한 번 합니다.
  - 공통 처리기의 WARN 스택 로그 대신 `identity.login` 한 줄만 남깁니다.
  - DB 오류는 401로 감추지 않고 500입니다.
- **검증 기준은 정산 서비스와 같음**: RS256만 받습니다. kid가 필요하고, iss=yeogi-identity, exp 여유 0초, iat 미래 30초까지, sub 1~64자, HOST의 hostId는 양의 정수입니다. 엔드포인트마다 기대 typ를 따로 확인합니다(필터는 CUSTOMER, 갱신은 REFRESH).
- **고객 sub를 user_id로 바꿈**: 이메일로 사용자를 찾는 토큰 경로가 남지 않습니다(NFR8.2). 응답 DTO(#17)와 경로는 그대로입니다.
- **키 교체**: 공개 키 디렉터리에 이전 kid 파일이 있는 동안 이전 kid 토큰을 계속 검증합니다(갱신 토큰 7일 기준 유지, BR3.2).

## 계획과 다른 점

- **nimbus-jose-jwt 버전 고정**: Spring Boot 3.4.3 의존성 관리에 없어 Spring Security 6.4가 쓰는 9.37.3으로 고정했습니다. 계획은 "Boot 관리 버전"이었습니다.
- **키 설정 클래스 없음**: `IdentityKeyProperties` 클래스 대신 `@Value("${yeogi.identity.jwt.*:}")`로 받습니다. 세 값을 그대로 적재기에 넘기기만 하기 때문입니다.
- **중복 처리 예외**: 시드의 유일 위반은 `DuplicateKeyException` 대신 `DataIntegrityViolationException`을 잡습니다. Hibernate가 MySQL 중복 오류를 이 예외로 바꾸기 때문입니다. 다시 조회해 계정이 없으면 그대로 다시 던지므로, 외래 키 위반은 여전히 시작 실패입니다(`IdentitySeederTest.otherIntegrityViolationStillFails`).
- **리포지토리 메서드 이름**: `findByHostHostId` 대신 `findByHostId`를 씁니다. 엔티티에 `host_id` 읽기 전용 열을 두었기 때문입니다.
- **V4 열 순서**: `host_credential`의 `host_id`를 마지막 열로 두었습니다. Hibernate 기준 스키마(조인 열을 마지막에 둠)와 같게 하려는 것입니다.
- **verify.sh 기준선 경로**:
  - 기존 DB 경로는 Hibernate가 만든 표 위에 Flyway를 baseline으로 적용합니다.
  - 새 엔티티 표(`admin_user`, `host_credential`)가 이미 있으면 V4가 "이미 있음"으로 실패합니다. 실제 기존 DB(`yeogi-v2`, V1 기준선)에는 이 표가 없습니다.
  - 그래서 Flyway를 실행하기 전에 `post-baseline-entity-tables.txt`의 표를 Hibernate 기준 스키마에서 지웁니다. 지우는 곳은 격리 스키마뿐입니다.
  - 엔티티와 V4가 같은지는 그 앞의 첫 비교(신규 Flyway 대 Hibernate)에서 확인하고, V4가 만든 결과는 두 번째 비교(`--all-tables`)에서 확인합니다.
- **기존 고객 테스트**: `AuthServiceLoginTest`·`AuthControllerLoginTest`는 어댑터 메서드 이름이 그대로라 고치지 않아도 통과합니다.
- **시작 테스트 방식**: 키 설정 오류는 명령행 인수로 넘깁니다. `SpringApplicationBuilder.properties()`는 기본값이라, Gradle이 준 시험 키 시스템 속성이 우선하기 때문입니다.

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u3 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 ./scripts/verify.sh`. MySQL 8.4에서 실행했고, 마이그레이션 계정은 이번 검증 실행에만 root를 썼습니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR11.1, BR1.1, C5 | `HostAuthControllerTest.successReturnsContractBodyAndHostToken`(200, `expiresIn` 1800, typ HOST, hostId, sub=자격 증명 id) | 통과 |
| FR11.2, BR1.2, C5 | `AdminAuthControllerTest` 3건(성공 typ ADMIN·hostId 없음, 틀린 비밀번호·대소문자 다름 401, 깨진 JSON 401) | 통과 |
| BR1.3, NFR6.4 | `HostAuthControllerTest.everyFailureIsTheSame401`(8가지 실패 본문이 같은 401·b0008), `AccountLoginServiceTest.unknownAccountAndWrongPasswordFailTheSameWayAndStillCompare` | 통과 |
| BR1.4 | `AccountLoginServiceTest.seventyTwoBytePasswordIsCheckedButSeventyThreeIsNot`, `malformedInputsFailWithoutLookup` | 통과 |
| BR2.1, NFR6.1, C4 | `TokenIssuerTest` 5건(alg·kid, iss·sub·typ·iat·exp=+1800·jti UUIDv4, HOST만 hostId, REFRESH 7일) | 통과 |
| BR2.2~BR2.4, NFR6.5, NFR8.1, NFR8.2 | `CustomerTokenFlowTest` 5건: 로그인 응답 형식(#17)과 RS256·sub=user_id, `/me` 200, 갱신은 REFRESH만(접근 토큰이면 403), 로그아웃은 접근 토큰만(갱신 토큰이면 401), 필터가 REFRESH·HOST·HS512 토큰을 인증하지 않음 | 통과 |
| BR2.3, NFR6.5, NFR6.18 | `TokenVerifierTest` 10건(typ 불일치, none·HS256·HS512, kid 없음·모름, 다른 키, 만료 경계 1799/1800초, iat 미래 29/31초, iss, 필수 클레임, sub 길이, hostId 형식) | 통과 |
| BR3.1, BR3.2, NFR6.2, NFR6.6, NFR6.13 | `SigningKeyLoaderTest` 9건(변수 누락 3종, 없는 파일, PEM 아님, 1024비트, kid 형식, 짝 불일치, 빈 디렉터리, 메시지에 키 내용 없음, 실패 분석기 안내) | 통과 |
| NFR6.13 | `AdminStartupKeysTest` 2건, `HostStartupKeysTest`, `CustomerStartupKeysTest`(키 없이 시작 실패, `IdentityKeyException`). batch는 키 변수 없이 기존 테스트(`BatchTimeZoneTest` 등)가 시작함 | 통과 |
| BR3.2, NFR6.19 | `TokenVerifierTest.previousKidStaysValidWhileItsPublicKeyIsPresent` | 통과 |
| BR3.3, NFR6.11 | `TokenVerifierTest.instancesSharingKeysVerifyEachOther`, 교차 검증(아래) | 통과 |
| NFR6.2 | `IdentitySecretScanTest`(추적·추가 예정 파일에 PEM 개인 키 머리글 0건) | 통과 |
| BR4.1, NFR6.3, NFR6.8 | `IdentitySeederIntegrationTest.createsAdminOnceAndNeverOverwrites`(BCrypt 해시만 저장, 두 번째 실행에 덮어쓰지 않음), `IdentitySeederTest.newAdminIsStoredAsBcryptHash` | 통과 |
| BR4.2, NFR6.8 | `MigrationTest.createsIdentityAccountTablesWithCaseSensitiveLoginIds`, `identityAccountConstraintsAcceptCaseVariantsAndRejectUnknownHost`, `IdentitySeederIntegrationTest.loginIdIsCaseSensitive` | 통과 |
| BR4.3 | `IdentitySeederIntegrationTest.createsHostCredentialForExistingHost`, `unknownHostAndSecondLoginIdForSameHostFail` | 통과 |
| BR5.1, BR5.2, NFR6.12, NFR6.14 | `IdentitySeederTest` 8건(변수 없음 건너뜀, 일부만 실패, 8~72바이트, loginId·host_id 형식, 이미 있음, 동시 생성 중복, 다른 무결성 오류 실패) | 통과 |
| NFR6.7, NFR6.16 | `AccountLoginServiceTest.failureLogsHaveNoPasswordOrLoginId`, `hostLoginIssuesHostTokenWithHostId`(로그 한 줄), `unreadableRequestIsRecordedAsInvalidFormat` | 통과 |
| NFR6.9 | `HostAuthControllerTest`가 출력한 응답 시간: 성공 208ms, 실패 평균 76ms(목표 1초, 실패 조건 10초) | 통과 |
| NFR6.10 | 키는 `IdentityConfiguration`에서 시작할 때 한 번 적재하고, 발급기·검증기는 메모리의 `IdentityKeys`만 씀(코드 리뷰 대상) | 리뷰로 확인 |
| NFR6.15 | `HostLoginDatabaseErrorTest`(DB 오류 → 500) | 통과 |
| NFR6.17 | `IdentityStartupLogTest` 2건(`identity.key loaded kid=... publicKeys=1`, `identity.seed type=ADMIN skipped=true`) | 통과 |
| FR7.1, 이슈 #4 완료 조건 | `test_identity_token_contract.py` 3건: Java HOST 토큰 → `Principal("12","HOST",7)`, CUSTOMER 통과, REFRESH 거부(`bad_typ`). `verify-settlement.sh`가 `IdentityTokenFixtureTest`로 토큰을 새로 만든 뒤 실행 | 통과 |

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값) | **종료 코드 0**. 신규 설치와 기존 DB 기준선 스키마 동등, Java 변경 라인 커버리지 91.2%(361/396), Python 189 통과·커버리지 97.18% |
| Java 테스트 결과 집계(`*/build/test-results/test`) | 82건, 0 실패. U3 관련 클래스는 위 표에 있음 |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`: reset → start-apps → run-scenarios → run-batch → stop-apps) | 28 PASS·7 FAIL, **회귀 0건**. 고객 로그인·갱신·`/me`·로그아웃 항목은 RS256 토큰으로 그대로 통과 |

기준선 비교(`compare.sh`, 이전 문서 판정 대비)에서 바뀐 항목은 모두 이미 머지된 bugfix의 결과입니다: CU3b(#15), CU5b(#16), CA1b(#17), RO3(#20), BA2(#21), RD1(#14). `verification/baseline-existing-features.md`에 이미 반영되어 있고, U3로 바뀐 항목은 없습니다. 그래서 README와 기준선 문서는 고치지 않았습니다.

## 알려진 한계(범위 밖)

- 고객 로그인은 기존처럼 없는 이메일 404, 틀린 비밀번호 401로 구분됩니다(NFR6.4·NFR8.1, 기존 동작 유지).
- 로그인 횟수 제한은 없습니다.
- host 앱의 기존 p6spy·BasicBinder TRACE 로그 설정은 바인딩 값을 남길 수 있습니다(기존 설정, U3에서 바꾸지 않음).
- 배포하면 기존 HS512 고객 토큰이 무효가 되어 고객이 다시 로그인해야 합니다.
- 관리자 비밀번호 변경 경로는 없습니다.
- 코드 리뷰 1차 READY(Minor 4건, `reviews/review-01.md`):
  - 고객 필터가 숫자가 아닌 sub를 받으면 500이 납니다. 현재 발급기는 그런 토큰을 만들지 않습니다.
  - Java 검증기는 소수 iat를 받지만 Python은 정수만 받습니다. 현재 발급기로는 생기지 않습니다.
  - NFR6.10은 테스트 대신 리뷰로 확인했습니다.
  - 이후 단위가 엔티티 표를 추가하면 `post-baseline-entity-tables.txt`에 넣어야 합니다. 빠뜨리면 verify.sh가 "already exists"로 실패하므로 조용히 통과하지는 않습니다.
- 로그아웃한 토큰으로 `/me`가 200인 문제(#18)와 토큰 없는 `/me` 500(#19)은 Bugfix 범위입니다. U3는 바꾸지 않았습니다.
