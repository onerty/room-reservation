# 코드 생성 계획: U1 u1-schema-migration

## Summary

- Builds: Flyway 마이그레이션 전용 모듈 `yeogi-migration`(기준선 V1, 시각 변환 V1_1, Spring Batch 메타 V2), 5개 모듈의 `ddl-auto: validate` 전환과 DB 세션 UTC 설정, JaCoCo와 변경 라인 커버리지 검사, 단계별로 넓히는 `scripts/verify.sh`, 기준선 동등성 비교, CI 변경, 개발 DB `yeogi-v2` 실제 적용
- Touches: `settings.gradle`, `build.gradle`(JaCoCo), `yeogi-migration/`(신규), `yeogi-*/src/main/resources/application.yaml`, `yeogi-common/build.gradle`, 테스트 5개 파일, `scripts/verify.sh`, `scripts/migration/`·`scripts/coverage/`(신규), `scripts/baseline/env.sh`·`start-apps.sh`·`README.md`, `.github/workflows/main.yml`
- Tests: JUnit 통합 테스트 19개(마이그레이션 9, UTC 저장 4, 앱 기동·세션 시간대 4, 배치 2), 셸 자체 테스트 6개, 변경 라인 커버리지 검사 자체 테스트 3개, 기준선 동등성 비교(MySQL 8.0·8.4 각 1회, `yeogi-v2` 1회)
- Adds: 10개 (`flyway_schema_history`, Spring Batch 메타 테이블 9개); see Assumptions

> 근거 문서: `inception/requirements-analysis/requirements.md` (FR10.1, NFR5, NFR6, NFR8), `inception/units-generation/unit-of-work.md` (U1), `inception/contract-design/contract-summary.md` (시각 기준), `inception/domain-design/decisions.md` (ADR-009, ADR-015), `construction/u1-schema-migration/nfr-design/security-design.md`, `construction/u1-schema-migration/infrastructure-design/infrastructure-specification.md`, `construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md`, `construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md`
>
> 사용자 스토리 단계를 실행하지 않았으므로, 각 단계는 요구사항·설계 ID로 추적합니다. 테스트 방식은 Testing Contract(test-after, Standard)를 따릅니다. 커버리지 기준은 아래 "커버리지 기준" 절을 봅니다.

## 사람이 정한 사항 (2026-11-28, 메시지 d16b6cf8)

| 번호 | 결정 | 반영 단계 |
|---|---|---|
| 1 | Java 17 컴파일 문제(하위 모듈에 toolchain 적용, `removeFirst` 교체)는 별도 bugfix로 처리하고, U1 검증의 선행 조건으로 둡니다 | Step 0 |
| 2 | 빌드 대상이 없는 CI 이미지 빌드 단계를 삭제합니다. 배포 환경 구축은 추후 과제로 남깁니다 | Step 13 |
| 3 | 기존 CI 트리거를 유지하고 `feature-try-ai-dlc` 대상 push·pull_request를 추가합니다. Redis 서비스 컨테이너를 추가합니다. 로컬 `compose.yaml`은 유지합니다 | Step 13 |
| 4 | 격리 스키마에서 신규·기존 DB 마이그레이션을 검증한 뒤 `yeogi-v2`에도 실제 적용합니다. 적용 전 `mysqldump` 백업과 V1 동등성 검증을 합니다 | Step 14 |
| 5 | 개발 DB의 변환 대상이 0건인지 확인한 뒤 변환을 생략합니다. 데이터가 있는 DB를 위한 변환은 변환과 완료 기록이 원자적이어야 하고, 새 테이블이나 복잡한 관리 체계를 두지 않습니다 | Step 3(V1_1), Step 14 |
| 6 | 기존 코드는 기준선 대비 신규 회귀 0건, 신규·변경 Java 코드는 변경 라인 커버리지 80%, SQL·셸·설정은 각 특성에 맞는 실행·통합 검증. JaCoCo는 U1에서 도입합니다 | Step 9, "커버리지 기준" |

정산 기능과 무관한 리팩토링은 하지 않습니다.

## 승인 명세와의 대조

