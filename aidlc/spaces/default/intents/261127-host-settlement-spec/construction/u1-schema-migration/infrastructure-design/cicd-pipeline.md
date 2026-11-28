# CI/CD 파이프라인: U1 u1-schema-migration

> 근거 문서: `construction/u1-schema-migration/nfr-design/security-design.md` (3~5절, 7절, 9절), `construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md` (TS-U1-8~10), `inception/delivery-planning/bolt-plan.md` (검증 스크립트), `inception/domain-design/components.md`, `inception/contract-design/contract-summary.md`
>
> 배포 파이프라인은 없습니다(운영 국면 범위 밖). U1은 로컬과 CI가 같이 쓰는 검증 명령 `./scripts/verify.sh`와 CI 워크플로 변경을 정합니다.

## 1. `scripts/verify.sh` 구조

- `set -euo pipefail`로 실행합니다. 단계는 `stage_spring`, `stage_python`, `stage_e2e` 함수로 나누고 순서대로 호출합니다.
- U1은 `stage_spring`만 채웁니다. `stage_python`과 `stage_e2e`는 "아직 해당 단위가 없어 건너뜀" 한 줄만 출력합니다.
  - 건너뛰는 조건은 단위 산출물이 없을 때뿐입니다. 예를 들어 `settlement-service/pyproject.toml`이 없으면 건너뜁니다.
  - 산출물이 있는데 실행 환경이 없으면 실패합니다(bolt-plan, 실행 기준).
- 이후 단위는 자기 함수만 채웁니다. 다른 단계의 함수는 고치지 않습니다.

### 단계 1 (`stage_spring`) 순서

| 순서 | 작업 | 실패 조건 |
|---|---|---|
| 1 | 환경 확인: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`가 있는지. 값은 출력하지 않음 | 없음 |
| 2 | 격리 스키마 이름 확인: `VERIFY_DB_NAME`(기본 `yeogi_verify`)이 `yeogi`, `yeogi-v2`, `DB_NAME`이 아닌지 | 같음 |
| 3 | 접속 주소 바꾸기: `DB_URL`과 `P6SPY_DB_URL`의 스키마 경로를 격리 스키마로 바꾼 값을 이 스크립트 안에서만 씀. `P6SPY_DB_URL`이 없으면 `DB_URL`에서 `jdbc:p6spy:mysql://…`로 만듦 | 주소 형식을 읽을 수 없음 |
| 4 | 격리 스키마 다시 만들기(`MIGRATION_DB_*`, 없으면 `DB_*` 계정) | 권한 부족(필요 권한 출력) |
| 5 | 파괴적 구문 검사: `db/migration/*.sql`의 주석을 지우고 문장 단위(`;` 기준)로 합친 뒤 `DROP TABLE`, `DROP DATABASE`, `DROP SCHEMA`, `DROP INDEX`, `DROP COLUMN`, `TRUNCATE`, `DELETE FROM`, `RENAME TABLE`, `ALTER TABLE … DROP`, `ALTER TABLE … RENAME` 검색 | 하나라도 있음 |
| 6 | `yeogi-migration` 실행(격리 스키마) | 종료 코드 0 아님 |
| 7 | 기준선 동등성 비교(`compare-schema.sh`, security-design 3절). 비교 항목에 `COLUMNS.EXTRA`(auto_increment 등), 문자셋·콜레이션을 포함 | 차이 1줄 이상 |
| 8 | `./gradlew test` (격리 스키마 주소로). UTC 저장값 테스트는 JVM 시간대 `Asia/Seoul`, `UTC` 두 번 실행 | 테스트 실패 |
| 9 | 격리 스키마 정리 | 없음 (실패해도 경고만) |

### UTC 저장값 테스트의 입력 (security-design 5절 보완)

- `createdAt`은 감사 필드(`@CreatedDate`)라 직접 넣을 수 없습니다. 그래서 다음 두 방법으로 입력을 고정합니다.
  - (a) 직접 넣을 수 있는 `Payment.paidAt`을 씁니다.
  - (b) 감사 기능의 `DateTimeProvider`를 고정 시각으로 바꾼 테스트 설정을 씁니다.
- 입력은 고정 `Instant`(예: `2026-01-01T00:30:00Z`)에서 `LocalDateTime.ofInstant(instant, ZoneId.systemDefault())`로 만듭니다. 그래야 JVM 시간대와 관계없이 같은 순간을 나타냅니다.
- 판정은 두 가지입니다.
  - 원시 컬럼 값이 두 실행 모두 `2026-01-01 00:30:00`입니다.
  - JPA로 다시 읽은 값이 입력과 같습니다.
- 각 앱 컨텍스트에서 `SELECT @@session.time_zone`도 확인합니다. host 앱은 컨텍스트 기동 테스트가 없어서, U1에서 최소 기동 테스트를 하나 추가합니다.

## 2. CI 워크플로 변경 (`.github/workflows/main.yml`)

| 변경 | 내용 | 근거 |
|---|---|---|
| 트리거 | `pull_request.branches`에 `feature-try-ai-dlc` 추가 | 단위 PR이 CI를 거치게 함(TS-U1-10) |
| MySQL 서비스 | `mysql:8.0` → `mysql:8.4` | TS-U1-8 |
| 테스트 단계 | `./gradlew test` → `./scripts/verify.sh` | bolt-plan "CI 반영" |
| 마지막 단계 | `docker-compose -f docker-compose.yml build` 삭제 | 파일이 없어 항상 실패합니다. 빌드할 서비스도 없습니다. tech-stack-decisions.md의 "기존 문제라 그대로 둔다"는 이 결정으로 바꿉니다(security-design 9절과 일치) |
| 비밀값 | 기존 `secrets.DB_URL` 등 유지. `MIGRATION_DB_*`는 두지 않고 기본값(`DB_*`)을 씀 | NFR6.1 |

`main`, `dev` 트리거와 SonarCloud 워크플로는 바꾸지 않습니다.

## 3. 단계와 확인 지점

| 단계 | 확인 지점 |
|---|---|
| 로컬 `./scripts/verify.sh` | PR을 열기 전 (project.md) |
| MySQL 8.0 임시 컨테이너 검증 | U1 PR을 열기 전 한 번. 결과를 PR 본문에 붙임 |
| 기준선 키트 `scripts/baseline/` | PR을 열기 전. `start-apps.sh`를 마이그레이션 먼저 실행하도록 바꾼 뒤 실행하고 회귀 0건 확인 |
| GitHub Actions | PR에서 자동 실행 |
| 사람 확인 | U1 단위 확인과 PR 머지 |

## 4. 되돌리기

- U1 PR은 문서, 설정, 새 모듈, 스크립트만 바꿉니다. 문제가 있으면 PR 되돌리기(revert)로 원래의 `ddl-auto: update` 상태로 돌아갑니다.
- 개발 DB에는 `flyway_schema_history`와 Spring Batch 메타 테이블만 추가됩니다. 이 둘은 지우지 않아도 기존 앱 동작에 영향이 없습니다.
