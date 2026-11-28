# 보안·검증 설계: U1 u1-schema-migration

> 근거 문서: `construction/u1-schema-migration/nfr-requirements/security-requirements.md` (NFR5.1, NFR6.1~6.3, NFR8.1~8.3), `construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md` (TS-U1-1~10), `inception/contract-design/contract-summary.md` (C1 시각 기준), `inception/domain-design/decisions.md` (ADR-009, ADR-015)
>
> U1은 `packaging` 단위라 Functional Design 산출물(`functional-spec`)이 없습니다. 이 설계는 NFR Requirements와 코드에서 확인한 사실만 근거로 합니다. 성능·확장성·가용성·관측성 설계는 이 단위 종류에 해당하지 않습니다.

## 1. 마이그레이션 실행 구조 (TS-U1-2, NFR6.1, NFR6.2)

- **`yeogi-migration` 모듈**: 웹 서버 없는 Spring Boot 앱(`spring.main.web-application-type: none`)입니다. 기동하면 Flyway를 실행하고 종료합니다. JPA는 쓰지 않습니다.
- **Flyway 설정**

| 설정 | 값 | 이유 |
|---|---|---|
| `spring.flyway.locations` | `classpath:db/migration` | TS-U1-3 |
| `baseline-on-migrate` / `baseline-version` | `true` / `1` | 기존 DB는 V1을 건너뛰고 기준 버전만 기록합니다(NFR8.2) |
| `validate-on-migrate` | `true` (기본값) | 적용된 파일이 바뀌면 실패합니다(NFR5.1) |
| `clean-disabled` | `true` | 스키마 전체 삭제 명령을 막습니다(NFR5.1) |
| `out-of-order` | `false` | 버전 순서를 지킵니다 |

- **접속 정보**: `spring.datasource.url: ${DB_URL}`을 씁니다. 계정은 `${MIGRATION_DB_USERNAME:${DB_USERNAME}}`, 비밀번호는 `${MIGRATION_DB_PASSWORD:${DB_PASSWORD}}`로 받습니다. 저장소에는 변수 이름만 둡니다.
- **다른 앱**: customer·host·admin·batch·common은 Flyway 의존성이 없고 `ddl-auto: validate`입니다. 앱을 띄우기 전에 `yeogi-migration`을 먼저 실행합니다. 이 순서를 기준선 키트 `start-apps.sh`와 `verify.sh`에 반영합니다.

## 2. 기준선 파일 만들기 (TS-U1-4)

엔티티는 두 모듈에 있습니다. `yeogi-common`에 12개가 있고, `yeogi-customer`에 `Agreement`, `Nickname`이 있습니다. 그래서 기준선은 모든 엔티티를 가진 customer 앱의 스키마로 만듭니다.

1. 빈 격리 스키마에 customer 앱을 `ddl-auto=create`로 한 번 띄워 JPA 테이블을 만듭니다.
2. `mysqldump --no-data --skip-add-drop-table --skip-comments --compact`로 구조만 덤프합니다. 이때 `DROP TABLE`이 들어가지 않게 합니다(NFR5.1).
3. `AUTO_INCREMENT=` 값과 덤프 헤더를 지우고 `V1__baseline.sql`로 둡니다.
4. **Spring Batch 메타 테이블**: batch는 `initialize-schema: never`라 메타 테이블을 직접 만들지 않습니다. `V2__spring_batch_metadata.sql`에서 Spring Batch 5 공식 MySQL 스크립트를 `CREATE TABLE IF NOT EXISTS`로 바꿔 넣습니다. 이미 메타 테이블이 있는 기존 DB에서도 실패하지 않고, 아무것도 지우지 않습니다.

## 3. 기준선 동등성 검증 (NFR8.1, NFR8.2)

Hibernate의 `validate`는 테이블·컬럼·타입만 확인하고 인덱스·유니크 제약·외래 키는 확인하지 않습니다. 그래서 기동 성공만으로는 두 경로가 같은 스키마라고 볼 수 없습니다. `scripts/migration/compare-schema.sh`로 아래 두 경로의 결과를 비교합니다.