| 항목 | 승인 명세 | 이 계획 | 판단 |
|---|---|---|---|
| 마이그레이션 도구와 실행 주체 | ADR-009: Flyway, 소유 서비스만 실행 | `yeogi-migration` 단독 실행 | 일치 |
| 시각 기준 | ADR-015: 저장 UTC, 업무 날짜·기간 KST, 세션 UTC는 U1 | 세션 UTC 설정. `LocalDate` 컬럼과 업무 날짜 계산은 바꾸지 않음 | 일치 |
| 기존 데이터 시각 변환 | ADR-015: "기준선 적용 전에 일회성 스크립트를 실행하거나 데이터를 비웁니다. 이 스크립트는 U1에서 선택 실행용으로 둡니다" | Flyway 버전 파일 V1_1로 둡니다(아래 "시각 변환 방식") | **차이 있음, 결정 필요**: "선택 실행"이 "마이그레이션 때 자동 실행"으로 바뀝니다 |
| MySQL 버전 | bolt-plan: "가능하면 한 버전으로 맞춥니다" | CI를 8.4로 | 일치 |
| 검증 스크립트 | bolt-plan·실행 기준: 단위마다 단계 추가 | `stage_spring`만 채움 | 일치 |
| CI 반영 | bolt-plan: 테스트 단계를 `verify.sh`로(B1·B2) | 같음 + 결정 2·3 | 일치 (추가분은 사람이 결정) |
| 커버리지 | org 기본값: feature 범위 80% 라인 커버리지. 도구의 Testing Contract가 범위별로 고정하고, Code Generation 규칙은 이를 "프로젝트 전체 기준, Build and Test가 전체 테스트로 측정"으로 봄 | 변경 라인 80% | **차이 있음, 결정 필요**: 아래 "커버리지 기준" |

## 시각 변환 방식 (결정 5)

- **변환 파일**: `V1_1__convert_kst_to_utc.sql`
  - DML만 씁니다. 대상 6개 테이블의 시각 컬럼(security-design 6절)에서 9시간을 빼는 `UPDATE`입니다.
  - DDL은 넣지 않습니다. 그래서 Flyway가 이 파일을 한 트랜잭션으로 실행하고, 같은 트랜잭션 안에서 `flyway_schema_history`에 완료를 기록합니다.
  - 그래서 변환과 완료 기록이 함께 성공하거나 함께 취소됩니다. 이미 적용된 DB에는 다시 실행되지 않습니다.
- **DB별 동작**

| DB | 적용 순서 | 결과 |
|---|---|---|
| 새 DB | V1 → V1_1 → V2 | V1_1은 0행 변경 |
| 기존 DB | 기준 버전 1 표시 → V1_1 → V2 | V1_1이 기존 KST 시각을 UTC로 바꿈 |
| `yeogi-v2` | 대상 0건을 먼저 확인한 뒤 적용 | 0행 변경. 사실상 변환 생략 |

- **새 테이블·관리 체계**: 없습니다. Flyway 이력 테이블만 씁니다.
- **원자성 확인**: 마지막 `UPDATE`가 실패하도록 만든 테스트로, 앞선 변경이 남지 않고 이력도 남지 않는지 확인합니다(Step 5).
- **한계**
  - 마이그레이션을 처음 적용하는 시점의 기존 데이터가 KST 벽시계로 저장되어 있다고 가정합니다. 이 가정은 ADR-015가 기록한 사실(로컬 JVM KST)에 근거합니다.
  - UTC JVM으로 데이터를 쌓은 기존 DB는 없습니다. CI는 매번 새 스키마를 씁니다.
- **ADR-015와의 차이**
  - 명세는 "선택 실행용 스크립트"입니다. 선택 실행으로 남기면, 변환과 완료 기록을 한 트랜잭션에 넣을 곳이 Flyway 이력뿐입니다. 결국 같은 방식이 되거나, 새 기록 테이블이 필요합니다.
  - 승인하시면 V1_1로 진행합니다. ADR-015 문서는 바꾸지 않고, 이 차이를 `code-summary.md`에 남깁니다.
- **대안**: 명세 그대로 선택 실행 스크립트(한 트랜잭션 `UPDATE`, 완료 기록 없음)를 두고 README로 1회 실행을 안내합니다. 원자적 완료 기록은 없습니다.

## 커버리지 기준 (결정 6)

### 상위 규칙 확인 결과

