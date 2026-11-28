# U4 CI/CD 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-design/reliability-design.md`(4절 특성 테스트 순서), `functional-design/entities.md`(물리 타입), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/migration/README.md`
>
> `.github/workflows/main.yml`은 바꾸지 않습니다. CI는 `./scripts/verify.sh`를 실행하므로, 아래 변경이 CI에도 그대로 적용됩니다.

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| `yeogi-migration/.../V5__reservation_attribution_cancel_type.sql` | 신규. `reservation`에 열 3개와 외래 키 2개를 추가합니다(ALTER TABLE ADD만) |
| `yeogi-migration/src/test/.../MigrationTest.java` | 기대값: 실행 5→6, 버전 집합에 `5`, 기준선 후 실행 4→5. 복사 목록에 V5. 새 열의 타입·외래 키 구조 테스트 |
| `scripts/verify.sh` | Flyway 이력 기대값 두 개에 `5:SQL:1` 추가. 기준선 경로에서 V5 이전 상태로 되돌리는 SQL 실행(2절) |
| `scripts/migration/post-baseline-entity-revert.sql` | 신규. 2절 |
| `scripts/baseline/` | 바꾸지 않습니다. RS2·RS3의 기대가 이미 "2건 성공, 객실 2개, 재고 0"과 "4xx"입니다 |

## 2. 기존 DB 기준선 경로 (verify.sh)

`verify.sh`의 기존 DB 경로는 다음 순서로 진행합니다.
1. Hibernate가 엔티티로 표를 만듭니다.
2. V1을 기준선으로 기록하고, V1.1 이후를 적용합니다.

U4부터 `reservation` 엔티티에는 V5 열이 있습니다. 그래서 Hibernate가 만든 표에 V5의 ALTER TABLE ADD를 적용하면 "중복 열"로 실패합니다. 실제 기존 DB(`yeogi-v2`, V1)에는 이 열이 없습니다. U3는 새 표를 `post-baseline-entity-tables.txt`로 지웠지만, 열은 그 방식으로 처리할 수 없습니다.

그래서 다음과 같이 합니다.
- `scripts/migration/post-baseline-entity-revert.sql`에 V5를 되돌리는 문장을 둡니다. 외래 키 삭제 → 외래 키 인덱스 삭제 → 열 삭제 순서입니다.
- `verify.sh`는 표 삭제 다음, 기준선 Flyway 실행 전에 이 파일을 Hibernate 기준 스키마(격리 스키마)에서만 실행합니다.
- 이 파일은 마이그레이션이 아니고 격리 스키마에만 쓰이므로, `check-destructive.sh` 검사 대상(마이그레이션 디렉터리)에 들어가지 않습니다.
- 이후 단위가 기존 표에 열을 더하면 같은 파일에 되돌리는 문장을 덧붙입니다.

무엇을 확인하는지는 다음과 같습니다.
- 엔티티와 V5가 같은지는 첫 비교(신규 Flyway 대 Hibernate)에서 확인합니다.
- V5의 결과는 두 번째 비교(`--all-tables`)와 Flyway 이력 `5:SQL:1`에서 확인합니다.

## 3. 열 위치와 이름

`compare-schema.sh`는 열 순서와 외래 키·인덱스 이름까지 비교합니다. 그래서 V5와 엔티티 매핑을 다음과 같이 맞춥니다.

- **외래 키 이름**: 엔티티에 `@JoinColumn(foreignKey = @ForeignKey(name = …))`로 직접 적습니다(U3와 같은 방식). 이름은 `fk_reservation_accommodation`, `fk_reservation_host`이고, V5도 같은 이름을 씁니다. Hibernate의 해시 이름(`FK…`)에 기대지 않습니다.
- **인덱스 이름**: 두 경로 모두 외래 키를 만들 때 MySQL이 인덱스를 자동으로 만들고, 그 이름은 외래 키 이름과 같습니다. 그래서 V5에는 인덱스 문을 따로 두지 않습니다.
- **열 위치**: V5의 ADD COLUMN에 `AFTER` 절을 씁니다.
  - V1 `reservation`의 순서는 ID, 상위 클래스 열, 기본 열(이름순), 참조 열(이름순)입니다.
  - 이에 따라 `cancel_type`은 `updated_at` 뒤, `accommodation_id`는 `version` 뒤, `host_id`는 `accommodation_id` 뒤에 둡니다.