- **경로 A (새 DB)**: 빈 스키마에 `yeogi-migration`을 실행합니다(V1, V2 …).
- **경로 B (기존 DB와 같은 방식)**: 빈 스키마에 customer 앱을 `ddl-auto=update`로 띄웁니다.
- **비교 대상**: `information_schema`의 `COLUMNS`(이름, 순서, 타입, NULL 여부, 기본값), `STATISTICS`(인덱스, 유니크), `KEY_COLUMN_USAGE`와 `REFERENTIAL_CONSTRAINTS`(외래 키, 삭제·갱신 규칙)를 정렬해 비교합니다.
- **비교 제외**: `flyway_schema_history`, `BATCH_*` 테이블, 엔티티 없이 마이그레이션으로만 만드는 테이블. 마지막 항목은 `scripts/migration/migration-only-tables.txt`에 이름을 적습니다. 예를 들어 U2의 아웃박스 테이블이 여기에 들어갑니다.
- **판정**: 차이가 한 줄이라도 있으면 실패합니다. 차이 내용을 출력합니다.
- **MySQL 버전**: U1에서 8.4(로컬 compose)와 8.0(임시 컨테이너)에서 각각 한 번 실행합니다. 결과는 U1 PR에 붙입니다. CI 서비스 이미지는 8.4로 맞춥니다(TS-U1-8).
- **기존 DB 보존(NFR8.2)**: 경로 B 스키마에 행을 넣은 뒤 `yeogi-migration`을 실행합니다. 기준 버전 1만 기록되는지, 행 수와 값이 그대로인지, V2가 오류 없이 지나가는지 확인합니다.

## 4. 파괴적 구문 검사 (NFR5.1)

- `verify.sh` 단계 1은 `db/migration/*.sql`에서 `DROP TABLE`, `DROP DATABASE`, `DROP SCHEMA`, `TRUNCATE`, `DELETE FROM`, `ALTER TABLE … DROP`을 대소문자 구분 없이 찾습니다. 하나라도 있으면 실패합니다.
- 예외 지정은 두지 않습니다. 꼭 필요하면 그때 사람이 이 규칙을 바꿉니다.

## 5. UTC 세션과 저장값 검증 (NFR8.3, TS-U1-6)

- **설정**: `@@session.time_zone`이 UTC인지만으로는 부족합니다. `DATETIME(6)`은 시간대 없이 저장되므로, 실제 변환은 Hibernate `jdbc.time_zone`이 합니다. 그래서 설정과 검증을 둘 다 둡니다.
  - 모든 Spring 데이터소스에 `hikari.data-source-properties`로 `connectionTimeZone=UTC`, `forceConnectionTimeZoneToSession=true`를 줍니다.
  - `spring.jpa.properties.hibernate.jdbc.time_zone: UTC`를 설정합니다.
- **저장값 테스트**: `yeogi-common` 테스트로 둡니다.
  - JVM 시간대를 `Asia/Seoul`과 `UTC`로 바꿔 두 번 실행합니다(Gradle 테스트 작업 2개, `-Duser.timezone`).
  - 고정 시각(예: 2026-01-01T00:30:00Z)으로 `createdAt`을 가진 엔티티를 저장합니다.
  - JPA를 거치지 않고 `JdbcTemplate`으로 컬럼 문자열을 읽어, 두 실행 모두 `2026-01-01 00:30:00`인지 확인합니다.
- **batch**: P6Spy가 드라이버를 감싸므로 batch 컨텍스트에서도 같은 테스트를 한 번 실행합니다. 연결 속성이 P6Spy 아래 실제 드라이버까지 전달되지 않으면 `P6SPY_DB_URL` 쪽 설정을 바꿉니다. 이 결정은 U1 Code Generation에서 테스트 결과를 보고 내립니다.
- **세션 확인**: 앱별 컨텍스트 테스트에서 `SELECT @@session.time_zone`이 `+00:00` 또는 `UTC`인지도 함께 확인합니다.

## 6. 기존 데이터 시각 변환 스크립트 (TS-U1-7)

- **대상**: `BaseEntity`를 상속한 엔티티의 `created_at`, `updated_at`과 개별 시각 컬럼입니다.