- org `## Testing Posture`는 posture를 따로 정하지 않았을 때의 기본값으로 feature 범위에 "80% 라인 커버리지"를 둡니다.
- 바꿀 때는 "더 엄격한 posture는 team.md에 기록"하라고 하고, "Build and Test는 정해진 커버리지 기준을 낮출 수 없다"고 합니다.
- 규칙은 org → team → project 순으로 더해지기만 합니다. 좁은 층이 넓은 층과 충돌하면 받아들여지지 않습니다.
- 도구의 Testing Contract는 범위가 feature이면 "Meet an 80% line-coverage floor"를 코드로 고정합니다(`aidlc-testing-posture.ts`). Code Generation 규칙은 이 기준을 "프로젝트 전체, Build and Test가 전체 테스트로 측정"으로 봅니다.

### 판단

- project.md에 규칙을 써도 프로젝트 전체 80% 기준은 사라지지 않습니다. 변경 라인 80%는 **추가 기준**으로만 기록할 수 있습니다.
- 기존 코드의 커버리지는 80%보다 크게 낮을 것으로 보입니다. 그래서 Build and Test에서 전체 기준 미달로 보고되고, 그때 사람이 판단해야 합니다.
- 이 차이는 이번 계획에서 해결할 수 없어서 보고합니다. project.md는 아직 고치지 않았습니다.
- 승인하시면 project.md `## Testing Posture`에 아래 내용을 추가 규칙으로 기록합니다.
  - 기존 코드: 기준선 대비 신규 회귀 0건
  - 신규·변경 Java 코드: 변경 라인 80%
  - SQL·셸·설정: 각 특성에 맞는 실행·통합 검증
  - 프로젝트 전체 80%: Build and Test에서 측정값만 보고하고, 판단은 사람에게 맡김

### 변경 라인 커버리지 측정 방법

1. **JaCoCo**: 루트 `subprojects`에 `jacoco`를 적용하고 `jacocoTestReport`가 XML을 내게 합니다. 각 모듈의 `test` 뒤에 실행합니다.
2. **변경 라인**: `git merge-base HEAD origin/feature-try-ai-dlc`를 기준으로 `git diff -U0` 결과에서 `*/src/main/java/**/*.java`의 추가·수정 라인 번호를 모읍니다. 기준 브랜치는 `COVERAGE_BASE` 환경 변수로 바꿀 수 있습니다.
3. **판정**: 각 모듈 `build/reports/jacoco/test/jacocoTestReport.xml`의 `<line nr mi ci>`와 맞춥니다.
   - JaCoCo가 실행 가능한 줄로 보지 않는 줄(빈 줄, 주석, 선언만 있는 줄)은 분모에서 뺍니다.
   - 커버된 줄 / 실행 가능한 변경 줄 ≥ 80%이면 통과합니다. 변경 Java 줄이 없으면 "해당 없음"으로 통과합니다.
4. **도구**: `scripts/coverage/diff-coverage.py`. Python 표준 라이브러리만 씁니다. 파일별 결과와 합계를 출력합니다.
5. **실행 위치**
   - `verify.sh`의 `./gradlew test`·`jacocoTestReport` 다음에 별도 명령으로 실행합니다.
   - CI도 `verify.sh`로 같은 검사를 합니다. CI에서 merge-base를 계산하려면 `actions/checkout`의 `fetch-depth: 0`이 필요해 함께 바꿉니다.
6. **SQL·셸·설정 검증**
   - SQL: 마이그레이션 테스트, 동등성 비교, 파괴적 구문 검사
   - 셸: 자체 테스트 스크립트
   - 설정: 앱 기동·세션 시간대 테스트

## 구현 단계

- [x] **Step 0. 선행 조건: Java 17 컴파일 bugfix** (결정 1)
  - U1과 별도인 bugfix 이슈와 `bugfix-<이슈번호>/java17-build` 브랜치(`feature-try-ai-dlc` 기준)에서 처리합니다.
  - 범위는 두 가지뿐입니다.
    - (1) 루트 `build.gradle`의 `subprojects`에 `java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }`를 적용합니다.
    - (2) `RoomGenerationJobConfig.java`의 `List.removeFirst()` 3곳을 Java 17 API(`remove(0)`)로 바꿉니다.
  - 그 밖의 변경은 하지 않습니다. 같은 파일의 Stream 재사용 오류는 #21의 범위입니다.
  - 확인 방법
    - Gradle을 JDK 17로 실행해 `./gradlew build -x test`가 통과해야 합니다.
    - 기존 테스트와 기준선 키트에서 회귀 0건이어야 합니다.
    - bugfix 브랜치에서는 정산 작업 기록을 바꾸지 않습니다(project.md).
  - PR 머지는 사람이 합니다. 머지 후 U1 브랜치를 최신 `origin/feature-try-ai-dlc` 위로 옮긴 뒤 Step 15 검증을 합니다.
  - U1 구현(Step 1~13)은 머지 전에 진행할 수 있습니다.
