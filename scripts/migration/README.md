# MySQL 스키마 마이그레이션

`yeogi-migration` 모듈이 Flyway를 실행합니다. 애플리케이션은 기동할 때 스키마를 검증합니다. 마이그레이션 계정에는 대상 스키마 변경 권한을 주고, 운영 앱에는 데이터 접근에 필요한 권한만 부여합니다. 접속 정보는 `DB_URL`, `MIGRATION_DB_USERNAME`, `MIGRATION_DB_PASSWORD`로 넘깁니다. 마이그레이션 계정을 생략하면 `DB_USERNAME`과 `DB_PASSWORD`를 사용합니다.

## 기준선 재현

1. 기존 `yeogi-v2`의 테이블 구조를 `mysqldump --no-data --skip-add-drop-table --skip-comments --compact --no-tablespaces --skip-lock-tables`로 읽기 전용 추출합니다.
2. 테이블 선언의 `AUTO_INCREMENT=` 현재 카운터를 제거하고, 참조 대상이 앞에 오도록 테이블 선언을 배치합니다. 컬럼 순서, 기본값, 복합 키 및 인덱스 순서는 보존합니다.
3. 격리 스키마에 V1을 적용하고 `bash scripts/migration/compare-schema.sh <V1_스키마> yeogi-v2`로 구조를 비교합니다. 이미 적용된 마이그레이션 파일을 수정하면 체크섬 검증이 실패합니다. 이후 변경은 새 버전에 담습니다.

