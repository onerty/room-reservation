# U3 인프라 명세: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-design/`(logical-components.md, security-design.md, reliability-design.md), `construction/u3-identity-access/functional-design/`(entities.md, rules.md), `inception/contract-design/contract-summary.md`(C4 key_distribution), `inception/domain-design/components.md`(IdentityAccess)
>
> 새 서버·외부 서비스는 없습니다. 기존 Spring 앱 세 개(customer, host, admin)에 서명 키 파일과 환경 변수가 더해지고, 기존 MySQL에 표 두 개가 생깁니다. 운영 배포는 이번 범위 밖이라, 운영 값은 "넣는 방법"만 정합니다.

## Deployment

| Facet | Choice | Rationale |
|---|---|---|
| Compute model | 기존 Spring Boot 프로세스(customer 8083, host 8084, admin 8082). 새 프로세스 없음 | U3는 기존 앱에 인증을 더함 |
| Networking | 변화 없음. 로그인은 각 앱의 기존 포트 | C5 경로가 기존 앱에 있음 |
| Storage | MySQL 기존 스키마에 `host_credential`, `admin_user`(Flyway 다음 버전) | entities.md, ADR-009 |
| 서명 키 | 파일: 개인 키 PEM 1개 + 공개 키 디렉터리(`<kid>.pem`). 세 앱이 같은 키 쌍·kid를 씀 | BR3.1~BR3.3 |
| Environments | 로컬·검증·기준선: 실행할 때 `scripts/identity/dev-keys.sh`가 `build/` 아래에 시험용 키를 만듦. 운영: 비밀 파일로 마운트(범위 밖, 방법만 기록) | NFR6.2 |
| IaC | 없음(기존 저장소에 IaC 없음, 운영 국면 범위 밖) | - |
| Resource sizing | 변화 없음 | 로그인 비용은 BCrypt 1회(NFR6.9) |

## Infrastructure Services

| Service | Role | Configuration | Notes |
|---|---|---|---|
| MySQL 8.4(로컬)·8.0.41(검증) | database | `host_credential`, `admin_user` 표. `login_id`는 `utf8mb4_bin` | U1 마이그레이션 체계 |
| Redis | cache | 변화 없음(고객 로그아웃 블랙리스트, 기존) | #18 범위 |
| 키 파일 | secret | 개인 키 파일 권한 600, 공개 키 디렉터리 읽기 전용 | 저장소에 두지 않음 |

## 환경 변수

| 이름 | 앱 | 필수 | 예(로컬) | 용도 |
|---|---|---|---|---|
| `IDENTITY_JWT_PRIVATE_KEY_FILE` | customer, host, admin | 예 | `build/identity-keys/dev-1.private.pem` | 서명 개인 키(PKCS#8 PEM) |
| `IDENTITY_JWT_KID` | customer, host, admin | 예 | `dev-1` | 발급 kid |
| `IDENTITY_JWT_PUBLIC_KEYS_DIR` | customer, host, admin | 예 | `build/identity-keys/public` | `<kid>.pem` 공개 키. 정산 서비스 `SETTLEMENT_JWT_PUBLIC_KEYS_DIR`가 같은 곳을 가리킬 수 있음 |
| `IDENTITY_SEED_HOST_ID`, `IDENTITY_SEED_HOST_LOGIN_ID`, `IDENTITY_SEED_HOST_PASSWORD` | host | 아니요(셋 모두 또는 없음) | 사람이 로컬 `.env`에 둠 | 호스트 시드 |
| `IDENTITY_SEED_ADMIN_LOGIN_ID`, `IDENTITY_SEED_ADMIN_PASSWORD` | admin | 아니요(둘 모두 또는 없음) | 사람이 로컬 `.env`에 둠 | 관리자 시드 |

- 앱의 `application.yaml`에는 `${IDENTITY_JWT_PRIVATE_KEY_FILE:}` 같은 자리 표시만 둡니다. 값과 비밀번호는 넣지 않습니다.
- 개인 키 파일 이름은 `*.pem`이 아니라 `*.private.pem`이고, 공개 키 디렉터리와 다른 곳에 둡니다. 공개 키 디렉터리의 `*.pem`을 모두 공개 키로 읽기 때문입니다(U8과 같은 규칙).
- `.env.sample`과 루트 `.gitignore`는 사람의 파일이라 바꾸지 않습니다. 변수 이름은 단위 기록과 PR 본문에 적고, 시험용 키는 이미 무시되는 `build/` 아래에만 만듭니다.

## Shared Infrastructure

| Shared Resource | Owner Unit | Consumer Units | Access Boundary |
|---|---|---|---|
| 서명 키 쌍(개인 키) | U3 | customer·host·admin 앱 | 발급하는 세 앱만 읽음. 정산 서비스에는 주지 않음 |
| 공개 키 디렉터리 | U3 | customer·host·admin, 정산 서비스(U8~U11) | 읽기 전용. 정산 서비스는 접근 토큰만 검증(C4) |
| `host_credential`, `admin_user` 표 | U3 | U10(관리자 참조, 이후) | 기존 앱 계정이 읽고 씀(로컬은 같은 계정, 운영 권한 분리는 범위 밖) |
