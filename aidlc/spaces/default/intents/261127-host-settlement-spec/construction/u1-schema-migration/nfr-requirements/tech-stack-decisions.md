# 기술 스택 결정: U1 u1-schema-migration

> 근거 문서: `inception/requirements-analysis/requirements.md` (FR10.1, NFR8), `inception/contract-design/contract-summary.md` (C1 아웃박스 테이블의 시각 기준), `inception/domain-design/decisions.md` (ADR-009, ADR-015), `inception/units-generation/unit-of-work.md` (U1), `inception/delivery-planning/bolt-plan.md` (B1, 검증 스크립트), `codekb/room-reservation-fork/technology-stack.md`
>
> U1은 단위 종류가 `packaging`이라 Functional Design 산출물이 없습니다. 그래서 bolt-plan이 U1의 Functional Design에 배정한 결정(마이그레이션을 실행할 앱, 세션 UTC 설정)을 이 문서에서 정합니다(`construction/github-tracking.md`의 "구현 단계 실행 기준", 2026-11-28 사람 승인).
>
> 아래 결정은 모두 바꾸기 쉬운 구현 사항이라 합리적 기본값으로 정하고 근거를 남겼습니다(project.md Corrections). U1 Code Generation 계획을 승인할 때 다시 확인할 수 있습니다.

## 현재 상태 (코드에서 확인한 사실)

