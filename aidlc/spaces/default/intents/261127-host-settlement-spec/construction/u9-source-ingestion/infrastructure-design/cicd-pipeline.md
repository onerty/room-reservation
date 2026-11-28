# U9 CI/CD 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-design/reliability-design.md`(4절 넘기는 항목), `nfr-requirements/reliability-requirements.md`(NFR7.35), `functional-design/functional-spec.md`(6절 끝단 간 스키마), `inception/delivery-planning/bolt-plan.md`(검증 스크립트 단계 3, 워킹 스켈레톤), `inception/domain-design/components.md`(SourceTransactionIngestion), `scripts/verify.sh`, `scripts/verify-settlement.sh`
>
> `.github/workflows/main.yml`은 바꾸지 않습니다. CI는 `./scripts/verify.sh`를 실행하므로 단계 3도 CI에서 돕니다.

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| `settlement-service/migrations/versions/0002_source_ingestion.py` | 신규. U9 표 10개, 잠금 행 `source_ingestion`, `ingestion_state` 첫 행 |
| `settlement-service/src/settlement/source_ingestion/` | 신규 패키지(logical-components 1절) |
| `settlement-service/src/settlement/startup.py` | 관리자 라우터와 수집 수명 주기 작업을 앱 조립에 추가(U8 동작은 그대로) |
| `settlement-service/tests/test_migrations.py`, `tests/db/test_schema.py` | 리비전 목록·표 기대값에 0002 추가 |
| `settlement-service/tests/`(단위·`db`), `tests/e2e/` | U9 시험(`e2e` 표시는 단계 3에서만 실행) |
| `settlement-service/pyproject.toml` | pytest 표시 `e2e` 등록. 기본 실행에서 `e2e`는 제외 |
| `yeogi-customer/src/test/.../settlement/SettlementE2eProducerTest.java` | 신규. 끝단 간 생산자. 환경 변수 `SETTLEMENT_E2E_DIR`가 있을 때만 실행(`@EnabledIfEnvironmentVariable`) |
| `scripts/verify.sh` | `stage_e2e`를 "건너뜀"에서 실제 단계로 바꿈(2절) |
| `scripts/e2e/run-e2e.sh` | 신규. 단계 3 본문(2절). `verify.sh`가 부르고, 혼자 실행할 수도 있음 |

## 2. 단계 3 절차 (`scripts/e2e/run-e2e.sh`)

이름은 `E=${VERIFY_DB_NAME}_e2e`(기존 서비스)와 `ES=${E}_stl`(정산), 작업 디렉터리 `D=build/e2e`입니다.

1. **이름 검사**: 두 이름이 `yeogi_verify` 규칙에 맞지 않거나, 개발 스키마(`DB_URL`의 스키마, `DB_NAME`, `yeogi_settlement`)와 같으면 멈춥니다(종료 코드 2). `VERIFY_DB_NAME` 접미사라 동시 실행끼리 섞이지 않습니다.
2. **정리 설치**: `trap cleanup EXIT INT TERM`을 설치합니다. 정리 순서는 다음과 같습니다.
   1. 백그라운드 Java 생산자가 살아 있으면 종료합니다.
   2. 두 스키마를 지웁니다.
   3. `D`를 지웁니다.
   4. 원래 종료 코드를 유지합니다.
3. **준비**
   - 두 스키마를 지우고 다시 만듭니다.
   - `E`에 Flyway(`./gradlew :yeogi-migration:bootRun`)를, `ES`에 Alembic(`uv run alembic upgrade head`)을 적용합니다.
   - `D`를 새로 만듭니다.
4. **Java 생산자를 백그라운드로 실행**: `DB_URL=…/E`, `SETTLEMENT_E2E_DIR=D`로 `./gradlew :yeogi-customer:test --rerun --tests '*SettlementE2eProducerTest'`를 띄웁니다. 생산자는 다음을 합니다.
   1. 호스트·숙소·객실 유형·객실·재고·고객 세 명을 JDBC로 만들고, 실제 예약 API(MockMvc)로 예약 R1·R2·R3을 만듭니다. U4가 `ReservationStatusChanged` 세 건을 커밋합니다.
   2. 트랜잭션 안에서 U2 기록 기능으로 R1의 `PaymentCompleted`를 기록하고 커밋합니다.
   3. **롤백 순번**: 트랜잭션 안에서 R1의 `ReservationStatusChanged`를 하나 더 기록한 뒤 롤백합니다. 자동 증가 순번이 소비되고 빈틈으로 남습니다. 그 순번을 고정 파일에 적습니다.
   4. **늦은 커밋 쌍**: 스레드 X가 트랜잭션을 열고 R2의 `PaymentCompleted`를 기록합니다(순번 s1). 커밋하지 않고 기다립니다. 그동안 주 스레드 Y가 R3의 `PaymentCompleted`를 기록하고 커밋합니다(순번 s2 > s1).
   5. 사건 ID·순번·예약 ID·금액·결제 시각을 `D/fixture.json`에 쓰고 `D/phase1.ready`를 만듭니다.
   6. `D/ingest1.done`을 최대 30초 기다립니다. 없으면 X를 롤백하고 실패합니다. 신호가 오면 X를 커밋하고 `D/phase2.ready`를 만듭니다.
