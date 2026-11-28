# U9 기술 스택 결정: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `codekb/room-reservation-fork/technology-stack.md`, `settlement-service/pyproject.toml`(U8 고정 버전), `construction/u9-source-ingestion/functional-design/`, `inception/domain-design/decisions.md`(ADR-001, ADR-002, ADR-003, ADR-015)

새 Python 의존성은 없습니다. U8이 고정한 버전을 그대로 씁니다.

| 항목 | 결정 | 이유 | 검토한 대안 |
|---|---|---|---|
| 위치 | `settlement-service/src/settlement/source_ingestion/` 새 패키지(모델, 저장소, 사건 검증, 수집, 관리자 API, 대사, C9 조회 함수) | U8 패키지 구성과 같은 방식 | 별도 서비스: 배포 단위만 늘어남 |
| 사건 검증 | pydantic 2 엄격 모델(유형마다 하나, `extra="ignore"`). 정수 범위와 문자열 길이는 열 범위로 둠 | 이미 의존성에 있음. 처음 보는 필드는 무시(C2 처리 규칙) | 직접 검사 코드: 길고 빠뜨리기 쉬움 |
| 저장 | SQLAlchemy 2 ORM과 Core 혼용, 정산 스키마는 U8 `Base`·`UtcDateTime`, Alembic 리비전 `0002` | U8 기반 그대로 | - |
| 기존 스키마 읽기 | 같은 엔진·같은 연결에서 스키마 이름을 붙인 SELECT. 이름은 `SETTLEMENT_SOURCE_SCHEMA` | 같은 서버·같은 계정(ADR-002). 수집 트랜잭션과 같은 연결이라 DB 시각·세션 UTC가 같음 | 두 번째 엔진: 트랜잭션이 둘로 나뉘고 설정이 늘어남 |
| 사건 단위 격리 | SQLAlchemy 저장점(`begin_nested`) | BR3.5. 한 트랜잭션 안에서 사건 하나만 되돌림 | 사건마다 트랜잭션: 확정 위치와 반영이 따로 커밋됨 |
| 직렬 실행 | U8 이름 잠금 행(`settlement_lock`)에 `source_ingestion` 추가, `SELECT … FOR UPDATE` | U8 규칙(행 추가는 리비전) | MySQL `GET_LOCK`: 연결 풀에서 해제 관리가 어려움 |
| 주기 실행 | FastAPI 수명 주기(lifespan)에서 띄우는 주기 작업이 동기 수집 함수를 작업 스레드에서 부름. 설정 `SETTLEMENT_INGESTION_ENABLED`(기본 꺼짐), `SETTLEMENT_INGESTION_INTERVAL_SECONDS`(60). 명령줄 `python -m settlement.source_ingestion`은 한 번 실행 | 새 의존성 없이 프로세스 안에서 실행. 테스트·끝단 간 단계는 한 번 실행을 씀 | APScheduler·cron: 의존성이나 운영 구성이 늘어남 |
| 설정 | `SETTLEMENT_SOURCE_SCHEMA`(수집·대사를 켜면 필수), `SETTLEMENT_GAP_WAIT_SECONDS`(600), `SETTLEMENT_INGESTION_BATCH_SIZE`(500), `SETTLEMENT_OPERATION_STARTED_AT`(선택, UTC ISO 8601) | U8 `config.py`와 같은 방식(환경 변수만, 값 검증) | - |
| 시각 | 빈틈 시각·처리 시각은 DB 현재 시각(U8 `db_utc_now`), 사건 시각은 본문 값. KST 날짜 변환은 `zoneinfo("Asia/Seoul")` | ADR-015. 앱 서버 시계에 기대지 않음 | 앱 시계: 인스턴스마다 다를 수 있음 |
| Spring 쪽 끝단 간 생산자 | yeogi-customer `@SpringBootTest`(U2 기록 기능, 실제 예약 API) | 실제 Spring 트랜잭션·JDBC·MySQL 경로 | Python이 아웃박스 행을 직접 넣음: 연결을 증명하지 못함 |
| 테스트 | pytest(U8 구성, `db` 표시), 실제 MySQL 격리 스키마 | 잠금·저장점·JSON 열은 실제 MySQL에서만 확인됨 | SQLite: MySQL 동작과 다름 |