- [x] **Step 1. 모듈 골격** (TS-U1-2, security-design 1절)
  - `settings.gradle`에 `include 'yeogi-migration'`을 추가합니다.
  - `yeogi-migration/build.gradle`
    - `org.flywaydb:flyway-core`, `org.flywaydb:flyway-mysql`(Boot 3.4.3 관리 버전 10.20.1)을 넣습니다.
    - 루트 `subprojects`가 web·JPA를 공통으로 넣으므로, 설정에서 웹 서버와 JPA 스키마 생성을 끕니다.
  - `MigrationApplication.java`
    - `static int run(String[] args)`가 컨텍스트를 기동해 Flyway를 실행하고 종료 코드를 돌려줍니다.
    - `main`은 `System.exit(run(args))`만 호출합니다. 실패하면 0이 아닌 코드로 끝납니다.
  - `yeogi-migration/src/main/resources/application.yaml`
    - `web-application-type: none`, `jpa.hibernate.ddl-auto: none`
    - Flyway: `locations: classpath:db/migration`, `baseline-on-migrate: true`, `baseline-version: 1`, `validate-on-migrate: true`, `clean-disabled: true`, `out-of-order: false`
    - 계정: `${MIGRATION_DB_USERNAME:${DB_USERNAME}}`, 비밀번호 `${MIGRATION_DB_PASSWORD:${DB_PASSWORD}}`
    - UTC 연결 속성(Step 4와 같음)
- [x] **Step 2. 테스트 실행 확인**: 기존 `./gradlew :yeogi-common:test`가 격리 스키마에서 실행되는지 확인하고, 단위 범위 명령을 `unit-test-instructions.md`대로 씁니다.
- [x] **Step 3. 마이그레이션 파일** (FR10.1, TS-U1-4, security-design 2절, 결정 5)
  - `V1__baseline.sql`: 기존 개발 DB `yeogi-v2`에서 읽기 전용으로 추출한 13개 테이블의 구조입니다. 2026-11-28 승인에 따라 기존 컬럼 순서 및 복합 키·인덱스의 컬럼 순서를 보존합니다.
    - 테이블: `accommodation`, `actual_room`, `agreement`, `host`, `nickname`, `payment`, `payment_cancel`, `reservation`, `room`, `room_type`, `room_type_stock`, `terms`, `users`
    - 생성 명령: `mysqldump --no-data --skip-add-drop-table --skip-comments --compact`. `AUTO_INCREMENT=` 값은 지웁니다.
    - 생성 절차는 `scripts/migration/README.md`에 남깁니다.
  - `V1_1__convert_kst_to_utc.sql`: DML만 씁니다. 대상 컬럼은 `users`, `terms`, `reservation`, `agreement`의 `created_at`·`updated_at`, `payment.paid_at`, `payment_cancel.canceled_at`입니다.
  - `V2__spring_batch_metadata.sql`
    - Spring Batch 5.2.1 `schema-mysql.sql`의 9개 테이블을 `CREATE TABLE IF NOT EXISTS`로 바꿔 넣습니다.
    - 시퀀스 행 삽입은 원본의 `WHERE NOT EXISTS` 형태를 그대로 씁니다.
    - 기존 메타데이터가 있으면 건드리지 않습니다. 앱 설정의 `spring.batch.jdbc.initialize-schema: never`는 유지합니다.
- [x] **Step 4. 앱 설정 변경** (FR10.1, TS-U1-5, TS-U1-6, ADR-015)
  - `yeogi-customer`, `yeogi-host`, `yeogi-admin`, `yeogi-batch`, `yeogi-common`의 `application.yaml`을 고칩니다.
    - `ddl-auto: update` → `validate`
    - `spring.datasource.hikari.data-source-properties`: `connectionTimeZone: UTC`, `forceConnectionTimeZoneToSession: true`
    - `spring.jpa.properties.hibernate.jdbc.time_zone: UTC`
  - 그 밖의 설정과 `spy.properties`는 바꾸지 않습니다.