5. **Python 수집과 검증을 앞쪽에서 실행**: `SETTLEMENT_DB_URL=…/ES`, `SETTLEMENT_SOURCE_SCHEMA=E`, `SETTLEMENT_GAP_WAIT_SECONDS=2`, `SETTLEMENT_E2E_DIR=D`로 `uv run pytest tests/e2e -m e2e`를 실행합니다. 시험은 다음 순서로 진행합니다.
   1. `phase1.ready`를 최대 180초 기다립니다(Gradle 기동 포함).
   2. 결제 시각보다 이른 수수료율 버전을 정산 스키마에 넣습니다.
   3. 수집 1회를 실행하고 확인합니다.
      - R1 원천 거래 1건(사건 값, 그 수수료율 버전)
      - 상태 이력 세 건(CREATED)
      - s1은 PENDING 빈틈이고 확정 위치는 s1 아래
      - s2는 처리됨
      - 롤백 순번은 PENDING 빈틈이고, 확정 위치는 롤백 순번 아래(롤백 순번이 s1보다 앞)
   4. `ingest1.done`을 만들고, `phase2.ready`를 최대 30초 기다립니다.
   5. 수집 2회를 실행합니다. s1(R2)이 처리되고 RESOLVED여야 합니다.
   6. 2초 넘게 기다린 뒤 수집 3회를 실행합니다. 롤백 순번이 EXPIRED가 되고, 확정 위치가 마지막 순번이어야 합니다.
   7. 수집 4회를 실행합니다. 변화가 없어야 합니다(원천 거래·처리 기록·위치 그대로).
   8. 사건 기록과 첫 수집 사이의 시간(NFR7.27 측정값)을 출력합니다.
6. **결과 확인**: Java 생산자를 기다립니다(최대 60초). 다음 중 하나라도 맞지 않으면 실패합니다.
   - Java 종료 코드 0, JUnit 결과 XML에 생산자 시험 1건 이상 실행(건너뜀 0, 실패 0)
   - pytest 결과: `e2e` 시험 5건 이상 통과, 건너뜀 0
7. **끝**: "끝단 간 검증 통과"를 출력하고, `trap`이 정리합니다.

빈틈 대기 2초는 단계 3에서만 쓰는 설정입니다. 기본값(600초)은 측정 결과(NFR7.27)로 정합니다.

### 2.1 세부 규칙 (Infrastructure Design 리뷰 1차 반영)

- **이름과 설정**
  - `run-e2e.sh`는 `verify.sh`의 하위 셸 값에 기대지 않습니다. `.env`와 `VERIFY_DB_NAME`(기본 `yeogi_verify`)을 스스로 읽고 검증합니다.
  - `${VERIFY_DB_NAME}_e2e_stl`이 64자를 넘지 않도록 `VERIFY_DB_NAME`은 50자 이하로 제한합니다(기존 규칙 그대로, 50 + 8 = 58).
  - `scripts/migration/mysql-cli.sh`를 씁니다.
  - 정산 URL(`mysql+pymysql://`)은 `verify-settlement.sh`와 같은 함수로 만듭니다. 사용자·비밀번호를 URL 인코딩하고, `SETTLEMENT_DB_URL`과 `SETTLEMENT_MIGRATION_DB_URL`을 모두 내보냅니다.
- **정리(trap)**
  1. Java 생산자는 `setsid`로 새 프로세스 그룹에서 띄웁니다. 정리할 때 그룹 전체(`kill -TERM -<pgid>`, 5초 뒤 `KILL`)를 끄고 끝날 때까지 기다립니다. Gradle은 `--no-daemon`으로 실행해 데몬이 남지 않게 합니다.
  2. 스키마 삭제 세션은 `SET SESSION lock_wait_timeout = 10` 뒤 `DROP DATABASE`를 실행합니다. 커밋되지 않은 트랜잭션이 남아 메타데이터 잠금에 막히면 10초 뒤 실패합니다.
  3. 삭제가 실패하면 종료 코드를 1로 바꾸고, 남은 스키마 이름을 출력합니다.
