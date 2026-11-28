# MySQL 스키마 마이그레이션

`yeogi-migration` 모듈이 Flyway를 실행합니다. 애플리케이션은 기동할 때 스키마를 검증합니다. 마이그레이션 계정에는 대상 스키마 변경 권한을 주고, 운영 앱에는 데이터 접근에 필요한 권한만 부여합니다. 접속 정보는 `DB_URL`, `MIGRATION_DB_USERNAME`, `MIGRATION_DB_PASSWORD`로 넘깁니다. 마이그레이션 계정을 생략하면 `DB_USERNAME`과 `DB_PASSWORD`를 사용합니다.

## 기준선 재현

1. 빈 격리 스키마에 customer 앱을 `--spring.jpa.hibernate.ddl-auto=create`로 한 번 기동하고 종료합니다.
2. `mysqldump --no-data --skip-add-drop-table --skip-comments --compact`로 구조를 추출합니다. 테이블의 `AUTO_INCREMENT=` 초기값을 제거합니다.
3. V1을 적용한 다른 격리 스키마와 `bash scripts/migration/compare-schema.sh <V1_스키마> <Hibernate_스키마>`로 비교합니다. 이미 적용된 마이그레이션 파일을 수정하면 체크섬 검증이 실패합니다. 이후 변경은 새 버전에 담습니다.

## 실행

- 빈 스키마는 생성한 뒤 `./gradlew :yeogi-migration:bootRun`을 실행합니다. 기존 스키마에 적용하려면 V1과 동등성을 먼저 확인하고 백업을 확보합니다.
- `./scripts/verify.sh`는 지정한 격리 스키마에 적용하고 Hibernate 기준 구조와 비교한 뒤 테스트와 변경 라인 커버리지 검사를 실행합니다. 격리 스키마 이름은 `VERIFY_DB_NAME`으로 지정합니다. 생성과 삭제가 가능한 검증 전용 DB 계정이 필요합니다.
- `yeogi-v2`에는 MySQL 8.0·8.4 격리 검증과 기존 기능 기준선 비교가 통과한 뒤 적용합니다. 변환 대상 6개 테이블의 행 수가 모두 0인지 확인하고, 구조와 데이터를 `build/backup/` 아래에 `mysqldump`로 백업합니다. 이후 V1 동등성을 확인하고 Flyway를 실행한 뒤 이력, 행 수, 앱 기동을 확인합니다.
- 적용에 실패하면 먼저 실패한 버전과 스키마, 백업을 대조합니다. 일부 적용된 변경을 복구한 뒤에만 `flyway repair` 사용 여부를 판단합니다.