Hibernate 6.6.8의 `create` 경로에서는 표준 정렬 전략이 추정 저장 크기와 이름으로 컬럼과 복합 기본 키를 정렬합니다. `update` 경로에서는 이 정렬을 적용하지 않으므로, 빈 스키마에 처음 테이블을 만들 때 매핑 순서를 사용합니다. `agreement`의 물리적 기본 키는 기존 DB에 저장된 `(title, user_id, version)`을 보존합니다. [Hibernate 메타데이터](https://github.com/hibernate/hibernate-orm/blob/6.6.8/hibernate-core/src/main/java/org/hibernate/boot/internal/MetadataImpl.java#L398-L499)

## 실행

- 빈 스키마는 생성한 뒤 `./gradlew :yeogi-migration:bootRun`을 실행합니다. 기존 스키마에 적용하려면 V1과 동등성을 먼저 확인하고 백업을 확보합니다.
- `./scripts/verify.sh`는 빈 스키마에 대한 신규 설치와 Hibernate가 만든 기존 스키마의 baseline 경로를 각각 실행합니다. 기존 스키마 경로에서는 V1 이후 마이그레이션이 만드는 엔티티 표(`post-baseline-entity-tables.txt`)를 지우고, V1 표에 더한 열(`post-baseline-entity-revert.sql`)을 Hibernate 기준 스키마에서만 되돌린 뒤 Flyway를 적용합니다. 전체 테이블의 구조, 컬럼과 기본값, PK·FK·인덱스·제약조건을 대조한 뒤 테스트와 변경 라인 커버리지 검사를 실행합니다. 격리 스키마 이름은 `VERIFY_DB_NAME`으로 지정합니다. Redis DB 번호는 `VERIFY_REDIS_DB`(1~15)로 지정하고, 없으면 이미 주어진 `SPRING_DATA_REDIS_DATABASE`, 그것도 없으면 기준선 키트와 같은 규칙으로 `VERIFY_DB_NAME`에서 정한 1~15를 씁니다. 개발용 DB 0은 쓰지 않으며, 검증은 Redis 키를 지우지 않습니다(테스트가 만든 키만 테스트가 지움, #51). 생성과 삭제가 가능한 검증 전용 DB 계정이 필요합니다.
- 검증은 호스트 `mysql` CLI를 우선 사용합니다. CLI가 없으면 로컬 Docker 컨테이너의 공개 포트가 JDBC 포트와 일치해야 합니다. 기본값은 Compose의 `mysql` 서비스이며, 외부에서 시작한 컨테이너는 `MYSQL_CONTAINER`로 지정합니다. 스키마 생성·삭제 전 CLI와 두 JDBC 계정이 조회한 MySQL 서버 UUID를 대조합니다.
- `yeogi-v2`에는 MySQL 8.0·8.4 격리 검증과 기존 기능 기준선 비교가 통과한 뒤 적용합니다. 변환 대상 6개 테이블의 행 수가 모두 0인지 확인하고, 구조와 데이터를 `build/backup/` 아래에 `mysqldump`로 백업합니다. 이후 V1 동등성을 확인하고 Flyway를 실행한 뒤 이력, 행 수, 앱 기동을 확인합니다.
- 적용에 실패하면 먼저 실패한 버전과 스키마, 백업을 대조합니다. 일부 적용된 변경을 복구한 뒤에만 `flyway repair` 사용 여부를 판단합니다.

## 개발 DB 적용 및 복구

1. 앱과 배치 작업을 중지합니다. MySQL 서버와 스키마 이름이 맞는지 확인하고, Flyway 이력이 없는지 및 시각 변환 대상이 0건인지 점검합니다.
2. `mysqldump --single-transaction --no-tablespaces --routines --events --triggers --set-gtid-purged=OFF yeogi-v2`로 구조와 데이터를 백업합니다. 결과는 `build/backup/`에 소유자만 읽을 수 있도록 저장하고 SHA-256을 기록합니다. 덤프를 별도의 빈 스키마에 복원한 뒤 원본과 테이블 구조 및 행 수를 대조합니다.
3. 별도 빈 스키마에 버전 1까지만 적용하고 원본과 비교합니다. 일치하면 JDK 17에서 확인된 대상 URL과 마이그레이션 계정으로 다음 명령을 실행합니다.

   ```bash
   java -jar yeogi-migration/build/libs/yeogi-migration-0.0.1-SNAPSHOT.jar \
     --spring.flyway.baseline-on-migrate=true \
     --spring.flyway.baseline-version=1 --spring.flyway.target=2
   ```

   Flyway 자동 baseline은 이력이 없는 기존 스키마를 버전 1로 기록한 뒤 1.1과 2를 적용합니다.
4. 성공 이력 `1 BASELINE`, `1.1 SQL`, `2 SQL`을 확인하고 동일 명령으로 재실행해 추가 적용이 0건인지 확인합니다. 최종 테이블은 업무 13개, 이력 1개, Batch 메타 9개입니다. 업무 구조와 행 수를 백업 복원본과 비교하고, 앱 기동 시 Hibernate 검증과 Batch 초기화 설정을 확인합니다. Batch의 사용자 정의 기동 runner는 실제 Job을 호출하므로 DB 변경 없는 기동 점검에서는 runner를 제외합니다.
5. 실패하면 앱 재개와 반복 적용을 중단하고 이력, 로그, 실패 시점 DB를 보존합니다. 적용 전 덤프를 별도 스키마에 복원해 검증한 뒤 해당 복원본을 복구 기준으로 사용합니다. MySQL DDL은 부분 적용될 수 있으므로 DB 구조와 데이터를 먼저 복구합니다. `flyway repair`는 필요할 때 이후에 이력을 정리하는 데 사용합니다.

## V6 약관 (title, version) 고유 제약(#72)

- `V6__terms_unique_title_version.sql`은 `terms`에 `uk_terms_title_version`(title, version) 고유 제약을 더합니다. 적용 전에 개발·운영 스키마에서 중복을 `SELECT`로 확인합니다:
  `SELECT title, version, COUNT(*) FROM terms WHERE title IS NOT NULL AND version IS NOT NULL GROUP BY title, version HAVING COUNT(*) > 1;`
- 중복 행이 있으면 V6은 행을 지우지 않고 첫 문장에서 `Check constraint 'terms_has_duplicate_title_version_rows_resolve_before_V6' is violated.`로 멈춥니다. 바뀐 구조는 없지만 MySQL DDL은 되돌릴 수 없어 Flyway가 V6 실패 기록(success=0)을 남깁니다.
- 중복 정리 방법은 사람이 정합니다. 정리한 뒤 `flyway repair`로 V6 실패 기록을 지우고 다시 적용합니다.