- [x] **Step 5. 마이그레이션 테스트 작성·실행** (NFR8.1, NFR8.2, NFR5.1, 결정 5) — `yeogi-migration/src/test/java/com/onerty/yeogi/migration/MigrationTest.java`. 테스트마다 격리 스키마 `<VERIFY_DB_NAME>_t<n>`을 만들고 끝나면 지웁니다.
  1. 빈 스키마에 적용하면 V1·V1_1·V2가 성공으로 기록되고 테이블 22개가 생깁니다.
  2. 같은 스키마에 다시 실행해도 적용 0건이고 변화가 없습니다.
  3. 기존 DB 경로: 테이블과 행을 먼저 만든 스키마에 실행하면 기준 버전 1이 기록되고, 시각 외 값과 행 수가 그대로이며, V2가 성공합니다.
  4. 기존 DB 시각 변환: KST로 넣은 `2026-01-01 09:30:00`이 `2026-01-01 00:30:00`이 되고, 다시 실행해도 더 바뀌지 않습니다.
  5. 원자성: V1_1 마지막 문장이 실패하도록 바꾼 위치로 실행하면 앞선 변경이 남지 않고 V1_1 성공 기록도 없습니다.
  6. 기존 DB에 Spring Batch 메타 테이블과 행이 이미 있어도 V2가 성공하고, 행이 그대로입니다.
  7. 오류: 적용된 버전 파일의 내용을 바꾼 위치로 다시 실행하면 체크섬 검증으로 실패합니다.
  8. 오류: `clean()` 호출이 거부됩니다.
  9. `MigrationApplication.run`: 정상 실행은 0을, 접속 실패는 0이 아닌 값을 돌려줍니다.
- [x] **Step 6. UTC 저장값 테스트 작성·실행** (NFR8.3, cicd-pipeline 1절)
  - `yeogi-common/src/test/java/com/onerty/yeogi/common/UtcStorageTest.java`를 둡니다.
    - 입력: `Payment.paidAt`에 고정 `Instant 2026-01-01T00:30:00Z`를 `LocalDateTime.ofInstant(instant, ZoneId.systemDefault())`로 바꿔 넣습니다.
    - 판정: `JdbcTemplate`으로 읽은 원시 값이 `2026-01-01 00:30:00`이고, JPA로 다시 읽은 값이 입력과 같습니다.
    - 경계 테스트: KST 자정 직전·직후(`2025-12-31T14:59:59Z`, `15:00:00Z`)와 마이크로초 값도 확인합니다.
  - `yeogi-common/build.gradle`
    - 기본 `test`는 `-Duser.timezone=UTC`로 실행합니다.
    - `testKst` 작업을 따로 등록해 `UtcStorageTest`만 `-Duser.timezone=Asia/Seoul`로 실행하고, `check`가 `testKst`에 의존하게 합니다.
- [x] **Step 7. 앱 기동·세션 시간대 테스트 작성·실행** (NFR8.1, NFR8.3)
  - 기존 컨텍스트 테스트(common, admin, customer)에 `SELECT @@session.time_zone` 확인을 하나씩 추가합니다.
  - host에 `YeogiHostApplicationTests`를 새로 만듭니다.
  - 오류 경우: 기준선 없는 빈 스키마에서 `validate`로 기동하면 실패해야 합니다(common 1개).
  - batch: `yeogi-batch/src/test/java/com/onerty/yeogi/batch/BatchTimeZoneTest.java`에 P6Spy 경유 세션 시간대와 원시 저장값 테스트 2개를 둡니다.
    - 연결 속성이 실제 드라이버까지 전달되지 않으면 `P6SPY_DB_URL`에 `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`를 붙이는 방식으로 바꿉니다. 바꾸게 되면 `code-summary.md`에 남깁니다.
- [x] **Step 8. 파괴적 구문 검사** (NFR5.1)
  - `scripts/migration/check-destructive.sh`: 주석을 지우고 `;` 기준 문장으로 합친 뒤 검사합니다.
  - 검사 대상: `DROP TABLE|DATABASE|SCHEMA|INDEX|COLUMN`, `TRUNCATE`, `DELETE FROM`, `REPLACE INTO`, `RENAME TABLE`, `ALTER TABLE … DROP|RENAME|MODIFY|CHANGE`
  - `UPDATE`는 V1_1에 필요해 허용합니다.
  - `scripts/migration/test-check-destructive.sh`: 픽스처 6개(통과 2, 검출 3, 주석 안의 구문 무시 1)로 확인합니다.