- **확인 절차**: V5와 엔티티를 쓴 뒤 `verify.sh`를 실행합니다. 첫 비교의 차이 출력에 위치나 이름 차이가 나오면 V5를 고치고 다시 실행합니다. V5는 아직 어디에도 적용되지 않았으므로 고쳐도 됩니다.
- **완료 조건**: 로컬 MySQL 8.4에서 `verify.sh` 두 비교가 통과합니다. MySQL 8.0.41은 CI(`main.yml`의 MySQL 서비스)가 같은 `verify.sh`로 확인합니다.

## 4. 특성 테스트의 실행 기록 (NFR8.5, NFR8.6)

변경 전 실행이 나중에도 재현되도록, 테스트를 코드 변경과 다른 커밋으로 먼저 올립니다.

| 순서 | 커밋·명령 | 기록 |
|---|---|---|
| 1 | 커밋 A(테스트만, 제품 코드 변경 없음): 특성 테스트와 RS2·RS3 재현 테스트 | 커밋 해시 |
| 2 | 커밋 A 상태에서 변경 전 전용 격리 스키마로 실행(아래) | 특성 테스트 통과 수, 재현 테스트의 10회 중 실패 횟수 |
| 3 | 커밋 B 이후(구현): 같은 두 테스트 | 모두 통과 |
| 4 | `VERIFY_DB_NAME=yeogi_verify_u4 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 ./scripts/verify.sh` | 종료 코드 0 |
| 5 | 기준선 키트(같은 격리 값) + `compare.sh` | RS2·RS3 FAIL→PASS, 회귀 0건 |

변경 전 실행은 `verify.sh`를 쓰지 않습니다. `verify.sh`는 끝날 때 격리 스키마를 지우고 전체 테스트와 커버리지를 함께 돌리기 때문입니다. 대신 다음 순서로 실행합니다.
1. `yeogi_verify_u4_pre`를 만듭니다(`mysql_cli`).
2. 그 스키마로 `./gradlew :yeogi-migration:bootRun`을 실행합니다.
3. `./gradlew :yeogi-customer:test --tests '*ReservationCharacterizationTest' --tests '*ReservationConcurrencyTest'`를 실행합니다.
4. 스키마를 지웁니다.

커밋 A는 재현 테스트가 실패하는 상태입니다. PR은 merge commit으로 머지되므로 이 커밋이 이력에 남습니다. 그래서 누구나 이 커밋으로 돌아가 같은 실행을 할 수 있습니다. 기록(명령, 날짜, 커밋 해시, 결과)은 `code-summary.md`에 남깁니다.

## 5. 병합 순서와 충돌

- Bugfix #18·#19는 이미 `origin/feature-try-ai-dlc`에 머지됐습니다(PR #44·#45·#46).
- Code Generation을 시작하기 전에 최신 통합 브랜치를 U4 브랜치에 병합합니다.
- 병합한 변경에는 `scripts/baseline/run-scenarios.sh`가 들어 있으므로, U4 검증은 병합한 상태에서 실행합니다.
- PR 전에 한 번 더 최신 상태를 병합합니다.
- U4는 customer 보안 파일을 바꾸지 않으므로(NFR7.15) 충돌 위험은 낮습니다.

## 6. 그 밖의 확인

- **되돌림 SQL의 실행 위치**: 되돌림 SQL에는 스키마 한정자를 쓰지 않습니다. `verify.sh`는 `$hibernate_schema`를 기본 데이터베이스로 골라 이 파일을 실행합니다. 이 경로는 `scripts/migration/README.md`에 한 줄 덧붙입니다.
- **MigrationTest**:
  - 표 개수는 25 그대로입니다.
  - 기존 `reservation` 제약·인덱스 목록(`GROUP_CONCAT`)을 단언하는 테스트가 있으면 새 외래 키 두 개를 기대값에 넣습니다.
- **앱만 되돌린 동안의 예약**: 그사이 만든 예약은 스냅샷이 비어 있습니다. 이 예약도 U4 이전 예약처럼 초기 반영(U7)이 귀속을 판단합니다(BR1.3).
