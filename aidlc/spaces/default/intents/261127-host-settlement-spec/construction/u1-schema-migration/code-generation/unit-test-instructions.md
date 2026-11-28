# 단위 테스트 안내: U1 u1-schema-migration

## 테스트 환경

- JUnit 5와 Spring Boot Test를 쓰고, 커버리지는 JaCoCo(이번 단위에서 도입)로 잽니다. 변경 라인 커버리지는 `scripts/coverage/diff-coverage.py`(Python 3 표준 라이브러리)로 계산합니다.
- Gradle은 JDK 17로 실행합니다. Java 17 컴파일 bugfix(계획 Step 0)가 통합 브랜치에 머지된 뒤에 검증합니다.
- 필요한 서비스
  - MySQL: 로컬은 `compose.yaml`의 8.4, CI는 서비스 컨테이너
  - Redis: customer 테스트용, `localhost:6379`
- 접속 정보는 환경 변수 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`로 받습니다. 아래 명령은 격리 스키마(기본 `yeogi_verify`)를 가리키는 `DB_URL`이 필요합니다. `scripts/verify.sh`가 이 값을 만들어 줍니다. 개발 스키마(`yeogi-v2`)로는 실행하지 않습니다.

## 이 단위의 테스트 실행 명령

저장소 루트에서 그대로 실행합니다.

```bash
./gradlew :yeogi-migration:test --tests 'com.onerty.yeogi.migration.MigrationTest'
./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.UtcStorageTest' --tests 'com.onerty.yeogi.common.YeogiCommonApplicationTests'
./gradlew :yeogi-common:testKst
./gradlew :yeogi-admin:test --tests 'com.onerty.yeogi.admin.YeogiAdminApplicationTests'
./gradlew :yeogi-customer:test --tests 'com.onerty.yeogi.customer.YeogiCustomerApplicationTests'
./gradlew :yeogi-host:test --tests 'com.onerty.yeogi.host.YeogiHostApplicationTests'
./gradlew :yeogi-batch:test --tests 'com.onerty.yeogi.batch.BatchTimeZoneTest'
bash scripts/migration/test-check-destructive.sh
bash scripts/coverage/test-diff-coverage.sh
```

변경 라인 커버리지 기준 검사는 기준 미달이면 0이 아닌 코드로 끝나므로 따로 실행합니다. 이 명령 뒤에 다른 단계를 이어 붙이지 않습니다.

```bash
./gradlew :yeogi-migration:jacocoTestReport :yeogi-common:jacocoTestReport :yeogi-admin:jacocoTestReport :yeogi-customer:jacocoTestReport :yeogi-host:jacocoTestReport :yeogi-batch:jacocoTestReport
python3 scripts/coverage/diff-coverage.py --base origin/feature-try-ai-dlc --threshold 80
```

전체 검증(마이그레이션 적용, 동등성 비교, 전체 테스트, 변경 라인 커버리지)은 `./scripts/verify.sh`입니다.

## 테스트 범위 (Standard)

| 대상 | 테스트 수 | 내용 |
|---|---|---|
| 마이그레이션 (`MigrationTest`) | 9 | 정상 적용, 재실행 무변화, 기존 DB 기준 표시와 데이터 보존, 시각 변환과 재실행 무변화, 변환 원자성, 기존 메타 테이블 보존, 체크섬 변경 실패, clean 거부, 실행 클래스 종료 코드 |
| UTC 저장 (`UtcStorageTest`) | 4 × 시간대 2 | 고정 순간 저장값, KST 자정 직전·직후, 마이크로초 |
| 앱 기동·세션 시간대 | 4 + 오류 1 | common, admin, customer, host 세션 시간대. 빈 스키마에서 validate 기동 실패 |
| batch (`BatchTimeZoneTest`) | 2 | P6Spy 경유 세션 시간대, 원시 저장값 |
| 파괴적 구문 검사 | 6 | 셸 픽스처 |
| 변경 라인 커버리지 검사 | 3 | 기준 이상, 기준 미만, 변경 없음 |

## 목 객체와 테스트 데이터

- DB는 목 객체로 바꾸지 않고 실제 MySQL을 씁니다. 마이그레이션과 시간대 동작은 DB 없이 확인할 수 없기 때문입니다.
- `MigrationTest`
  - 테스트마다 `<VERIFY_DB_NAME>_t<n>` 스키마를 만들고 끝나면 지웁니다.
  - 스키마를 만들 권한이 있는 계정(`MIGRATION_DB_*`, 없으면 `DB_*`)이 필요합니다.
  - 원자성 테스트는 테스트 리소스에 마지막 문장이 실패하는 V1_1 사본을 둡니다.
- `UtcStorageTest`는 고정 `Instant`를 쓰고, 저장한 행은 테스트가 끝날 때 지웁니다.
- 커버리지 검사 자체 테스트는 작은 JaCoCo XML 픽스처와 임시 git 저장소를 씁니다. 임시 저장소는 프로젝트 안의 `build/` 아래에 만듭니다.

## 기대 커버리지

- **신규·변경 Java 코드**
  - 변경 라인 커버리지 80% 이상입니다.
  - 변경 라인은 `origin/feature-try-ai-dlc`와의 merge-base 기준 `src/main/java` 추가·수정 줄입니다.
  - JaCoCo가 실행 가능한 줄로 보는 줄만 분모에 넣습니다.
  - U1의 변경 Java 코드는 `MigrationApplication`뿐입니다. `main`의 `System.exit` 한 줄을 빼면 모두 테스트로 실행됩니다.
- **기존 코드**
  - 기존 테스트가 모두 통과해야 합니다.
  - 기준선 키트에서 기준선 대비 새로운 회귀가 0건이어야 합니다.
- **SQL·셸·설정**
  - SQL: 마이그레이션 테스트, 동등성 비교, 파괴적 구문 검사
  - 셸: 자체 테스트
  - 설정: 앱 기동·세션 시간대 테스트
- **프로젝트 전체 80% 기준**
  - 이 기준은 도구의 feature 범위 기본값입니다. Build and Test가 전체 테스트로 측정합니다.
  - 이 단위만 돌린 결과로는 판정하지 않고, 이 기준값을 낮추지도 않습니다.
  - 기존 코드 때문에 미달일 가능성이 큽니다. 처리 방식은 계획의 "커버리지 기준" 절에 있고, 사람이 정합니다.