- Spring 앱은 `yeogi-customer`, `yeogi-host`, `yeogi-admin`, `yeogi-batch` 4개입니다. `yeogi-common`은 공통 엔티티를 가진 라이브러리입니다. 다섯 모듈 모두 `application.yaml`에 `spring.jpa.hibernate.ddl-auto: update`가 있습니다.
- Flyway와 Liquibase는 쓰지 않습니다. 마이그레이션 파일이 없습니다.
- 접속 정보는 환경 변수 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`로 받습니다. batch는 `P6SPY_DB_URL`과 P6Spy 드라이버를 씁니다. `DB_URL`에 시간대 파라미터가 없고, `hibernate.jdbc.time_zone`도 없습니다.
- MySQL은 로컬 `compose.yaml`이 8.4, CI(`.github/workflows/main.yml`)가 8.0입니다.
- 기존 테스트는 컨텍스트 기동 테스트 3개(`common`, `admin`, `customer`)와 `TermServiceTest`이고, 모두 `DB_URL`의 실제 MySQL에 붙습니다.
- CI는 `main`, `dev` 대상 push·PR에서만 돌고, 통합 브랜치 `feature-try-ai-dlc` 대상 PR에서는 돌지 않습니다.

## 결정

| ID | 결정 | 선택 | 근거 |
|---|---|---|---|
| TS-U1-1 | 마이그레이션 도구 | Flyway (Spring Boot 3.4.3 관리 버전) + `flyway-mysql` | ADR-009에서 확정. SQL 파일 기반 |
| TS-U1-2 | 마이그레이션을 실행할 앱 | 새 모듈 `yeogi-migration` 하나만 Flyway를 실행합니다. 웹 서버 없이 마이그레이션을 끝내고 종료하는 Spring Boot 앱입니다. 다른 4개 앱은 Flyway 의존성을 갖지 않습니다. | unit-of-work U1 "한 앱에서만 실행", ADR-009 "소유한 서비스만 실행". 아래 대안 비교 |
| TS-U1-3 | 마이그레이션 파일 위치 | `yeogi-migration/src/main/resources/db/migration/V{n}__{설명}.sql` | 실행 주체와 파일을 한곳에 둡니다. 이후 단위(U2~U7)가 기존 스키마를 바꿀 때 여기에 버전 파일을 추가합니다 |
| TS-U1-4 | 기준선 | `V1__baseline.sql`: 현재 엔티티가 `ddl-auto: update`로 만드는 스키마를 빈 격리 스키마에서 생성한 뒤, 구조만 덤프해 정리한 SQL. 이미 테이블이 있는 기존 DB(개발 DB `yeogi-v2`)는 `baseline-on-migrate`(기준 버전 1)로 V1을 건너뜁니다 | 기존 DB는 데이터를 보존하고, 새 DB는 V1로 같은 구조를 만듭니다. 기존 DB와 V1의 차이는 앱의 검증 모드 기동으로 드러납니다 |
| TS-U1-5 | 자동 스키마 갱신 | 4개 앱과 `yeogi-common`의 `ddl-auto`를 `validate`로 바꿉니다 | FR10.1, ADR-009. bolt-plan B1 완료 조건 |
| TS-U1-6 | DB 세션 시간대 | 모든 Spring 데이터소스(4개 앱, common, migration)에 JDBC 연결 속성 `connectionTimeZone=UTC`, `forceConnectionTimeZoneToSession=true`를 설정 파일로 주고(`spring.datasource.hikari.data-source-properties`), `spring.jpa.properties.hibernate.jdbc.time_zone: UTC`를 설정합니다. `DB_URL` 비밀값은 바꾸지 않습니다 | ADR-015 "적용 위치: U1". 비밀값을 고치지 않고 저장소 설정으로 통일합니다. batch는 P6Spy가 드라이버를 감싸므로, 속성이 실제 드라이버까지 전달되는지 U1 테스트로 확인합니다 |
| TS-U1-7 | 기존 데이터 시각 변환 | `created_at`, `updated_at`, `paid_at`, `canceled_at`을 KST에서 UTC로 바꾸는(9시간 빼기) 일회성 SQL을 `scripts/migration/`에 선택 실행용으로 둡니다. Flyway 버전 파일에는 넣지 않습니다 | ADR-015. 개발·운영 DB에 변환할 데이터가 없어 자동 실행하지 않습니다 |
| TS-U1-8 | MySQL 버전 | 기준선 SQL은 8.0과 8.4 모두에서 동작하는 구문만 씁니다. U1에서 두 버전 모두에 적용·검증한 뒤, CI 서비스 이미지를 로컬과 같은 8.4로 맞춥니다 | bolt-plan "확인할 차이". 8.4는 LTS이고 로컬 기준입니다 |
| TS-U1-9 | 검증 스크립트 | `scripts/verify.sh`를 단계별 함수로 만들고, U1은 단계 1(마이그레이션 적용 → `./gradlew test`)만 채웁니다. 이후 단위는 기존 단계를 고치지 않고 자기 단계를 추가합니다. 아직 없는 단계는 건너뛴다고 한 줄 출력하고, 있는 단계가 환경 부족으로 실행되지 않으면 실패합니다 | bolt-plan "검증 스크립트", 실행 기준(사람 승인 db1d05fc) |
| TS-U1-10 | CI 반영 | CI 테스트 단계를 `./scripts/verify.sh`로 바꾸고, `pull_request` 대상 브랜치에 `feature-try-ai-dlc`를 추가합니다 | bolt-plan "CI 반영(B1·B2)" 중 U1 배정분. 단위 PR이 CI를 거치지 않는 문제를 함께 해결합니다(feature 범위의 "병합 전 CI 실행") |

### TS-U1-2 대안 비교

| 대안 | 장점 | 단점 | 판단 |
|---|---|---|---|
| **A. 전용 모듈 `yeogi-migration` (선택)** | 실행 순서가 분명합니다(마이그레이션 → 앱 기동). 마이그레이션 계정을 앱 계정과 분리하기 쉽습니다(ADR-009 보안 권고). 4개 앱 설정이 같아집니다 | 모듈이 하나 늘고, 앱을 띄우기 전에 마이그레이션을 먼저 실행해야 합니다 | 선택 |
| B. 기존 앱 하나(예: `yeogi-admin`)가 기동할 때 실행 | 모듈을 늘리지 않습니다 | 다른 앱이 먼저 뜨면 검증 모드에서 기동에 실패합니다. 관리자 앱 배포에 스키마 변경이 묶입니다 | 거절 |
| C. Gradle Flyway 플러그인 작업(`flywayMigrate`) | 앱 코드가 필요 없습니다 | 빌드 도구에 DB 접속 정보가 들어가고, 운영에서 실행할 산출물이 없습니다 | 거절 |
| D. 모든 앱이 Flyway를 실행 | 순서 문제가 없습니다 | "한 앱에서만 실행"(unit-of-work U1, ADR-009)과 맞지 않습니다 | 거절 |

## 범위 밖 (U1에서 하지 않음)

- 아웃박스 테이블은 U2가 버전 파일로 추가합니다.
- 정산 전용 스키마와 Alembic은 U8 이후입니다.
- 범위 밖 코드의 `LocalDate.now()`·`YearMonth.now()`(host 숙소 등록, 객실 생성 배치)는 ADR-015에 따라 객실 생성 배치 bugfix(#21)에서 다룹니다.
- CI의 기존 `docker-compose -f docker-compose.yml build` 단계(파일 없음)는 기존 문제라 이번에 고치지 않고 그대로 둡니다.