- [x] **Step 9. JaCoCo와 변경 라인 커버리지** (결정 6)
  - 루트 `build.gradle`의 `subprojects`에 `jacoco`를 적용하고, `jacocoTestReport`가 XML을 내도록 설정합니다.
  - `scripts/coverage/diff-coverage.py`와 `scripts/coverage/test-diff-coverage.sh`를 둡니다. 자체 테스트는 3개입니다.
    - 기준 이상이면 통과
    - 기준 미만이면 실패
    - 변경 Java 줄이 없으면 해당 없음
  - 측정 방법은 위 "커버리지 기준" 절과 같습니다.
- [x] **Step 10. `scripts/verify.sh`와 동등성 비교** (TS-U1-9, cicd-pipeline 1절, security-design 3·7절)
  - `stage_spring`, `stage_python`, `stage_e2e` 함수로 나눕니다. U1은 `stage_spring`만 채우고, 나머지는 해당 산출물이 없으면 "건너뜀" 한 줄을 출력합니다.
  - 공통 처리
    - `.env`가 있으면 읽습니다.
    - `VERIFY_DB_NAME`(기본 `yeogi_verify`)이 `yeogi`, `yeogi-v2`, `DB_NAME`이면 거부합니다.
    - 격리된 `DB_URL`을 만든 뒤, `P6SPY_DB_URL`은 항상 그 값에서 만듭니다.
    - `mysql_cli` 함수: 호스트에 클라이언트가 있으면 그것을 쓰고, 없으면 compose 컨테이너로 `docker exec`합니다.
  - 순서
    1. 이름 검사
    2. 스키마 다시 만들기
    3. 파괴적 구문 검사와 자체 테스트
    4. `./gradlew :yeogi-migration:bootRun`
    5. `compare-schema.sh`
    6. `./gradlew test jacocoTestReport` (`:yeogi-common:testKst` 포함)
    7. `diff-coverage.py`와 자체 테스트(별도 명령)
    8. 정리
  - `scripts/migration/compare-schema.sh <A> <B>`
    - 두 스키마의 `information_schema.COLUMNS`(`EXTRA`, 문자셋·콜레이션 포함), `STATISTICS`, `KEY_COLUMN_USAGE`, `REFERENTIAL_CONSTRAINTS`, `TABLES`(엔진, 콜레이션)를 정렬해 비교합니다.
    - 제외: `flyway_schema_history`, `BATCH_*`, `migration-only-tables.txt`
    - `verify.sh`에서는 A를 신규 설치 결과로, B를 `<VERIFY_DB_NAME>_hib`(customer 앱 `ddl-auto=update`)로 둡니다. 기존 경로에 baseline 및 후속 마이그레이션을 적용한 뒤 두 경로의 전체 스키마와 성공 이력을 확인합니다.
- [x] **Step 11. 기준선 키트 반영**
  - `scripts/baseline/env.sh`: `SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=always` → `never`. 메타 테이블은 V2가 만듭니다.
  - `scripts/baseline/start-apps.sh`: `bootJar` 대상에 `:yeogi-migration:bootJar`를 추가하고, 앱보다 먼저 실행해 실패하면 멈춥니다.
  - `reset.sh`는 바꾸지 않습니다.
  - `scripts/baseline/README.md`의 실행 순서를 고칩니다.
- [x] **Step 12. 문서** (`scripts/migration/README.md`)
  - 기준선 생성 절차, 환경별 실행 순서를 적습니다.
  - 실패 복구: 일부 적용된 변경을 사람이 정리한 뒤에만 `flyway repair`를 쓰고, 스크립트는 자동 복구하지 않습니다.
  - 계정 분리 권장, `yeogi-v2` 적용 절차를 적습니다.