- **실행 여부 확인(건너뜀 0)**
  - Java는 `yeogi-customer/build/test-results/test/TEST-*SettlementE2eProducerTest.xml`을 봅니다.
  - pytest는 `--junitxml=build/e2e/pytest-e2e.xml`로 결과를 남깁니다.
  - 둘 다 `python3`(표준 라이브러리 `xml.etree`)로 tests, skipped, failures, errors를 읽습니다. Java는 tests ≥ 1, pytest는 tests ≥ 5이고, 두 쪽 모두 skipped = failures = errors = 0이어야 합니다. 아니면 실패입니다.
  - 그래서 단계 1의 `./gradlew test`가 환경 변수 조건으로 생산자를 건너뛰어도, 단계 3이 실제 실행을 증명합니다.
- **기다림과 생존 확인**
  - 신호 파일을 기다리는 동안 1초마다 확인합니다. pytest는 Java 그룹의 생존을 확인하는데, `run-e2e.sh`가 PGID를 `D/producer.pid`에 적고 pytest가 `kill -0`에 해당하는 확인을 합니다. Java는 `D/consumer.alive` 갱신을 봅니다.
  - 상대가 죽으면 바로 실패하고 상대 로그의 끝 40줄을 출력합니다.
  - 한도는 phase1 180초, ingest1 30초, phase2 30초, 생산자 종료 60초입니다.
- **생산자 전제**
  - `@SpringBootTest`라 Redis(`.env`의 `REDIS_HOST`·`REDIS_PORT`, `SPRING_DATA_REDIS_DATABASE`)와 U3 시험 키(Gradle 작업)가 필요합니다. 단계 1과 같은 환경입니다.
  - 순번은 `record()`가 사건 UUID만 돌려주므로, 같은 트랜잭션 안에서 `SELECT sequence FROM settlement_event WHERE event_id = ?`로 읽습니다.
  - X가 기록을 마친 뒤에 Y가 시작하도록 `CountDownLatch`로 순서를 맞춥니다.
- **시간에 민감한 단정**
  - 1회 수집의 단정은 수집 직후 같은 테스트에서 합니다. 빈틈 대기 2초보다 짧은 시간 안입니다. 시험이 수집 시작 시각과 단정 시각을 재서, 2초를 넘으면 그 단정을 다시 실행하지 않고 실패로 둡니다.
  - s1은 EXPIRED를 거쳐도 RESOLVED가 되므로 최종 결과는 같습니다. 주기 실행은 단계 3에서 끕니다(`SETTLEMENT_INGESTION_ENABLED=false`, 수집은 시험이 직접 부름).
- **pytest 표시**: `pyproject.toml`의 `addopts`에 `-m "not e2e"`를 더해, 단계 2의 일반 실행과 80% 커버리지 하한에서 e2e를 뺍니다. 단계 3은 `-m e2e`와 `--no-cov`로 실행합니다.
- **MySQL 버전과 CI 범위**
  - CI 작업은 `mysql:8.4` 하나이고, 이 워크플로는 `feature-try-ai-dlc` 대상 PR에서는 돌지 않습니다. 그래서 U9 단위 확인 근거는 로컬 실행 결과입니다.
  - 로컬 MySQL 8.4에서 단계 3을 실행하고 출력을 PR에 붙입니다. MySQL 8.0.41 컨테이너가 로컬에 있으면 같은 절차를 실행합니다. 없으면 실행하지 않은 것으로 기록합니다.
  - 워크플로 변경은 범위 밖입니다(사람의 결정).

## 3. 무엇을 증명하는지

이 단계는 워킹 스켈레톤의 연결 하나하나를 실제로 지나갑니다.
- Spring 트랜잭션(실제 예약 API와 U2 기록 기능)
- MySQL 아웃박스
- Python 수집
- 원천 거래와 수수료율 고정(U8)

늦은 커밋과 롤백 순번은 계약 1.1절의 핵심 가정을 실제 MySQL 자동 증가 동작으로 확인합니다. U9 단위 확인 때 사람이 이 단계의 출력을 보고 스켈레톤을 승인합니다.

## 4. 배포와 되돌리기

- 배포 순서: Alembic `0002` → 정산 서비스 재기동. 수집은 `SETTLEMENT_INGESTION_ENABLED=true`일 때만 켭니다(기본 꺼짐).
- 되돌리기: 수집을 끄면(설정) 사건은 아웃박스에 그대로 쌓이고, 다시 켜면 확정 위치부터 이어서 처리합니다. 앱만 이전 버전으로 되돌려도 U9 표는 쓰이지 않을 뿐 그대로입니다. 표는 지우지 않습니다(NFR5).