| 테이블 | 컬럼 | 엔티티 |
|---|---|---|
| `users` | `created_at`, `updated_at` | `User` |
| `terms` | `created_at`, `updated_at` | `Term` |
| `reservation` | `created_at`, `updated_at` | `Reservation` |
| `agreement` | `created_at`, `updated_at` | `Agreement` (customer) |
| `payment` | `paid_at` | `Payment` |
| `payment_cancel` | `canceled_at` | `PaymentCancel` |

  숙소·객실·재고 엔티티는 `BaseEntity`를 상속하지 않고 `LocalDateTime` 필드도 없어 대상이 아닙니다. 테이블 이름은 기준선 생성 결과로 다시 확인합니다.
- **안전장치**: `scripts/migration/convert-kst-to-utc.sql`과 실행 스크립트로 둡니다.
  - 기본은 대상 행 수만 출력하는 확인 모드이고, `--apply`를 줘야 변경합니다.
  - 한 트랜잭션으로 실행합니다.
  - 기준 버전 표시 전에 한 번만 실행하도록 안내하고, 실행 여부를 확인할 수 있게 `flyway_schema_history`에 기록하지 않는다는 점을 README에 적습니다.

## 7. 격리 스키마와 권한 (NFR6.3)

- `verify.sh`는 `VERIFY_DB_NAME`(기본 `yeogi_verify`) 스키마를 다시 만들어 씁니다.
- 대상 이름이 `yeogi`, `yeogi-v2`, `.env`의 `DB_NAME` 중 하나이면 시작 전에 멈춥니다.
- 스키마를 만들고 지우는 일은 이 격리 스키마에만 하고, `MIGRATION_DB_*`(없으면 `DB_*`) 계정을 씁니다. 그 계정에 `CREATE`·`DROP` 권한이 없으면 필요한 권한을 출력하고 실패합니다.
- 테스트용 `DB_URL`은 `verify.sh`가 격리 스키마로 바꿔 넘깁니다. 원래 `DB_URL` 값은 출력하지 않습니다.
- CI는 서비스 컨테이너의 root 계정을 씁니다.

## 8. 마이그레이션 실패 복구

MySQL의 DDL은 트랜잭션으로 되돌릴 수 없어, 실패한 버전이 일부만 적용될 수 있습니다.

- 실패하면 `yeogi-migration`은 0이 아닌 코드로 끝나고, 앱은 검증 모드라 기동하지 않습니다.
- 복구는 사람이 합니다. 일부 적용된 변경을 직접 정리한 다음에만 `flyway repair`로 실패 기록을 지우고 다시 실행합니다.
- `verify.sh`와 CI는 `repair`를 자동으로 실행하지 않습니다.
- 격리 스키마에서는 스키마를 다시 만드는 것으로 충분합니다.

## 9. CI (TS-U1-10)

- 테스트 단계를 `./scripts/verify.sh`로 바꿉니다. MySQL 서비스 이미지를 8.4로 바꿉니다. `pull_request` 대상에 `feature-try-ai-dlc`를 추가합니다.
- 기존 마지막 단계 `docker-compose -f docker-compose.yml build`는 저장소에 `docker-compose.yml`이 없어(`compose.yaml`만 있음) 항상 실패합니다. 이 상태로 단위 PR에 CI를 걸면 처음부터 실패하므로, U1에서 이 단계를 지웁니다. `compose.yaml`에는 빌드할 서비스가 없어 대체할 단계도 없습니다.
- 이 변경은 U1 Code Generation 계획에 명시해 사람이 승인할 때 확인합니다.

## 10. 상위 요구사항 대응 근거

- **NFR5(보존)**: 정산 데이터 자체는 U8 이후에 생깁니다. U1이 맡는 것은 "마이그레이션이 데이터를 지우는 경로가 되지 않게 하는 것"입니다(NFR5.1, 4절, `clean-disabled`). 정산 데이터의 삭제 금지는 각 정산 단위의 Functional Design에서 다시 다룹니다.
- **NFR6(접근 통제)**: U1에는 사용자 접근 경로가 없습니다. DB 계정과 스키마 변경 권한의 통제로 대응합니다(1절, 7절).
- **NFR8(회귀 안전망)**: 동등성 검증(3절), UTC 검증(5절), 기존 테스트와 기준선 키트 회귀 0건으로 확인합니다.
