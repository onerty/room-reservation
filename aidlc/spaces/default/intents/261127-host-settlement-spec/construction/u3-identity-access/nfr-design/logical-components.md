# U3 논리 구성: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/`(전체), `construction/u3-identity-access/functional-design/functional-spec.md`, `inception/contract-design/contract-summary.md`(C4, C5)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `IdentityKeyProperties` | yeogi-common `identity.key` | 환경 변수 `IDENTITY_JWT_PRIVATE_KEY_FILE`·`IDENTITY_JWT_KID`·`IDENTITY_JWT_PUBLIC_KEYS_DIR`을 Spring 속성(`yeogi.identity.jwt.*`)으로 받음 | BR3.1, BR3.2 |
| `SigningKeyLoader` | 〃 | 개인 키(PKCS#8 PEM) 1개와 공개 키 디렉터리(`<kid>.pem`)를 시작할 때 한 번 읽음. RSA 2048 미만, kid 형식 오류, 짝 불일치 거부 | NFR6.6, NFR6.10, NFR6.13 |
| `TokenIssuer` | yeogi-common `identity.token` | RS256 서명. `issueAccess(typ, sub, hostId?)`, `issueRefresh(sub)`. `Clock` 주입 | BR2.1, BR2.4, NFR6.1 |
| `TokenVerifier` | 〃 | 공개 키 표로 서명 검증 후 iss·exp(여유 0초)·iat(미래 30초)·typ·필수 클레임 확인. 결과는 `VerifiedToken(typ, sub, hostId, expiresAt)`. 로그아웃은 `expiresAt`으로 블랙리스트 남은 시간을 계산 | BR2.3, NFR6.5, NFR6.18, NFR6.19 |
| `IdentityKeyFailureAnalyzer` | yeogi-common `identity.key` | 키 설정 오류로 시작이 실패할 때 원인과 조치를 안내 | NFR6.13 |
| `HostCredential`, `AdminUser` + 리포지토리 | yeogi-common `identity.account` | JPA 엔티티(entities.md 물리 타입과 같게) | entities.md |
| `AccountLoginService` | yeogi-common `identity.login` | loginId·비밀번호 검사, 더미 비교, 토큰 발급, 로그 한 줄. 호스트·관리자 공용 | BR1.1~BR1.4, NFR6.4, NFR6.16 |
| `HostAuthController` | yeogi-host | `POST /api/v1/host/auth/login` → `AccountLoginService` | C5 |
| `AdminAuthController` | yeogi-admin | `POST /api/v1/admin/auth/login` → `AccountLoginService` | C5 |
| `IdentitySeeder` | yeogi-common `identity.seed` | 시드 변수 확인과 없을 때만 생성. 앱이 정한 계정 종류만 처리(host는 HOST, admin은 ADMIN) | BR5.1, BR5.2, NFR6.12, NFR6.14 |
| 고객 토큰 어댑터 | yeogi-customer `auth`·`security` | 기존 `JwtTokenProvider` 자리를 `TokenIssuer`·`TokenVerifier` 사용으로 교체. `CustomerUserDetailsService`에 user_id 조회 추가 | BR2.2~BR2.4, NFR8.1, NFR8.2 |

## 2. 빈 등록 조건

`@ConditionalOnBean`은 쓰지 않습니다. 네 앱은 컴포넌트 스캔(`scanBasePackages = com.onerty.yeogi`)으로 빈을 등록하기 때문입니다. 이 조건은 자동 구성 클래스에서만 순서가 보장되고, 스캔한 클래스에서는 등록 순서에 따라 결과가 달라집니다.
그래서 키 관련 빈은 모두 `@Configuration` 클래스 하나(`IdentityConfiguration`)의 `@Bean` 메서드로 만들고, 그 클래스 전체에 속성 조건 하나를 겁니다. 속성 조건은 등록 순서와 관계없이 평가됩니다. 구성 요소 클래스에는 `@Component`를 붙이지 않습니다.

| 빈 | 조건 | 결과 |
|---|---|---|
| `IdentityConfiguration` 전체(`SigningKeyLoader`의 결과 `IdentityKeys`, `TokenIssuer`, `TokenVerifier`, `AccountLoginService`) | `@ConditionalOnProperty(yeogi.identity.enabled=true)` | customer·host·admin의 `application.yaml`에 `yeogi.identity.enabled: true`를 둡니다. 이 앱들에서는 개인 키 파일·kid·공개 키 디렉터리 세 변수가 모두 필수입니다. 하나라도 없으면 키 적재에서 `IdentityKeyException`이 나고 시작이 실패합니다. batch와 yeogi-common 자체 테스트 문맥은 값이 없어 이 빈들이 없습니다 |
| `IdentitySeeder` | 별도 `@Configuration` 클래스 `IdentitySeedConfiguration`의 `@Bean`, 조건 `@ConditionalOnProperty(yeogi.identity.seed.account-type)` | host 앱 설정 `HOST`, admin 앱 설정 `ADMIN`. 시드 변수는 실행 환경에서 줍니다. 키 빈이 아니라 리포지토리·`PasswordEncoder`·`PlatformTransactionManager`만 의존하므로 `IdentityConfiguration`과 순서가 얽히지 않습니다 |
| `IdentityKeyFailureAnalyzer` | `META-INF/spring.factories`의 `FailureAnalyzer`로 등록 | `IdentityKeyException`에 반응합니다. 설명에는 어느 변수(`IDENTITY_JWT_PRIVATE_KEY_FILE`, `IDENTITY_JWT_KID`, `IDENTITY_JWT_PUBLIC_KEYS_DIR`)가 왜 틀렸는지를 넣고, 조치로 `scripts/identity/dev-keys.sh`를 안내합니다 |

앱별 설정과 만들어지는 빈:

| 앱 | `yeogi.identity.enabled` | `IDENTITY_JWT_PRIVATE_KEY_FILE` | `IDENTITY_JWT_KID` | `IDENTITY_JWT_PUBLIC_KEYS_DIR` | 시드 종류 | 만들어지는 빈 |
|---|---|---|---|---|---|---|
| customer | true | 필수 | 필수 | 필수 | 없음 | IdentityKeys, TokenIssuer, TokenVerifier, AccountLoginService(쓰지 않음) |
| host | true | 필수 | 필수 | 필수 | HOST | 위 4개 + IdentitySeeder |
| admin | true | 필수 | 필수 | 필수 | ADMIN | 위 4개 + IdentitySeeder |
| batch | 없음 | 쓰지 않음 | 쓰지 않음 | 쓰지 않음 | 없음 | 없음 |

`IdentityKeys`는 개인 키, 발급 kid, 공개 키 표를 한 번에 담는 불변 객체입니다. `TokenIssuer`와 `TokenVerifier`는 같은 `IdentityKeys` 빈을 주입받습니다. 그래서 `TokenVerifier`만 따로 만들어지는 경우는 없습니다.

- **공개 키 디렉터리는 세 앱 모두 필수**입니다. 발급 kid의 공개 키와 개인 키가 짝인지 세 앱 모두 시작할 때 확인합니다(NFR6.6). host·admin이 잘못된 키로 HOST·ADMIN 토큰을 발급하는 일을 시작 시점에 막습니다.
- `TokenVerifier`가 쓰는 공개 키 표는 이 디렉터리를 읽어 `IdentityKeys`가 만듭니다. 그래서 세 앱 모두 `TokenVerifier`가 있지만, 실제로 쓰는 앱은 customer입니다.
- **테스트 키**: 키가 필수가 되므로 customer·host·admin의 기존 `@SpringBootTest`도 키가 필요합니다.
  - 루트 Gradle 작업 `generateTestIdentityKeys`가 `build/test-identity-keys/`에 시험용 키 쌍을 만듭니다(실행 중 생성, 커밋 안 함).
  - 세 앱의 `test` 작업은 이 작업에 의존하고, `yeogi.identity.jwt.*` 시스템 속성을 그 경로로 넘깁니다(Infrastructure Design).

## 3. 실패 영역

| 실패 | 영향 | 처리 |
|---|---|---|
| 키 파일 없음·형식 오류 | 그 앱만 시작 안 함 | 시작 실패, 원인 출력(NFR6.13) |
| DB 장애 중 로그인 | 그 요청 | 500, 로그(NFR6.15). 401로 감추지 않음 |
| 시드 실패 | 그 앱만 시작 안 함 | 트랜잭션 롤백, 시작 실패(NFR6.14) |
| 정산 서비스 공개 키 누락 | 정산 서비스만 시작 안 함 | U8 시작 확인(기존) |

공유 자원은 서명 키 쌍(세 앱 공통, BR3.3)과 기존 MySQL입니다.