- [x] **Step 13. CI 변경** (결정 2·3, TS-U1-8)
  - `.github/workflows/main.yml`
    - `push`·`pull_request` 대상에 `feature-try-ai-dlc`를 추가합니다. `main`·`dev`는 유지합니다.
    - MySQL 서비스를 `mysql:8.4`로 바꾸고, `redis:7.4` 서비스(`6379:6379`)를 추가합니다.
    - `actions/checkout`에 `fetch-depth: 0`을 줍니다(변경 라인 계산).
    - 테스트 단계를 `./scripts/verify.sh`로 바꿉니다.
    - `Docker Compose Build (optional)` 단계를 삭제합니다.
  - SonarCloud 워크플로와 로컬 `compose.yaml`은 바꾸지 않습니다.
- [x] **Step 14. 개발 DB `yeogi-v2` 적용** (결정 4·5). 2026-11-28 승인에 따라 격리 검증 결과를 사람이 확인할 때까지 개발 DB 적용을 보류합니다.
  1. 13개 테이블과 대상 6개 테이블의 행 수(현재 모두 0)를 확인합니다. 0이 아니면 멈추고 보고합니다.
  2. `mysqldump`로 구조와 데이터를 백업합니다. `build/backup/yeogi-v2-<시각>.sql`이고 git에 올라가지 않습니다.
  3. `compare-schema.sh yeogi-v2 <V1만 적용한 격리 스키마>`로 동등성을 확인합니다. 차이가 있으면 멈추고 보고합니다.
  4. `yeogi-migration`을 실행합니다. 기준 버전 1 표시, V1_1(0행), V2(메타 테이블 생성)가 적용됩니다.
  5. 이력과 행 수, 4개 앱의 `validate` 기동을 확인합니다.
- [x] **Step 15. 실행·검증** (Step 0 머지 후)
  1. U1 브랜치를 최신 `origin/feature-try-ai-dlc` 위로 옮깁니다.
  2. 로컬 MySQL 8.4에서 `./scripts/verify.sh`를 실행합니다. Gradle은 JDK 17로 실행합니다.
  3. 임시 MySQL 8.0 컨테이너에서 같은 검증을 한 번 하고, 컨테이너는 지웁니다.
  4. 기준선 키트를 실행해 회귀 0건을 확인합니다.
  5. 검증 결과를 공유하고 사람의 확인을 받은 뒤 Step 14를 진행합니다.
- [x] **Step 16. 추적**: `code-summary.md`, `traceability.json`, `source-manifest.json`을 작성하고, `construction/github-tracking.md`의 U1 행을 갱신합니다.

## 요구사항 추적

| 요구사항·설계 | 구현 단계 |
|---|---|
| FR10.1 버전 관리 마이그레이션, 자동 갱신 미사용 | Step 1, 3, 4, 5 |
| NFR5.1 파괴적 구문 금지, 적용 파일 불변 | Step 3, 5(7·8), 8 |
| NFR6.1 접속 정보 환경 변수, 계정 분리 | Step 1, 10, 13 |
| NFR6.2 마이그레이션 단독 실행 | Step 1, 4, 11 |
| NFR6.3 격리 스키마 | Step 5, 10 |
| NFR8.1 기존 테스트 통과, validate 기동, 동등성 | Step 5, 7, 10, 15 |
| NFR8.2 기존 DB 보존 | Step 5(3·6), 14 |
| NFR8.3 UTC 세션과 저장값 | Step 4, 6, 7 |
| ADR-015 기존 데이터 시각 변환 | Step 3(V1_1), 5(4·5), 14 |

## Assumptions

- `flyway_schema_history` (Step 1, 3): Flyway의 표준 이력 테이블입니다. V1_1의 완료 기록도 여기에 남습니다.
- Spring Batch 메타 테이블 9개 `BATCH_JOB_INSTANCE`, `BATCH_JOB_EXECUTION`, `BATCH_JOB_EXECUTION_PARAMS`, `BATCH_JOB_EXECUTION_CONTEXT`, `BATCH_STEP_EXECUTION`, `BATCH_STEP_EXECUTION_CONTEXT`, `BATCH_JOB_SEQ`, `BATCH_JOB_EXECUTION_SEQ`, `BATCH_STEP_EXECUTION_SEQ` (Step 3, V2)
  - 기존 batch 앱이 쓰지만, 지금은 `initialize-schema: never`라 만드는 주체가 정해져 있지 않습니다. 스키마 변경을 한 곳에서 관리하기 위해 V2에 `IF NOT EXISTS`로 둡니다(사람 결정: V2 포함).
  - `yeogi-v2`에는 지금 메타 테이블이 없습니다. 기준선 키트의 격리 스키마에는 있습니다.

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
