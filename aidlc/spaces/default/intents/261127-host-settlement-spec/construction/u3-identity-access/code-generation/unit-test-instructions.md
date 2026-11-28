# 단위 테스트 안내: U3 u3-identity-access

## 테스트 구성

- **실행기**: 기존 JUnit 5와 `spring-boot-starter-test`(AssertJ, Mockito, MockMvc)를 씁니다. Python 쪽은 U8의 pytest를 씁니다.
- **DB 없는 테스트**: 키 적재, 발급, 검증, 로그인 서비스, 시드 검증, 비밀 검색은 Spring 문맥 없이 실행합니다.
- **DB 통합 테스트**: 마이그레이션, 시드, 로그인 API, 고객 토큰 흐름은 실제 MySQL의 격리 스키마가 필요합니다. `DB_URL`이 가리키는 스키마에 V1~V4가 적용돼 있어야 합니다.
- **시험용 RSA 키**
  - DB 없는 테스트는 실행 중에 직접 만듭니다.
  - customer·host·admin의 `@SpringBootTest`는 Gradle 작업 `generateTestIdentityKeys`가 `build/test-identity-keys/`에 만든 키를 시스템 속성으로 받습니다.
  - 키 파일이나 비밀번호가 미리 필요하지 않습니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 테스트(이 단위만):

   ```bash
   ./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.identity.key.*' --tests 'com.onerty.yeogi.common.identity.token.*' --tests 'com.onerty.yeogi.common.identity.login.*' --tests 'com.onerty.yeogi.common.identity.seed.IdentitySeederTest' --tests 'com.onerty.yeogi.common.identity.IdentityTokenFixtureTest' --tests 'com.onerty.yeogi.common.identity.IdentitySecretScanTest'
   ```

2. 이 단위의 전체 테스트: DB, 기존 앱 테스트, 마이그레이션 구조, Python 교차 검증을 포함합니다. `.env` 또는 환경 변수의 `DB_URL`·`DB_USERNAME`·`DB_PASSWORD`(선택: `MIGRATION_DB_*`)를 쓰고, 격리 이름을 줍니다.

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u3 ./scripts/verify.sh
   ```

   이 명령이 하는 일은 다음과 같습니다.
   - 격리 스키마를 만들고 V1~V4를 적용합니다.
   - Hibernate 기준 앱을 시험용 키로 띄웁니다.
   - `./gradlew test`(이 단위의 모든 Java 테스트, `MigrationTest`, customer·host·admin 테스트)와 `testKst`를 실행합니다.
   - 변경 Java 줄 커버리지를 검사합니다.
   - Python 단계(교차 검증 포함)를 실행합니다.
   - 마지막으로 스키마를 지웁니다.

## 커버리지 목표

- `feature` 범위 하한은 변경한 Java 줄 커버리지 80%입니다(`verify.sh`의 `diff-coverage.py --threshold 80`). 2번 명령에서 검사하고, Build and Test가 전체 검증에서 다시 확인합니다.
- 1번 명령만으로는 엔티티·컨트롤러·고객 흐름이 실행되지 않아 80%에 못 미칩니다. 1번 명령에는 하한을 걸지 않습니다.

## 목 객체와 대역

- DB는 통합 테스트에서 대역을 쓰지 않습니다. 콜레이션, 외래 키, 유일 인덱스는 실제 MySQL에서만 확인됩니다.
- 로그인 서비스·시드의 DB 없는 테스트는 Mockito 리포지토리 대역을 씁니다. 실패 시 발급기를 부르지 않는지, 없는 계정에서도 인코더 비교가 일어나는지 확인하는 용도입니다.
- 시각은 고정 `Clock`을 주입합니다. 만료·iat 경계 테스트용입니다.

## 테스트 데이터 관리

- 시드·로그인 통합 테스트는 테스트마다 고유한 loginId(무작위 접미사)를 씁니다. 필요한 Host 행은 테스트가 만듭니다. 행은 지우지 않고, `verify.sh`가 끝날 때 격리 스키마와 함께 지워집니다.
- `MigrationTest`는 테스트마다 자기 임시 스키마를 만들고 지웁니다(기존 방식).
- 교차 검증 고정 파일 `build/identity-token-fixture/`는 `verify-settlement.sh`가 매번 지우고 다시 만듭니다.

## 구성 요소별 테스트 수 (Standard 전략: 구성 요소당 5~8개 이상)

| 구성 요소 | 테스트 파일 | 대략 수 |
|---|---|---|
| 키 적재 | `SigningKeyLoaderTest` | 9 |
| 발급 | `TokenIssuerTest` | 6 |
| 검증 | `TokenVerifierTest` | 13 |
| 로그인 서비스 | `AccountLoginServiceTest` | 8 |
| 시드 | `IdentitySeederTest`, `IdentitySeederIntegrationTest` | 7 + 4 |
| 비밀 검색·교차 고정 파일 | `IdentitySecretScanTest`, `IdentityTokenFixtureTest` | 1 + 1 |
| 호스트·관리자 로그인 API | `HostAuthControllerTest`, `AdminAuthControllerTest` | 6 + 3 |
| 고객 토큰 흐름 | `CustomerTokenFlowTest`, 고친 `AuthServiceLoginTest`·`AuthControllerLoginTest` | 6 + 기존 |
| 앱 시작 | 앱별 시작 테스트 | 4 |
| 마이그레이션 | `MigrationTest`(추가분) | 2 |
| 교차 검증(Python) | `test_identity_token_contract.py` | 3 |
