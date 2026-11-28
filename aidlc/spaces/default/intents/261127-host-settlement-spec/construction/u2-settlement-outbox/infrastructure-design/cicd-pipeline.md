# U2 CI/CD 설계: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `construction/u2-settlement-outbox/nfr-design/`(security-design.md, logical-components.md), `construction/u2-settlement-outbox/nfr-requirements/`, `construction/u2-settlement-outbox/functional-design/functional-spec.md`, `inception/contract-design/contract-summary.md`(C1, 4절), `inception/domain-design/components.md`(SettlementOutbox), U1이 만든 `scripts/verify.sh`·`scripts/migration/`·`.github/workflows/main.yml`
>
> 이 단위에 배정된 Infrastructure Design 범위는 CI/CD입니다(github-tracking.md 구현 단계 실행 기준). 새 인프라(서버, 큐, 저장소)는 없습니다. 기존 MySQL 스키마에 표 하나와 yeogi-common 라이브러리 코드를 더합니다. 그래서 `infrastructure-specification.md`와 `monitoring-design.md`는 만들지 않습니다.

## 1. 바뀌는 것

| 대상 | 변경 | 근거 |
|---|---|---|
| `yeogi-migration/src/main/resources/db/migration/V3__settlement_event.sql` | 새 파일. `settlement_event` 표 생성만(CREATE TABLE, 인덱스, 검사 제약). 데이터 변경 없음 | ADR-009, 계약 4절, entities.md |
| `yeogi-common` (`com.onerty.yeogi.common.settlement.outbox`) | 라이브러리 코드와 테스트 | logical-components.md |
| `yeogi-common/build.gradle` | `testKst` 작업의 `filter`에 이 단위의 시간대 테스트 클래스 `com.onerty.yeogi.common.settlement.outbox.SettlementEventTimeZoneTest`를 추가 | security-design.md 7절, NFR7.8 |
| `scripts/migration/migration-only-tables.txt` | `settlement_event` 한 줄 추가 | JPA 엔티티가 없어 Hibernate 기준 스키마에 없는 표(tech-stack-decisions.md). U1이 이런 표를 위해 만든 목록 |
| `yeogi-migration/src/test/java/com/onerty/yeogi/migration/MigrationTest.java` | V3를 반영해 기대값을 고침: 신규 설치 실행 수 3→4, 표 수 22→23, 성공 이력 버전 집합 {1, 1.1, 2}→{1, 1.1, 2, 3}(개수 3→4), 기준선 이후 실행 수 2→3, `copyMigrations`가 복사하는 파일 목록에 V3 추가. 검사 방식은 바꾸지 않음. 신규 설치 경로에서 `settlement_event`의 CHECK 제약 2개(집합체 유형, 집합체 ID·스키마 버전)와 유일 인덱스가 생겼는지 확인하는 테스트 1건을 추가 | V3를 추가하면 기존 기대값이 반드시 틀려짐(아래 2절) |
| `scripts/verify.sh` `stage_spring`의 Flyway 이력 기대값 | `1:SQL:1\n1.1:SQL:1\n2:SQL:1`에 `\n3:SQL:1`을, 기존 DB 경로 `1:BASELINE:1\n1.1:SQL:1\n2:SQL:1`에 `\n3:SQL:1`을 덧붙임 | 아래 2절 |
| `.github/workflows/main.yml` | 바꾸지 않음. 워크플로는 `./scripts/verify.sh`를 실행하지만, PR 트리거는 `main`·`dev` 대상뿐입니다. `feature-try-ai-dlc` 대상 단위 PR에서는 CI가 돌지 않습니다(#28 결정). 그래서 **이 단위의 검증 관문은 PR 전에 로컬에서 실행하는 `./scripts/verify.sh`(종료 코드 0)와 기준선 키트**입니다. CI는 통합 브랜치 push 때와 최종 `feature-try-ai-dlc → dev` PR에서 실행됩니다 | U1·U8 CI 설정, project.md 병합 조건 |

## 2. `verify.sh`를 고치는 이유 (기존 단계 변경)

- 원칙은 "이후 단위는 기존 단계를 고치지 않고 자기 단계를 추가한다"입니다(github-tracking.md 단위별 검증과 승인).
- 그런데 U1은 Flyway 이력과 마이그레이션 결과를 정확한 값으로 검사합니다.
  - `stage_spring`: Flyway 이력이 정확히 V1·V1.1·V2인지 검사합니다.
  - `MigrationTest`: 실행 수, 표 수, 버전 집합을 정확한 값으로 검사합니다.
- 그래서 새 마이그레이션을 넣으면 두 검사가 반드시 실패합니다. 새 단계를 추가해 피할 수 없으므로, 두 곳의 기대값에 V3만 반영합니다. 검사 방식과 다른 단계는 바꾸지 않습니다.
- 이 단위는 새 검증 단계를 추가하지 않습니다. Java 테스트는 기존 `./gradlew test`와 `:yeogi-common:testKst`로 실행됩니다.

## 3. 검증 순서 (`./scripts/verify.sh`, 바뀐 부분만 표시)

| 순서 | 단계 | 이 단위와의 관계 | 실패 조건 |
|---|---|---|---|
| 1 | 격리 스키마 생성 | 변화 없음 | - |
| 2 | `check-destructive.sh`(모든 마이그레이션 파일) | V3도 검사됨. DROP·DELETE·TRUNCATE·REPLACE·RENAME·파괴적 ALTER 금지(NFR7.3). UPDATE는 이 검사가 잡지 않아 코드 리뷰로 확인 | 금지 구문 발견 |
| 3 | 신규 설치 경로: `yeogi-migration` 실행 | V3로 `settlement_event` 생성 | 마이그레이션 실패(CHECK 문법 등) |
| 4 | Hibernate 기준 스키마와 비교 | `settlement_event`는 `migration-only-tables.txt`로 제외 | 업무 표 구조 차이 |
| 5 | 기존 DB 경로(기준선 후 마이그레이션)와 `--all-tables` 비교 | 두 경로 모두 V3를 적용하므로 `settlement_event`도 비교됨 | 두 경로의 구조 차이 |
| 6 | Flyway 이력 검사 | 기대값에 V3 포함(2절) | 이력 불일치 |
| 7 | `./gradlew test`(UTC JVM)와 `:yeogi-common:testKst`(Asia/Seoul JVM) | 이 단위의 단위·통합 테스트와 고친 `MigrationTest`. 실제 MySQL 격리 스키마를 씀 | 테스트 실패 |
| 8 | 변경 Java 줄 커버리지 80%(`diff-coverage.py`) | 이 단위의 새 Java 코드가 대상 | 80% 미만 |
| 9 | Python 단계(U8) | 변화 없음 | - |

여러 작업 공간이 동시에 검증할 때는 `VERIFY_DB_NAME=yeogi_verify_u2`로 격리합니다(project.md 다중 에이전트 운영).

**이 단위 PR의 관문**:
- 이 단위 PR(`feature-try-ai-dlc` 대상)은 CI를 거치지 않습니다. 위 1~9단계를 로컬에서 끝까지 통과해야 합니다(`./scripts/verify.sh` 종료 코드 0).
- PR 본문에는 통과 요약을 붙입니다: 종료 코드, 스키마 비교 결과, Gradle 테스트 수·실패 수, `MigrationTest` 결과, 변경 Java 줄 커버리지, 기준선 키트 결과. 요약은 Code Generation 산출물 `code-summary.md`에도 같은 내용으로 남깁니다.

**테스트 데이터 정리**:
- 이 단위의 통합 테스트는 커밋·롤백 동작을 확인해야 하므로, 테스트가 트랜잭션을 직접 열고 닫습니다(`TransactionTemplate`). 테스트 전체를 감싸 롤백하는 `@Transactional`은 쓰지 않습니다.
- 표에는 삭제 경로가 없으므로(NFR7.3), 테스트는 행을 지우지 않습니다. 대신 테스트마다 고유한 집합체 ID(실행마다 다른 큰 무작위 값)를 써서 자기 행만 조회하고 확인합니다. 그래서 `test`와 `testKst`가 같은 스키마를 써도 서로 간섭하지 않습니다.
- 남은 행은 `verify.sh`가 끝날 때 격리 스키마를 지우면서 함께 없어집니다.
- 상태 변경과 사건이 함께 커밋·롤백되는지(NFR7.1)는 이렇게 확인합니다.
  - 같은 트랜잭션에서 기존 JPA 엔티티 한 건(기존 `UtcStorageTest`처럼 `Payment`)을 저장하고 사건을 기록합니다.
  - 롤백 뒤에는 두 행이 모두 없어야 하고, 커밋 뒤에는 두 행이 모두 있어야 합니다.
  - 이때 만든 `payment` 행도 지우지 않습니다. 격리 스키마와 함께 없어집니다.

## 4. 배포와 되돌리기

- **순서**: 마이그레이션(`yeogi-migration`)을 먼저 실행하고, 그 뒤에 앱을 배포합니다. 이 단위만으로는 아직 아무 앱도 사건을 기록하지 않습니다(호출은 U4~U7). 그래서 표가 먼저 생겨도 기존 흐름에 영향이 없습니다.
- **되돌리기**: Flyway는 앞으로만 진행합니다(ADR-009). 되돌려야 하면 라이브러리를 부르는 코드를 배포하지 않거나 이전 버전으로 되돌립니다. 표는 남겨 둡니다. 표를 지우는 하향 마이그레이션은 만들지 않습니다(NFR7.3, 파괴적 작업은 사람 승인 사항).
- **배포 방식**: 기존 앱 배포 방식을 그대로 따릅니다. 운영 국면은 이번 범위에서 제외됐습니다(진행 설정).

## 5. 운영 메모 (NFR7.4, NFR7.6)

| 항목 | 내용 | 이 단위에서 하는 일 |
|---|---|---|
| DB 권한(운영) | 기존 서비스 앱 계정: `settlement_event`에 INSERT·SELECT. 정산 서비스 계정: SELECT만(계약 C1 access) | 목록만 기록. 계정·권한 변경은 사람 승인 사항이라 실행하지 않음. 로컬·검증은 기존 앱 계정 그대로 |
| SQL 로그 | customer·batch의 p6spy는 바인딩 값을 DEBUG 로그에 남깁니다. 운영에서는 p6spy 로그를 끕니다 | 설정을 바꾸지 않음(범위 밖, security-design.md 5절) |
| 비밀값 | 새 비밀값 없음. DB 접속은 기존 `DB_*` 환경 변수 | 없음 |
| 보존 | 표의 행은 삭제하지 않음(NFR5). 정리 작업을 두지 않음 | 없음 |

## 6. 기준선 키트

- 이 단위는 기존 API 동작을 바꾸지 않습니다. 기준선 키트는 회귀 확인용으로 실행합니다(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`).
- 키트의 `start-apps.sh`가 실행하는 Flyway에는 V3가 포함됩니다.
