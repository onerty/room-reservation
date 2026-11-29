# 정산 서비스 (settlement-service)

숙소 운영자 정산 기능의 Python 서비스입니다. 지금은 공통 골격(설정, DB, 인증, 오류 형식, 상태 확인, Alembic)과
플랫폼 수수료율 버전 관리(U8), 원천 거래 수집과 대사(U9), 정산서(U10), 정산 이의(U11)가 들어 있습니다.

- Python 3.14(`.python-version`), 의존성 도구 [uv](https://docs.astral.sh/uv/)
- FastAPI, SQLAlchemy 2, PyMySQL, Alembic, PyJWT
- API
  - `POST /api/v1/admin/commission-rates`: 수수료율 버전 등록(관리자 토큰 필요)
  - `GET /api/v1/admin/commission-rates`: 수수료율 버전 목록(적용 시작 시각 내림차순, 관리자 토큰 필요)
  - `GET /health`: 상태 확인(인증 없음, DB 연결되면 200, 아니면 503)
  - U9 관리자 API(모두 관리자 토큰 필요, 수집 설정이 없으면 503)
    - `GET /api/v1/admin/quarantined-events`, `POST /api/v1/admin/quarantined-events/{eventId}/resolution`: 격리 사건 목록과 재처리·제외
    - `GET /api/v1/admin/attribution-reviews`, `POST /api/v1/admin/attribution-reviews/{id}/resolve`: 귀속 확인 건 목록과 귀속 지정·제외
    - `GET /api/v1/admin/reconciliation?from=&to=`: 수집 위치와 대사 결과(KST 날짜)
    - `POST /api/v1/admin/reconciliation/gaps/{sequence}/confirm-rollback`: 만료 빈틈을 롤백으로 확인
  - U10 정산서 API
    - 관리자(ADMIN 토큰)
      - `GET /api/v1/admin/statements?targetMonth=&status=&overdue=&limit=&offset=`, `GET /api/v1/admin/statements/{id}`
      - `POST /api/v1/admin/statements/drafts` `{"targetMonth": "YYYY-MM"}`: 끝난 달의 초안 생성·재생성
      - `POST /api/v1/admin/statements/{id}/confirm`: `If-Match: <version>`, 관련 대사 경고가 있으면 `{"overrideReason": "..."}`
      - `POST /api/v1/admin/statements/{id}/payout-records`: `If-Match`, `{"recordType": "PAID" 또는 "RECOVERED", "memo": "..."}`
    - 호스트(HOST 토큰, 자기에게 귀속된 확정 이후 정산서만): `GET /api/v1/host/statements`, `GET /api/v1/host/statements/{id}`
  - U11 이의 API
    - 호스트(HOST 토큰): `POST /api/v1/host/statements/{id}/disputes` `{"content": "..."}`(1~2,000자)
      - 자기에게 귀속된 확정 후 처리 전 정산서만 받습니다. 남의 것·초안·없는 정산서는 404 `NOT_FOUND`입니다.
      - 409 `DISPUTE_NOT_ALLOWED`(지급·회수 완료), 409 `DISPUTE_ALREADY_OPEN`(처리 중인 이의가 있음)
    - 관리자(ADMIN 토큰)
      - `GET /api/v1/admin/disputes?status=&statementId=&limit=&offset=`: 접수순 목록(limit 기본 50, 최대 200)
      - `POST /api/v1/admin/disputes/{id}/decision` `{"decision": "APPROVE" 또는 "REJECT", "reason": "...", "adjustmentAmount": 정수}`
        - 승인에는 0이 아닌 금액이 필요하고, 반려에는 금액을 넣지 않습니다. 승인하면 정산서에 DISPUTE 조정이 붙습니다.
        - 404 `NOT_FOUND`, 409 `DISPUTE_ALREADY_DECIDED`, 409 `STATEMENT_ALREADY_PROCESSED`(지급·회수 완료 뒤 승인)

## 환경 변수

| 이름 | 필수 | 예 / 기본값 | 용도 |
|---|---|---|---|
| `SETTLEMENT_DB_URL` | 예 | `mysql+pymysql://<user>:<password>@127.0.0.1:3306/yeogi_settlement` | 앱 계정 접속 |
| `SETTLEMENT_MIGRATION_DB_URL` | 아니요 | 없으면 `SETTLEMENT_DB_URL` | Alembic 실행 계정 |
| `SETTLEMENT_JWT_PUBLIC_KEYS_DIR` | 예(앱 실행 시) | `./local-keys` | JWT 검증용 공개 키 디렉터리(`<kid>.pem`) |
| `SETTLEMENT_PORT` | 아니요 | `8086` | 로컬 실행 포트(아래 명령에서 씀) |
| `SETTLEMENT_SOURCE_SCHEMA` | 아니요 | `yeogi-v2` | 기존 서비스 스키마 이름(아웃박스·결제·환불·예약을 읽기만 함). 없으면 수집·대사 기능이 꺼짐 |
| `SETTLEMENT_INGESTION_ENABLED` | 아니요 | `false` | `true`이면 앱 안에서 주기 수집을 실행 |
| `SETTLEMENT_INGESTION_INTERVAL_SECONDS` | 아니요 | `60` (10~3600) | 수집 주기 |
| `SETTLEMENT_GAP_WAIT_SECONDS` | 아니요 | `600` (1~86400) | 순번 빈틈을 늦은 커밋으로 기다리는 시간. 운영 값은 측정 최대 지연×10과 10분 중 큰 값 |
| `SETTLEMENT_INGESTION_BATCH_SIZE` | 아니요 | `500` (1~5000) | 한 번에 읽는 아웃박스 행 수 |
| `SETTLEMENT_STATEMENT_JOBS_ENABLED` | 아니요 | `false` | `true`이면 앱 안에서 정산서 작업(끝난 달 초안 생성, 확정 후 환불·늦은 거래 반영)을 주기 실행 |
| `SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS` | 아니요 | `300` (60~3600) | 정산서 작업 주기 |
| `SETTLEMENT_OPERATION_STARTED_AT` | 아니요 | `2026-12-01T00:00:00+09:00` | 운영 시작 시각(시간대 필수). 그 전 환불은 충돌로 격리하고, 대사 원천 쪽은 그 뒤만 셈 |

- 비밀번호에 특수 문자가 있으면 URL 인코딩해서 넣습니다(`python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1], safe=""))' '<비밀번호>'`).
- 실제 값은 저장소에 올리지 않습니다. 셸에서 내보내거나 `.gitignore`된 저장소 루트 `.env`에 둡니다.
- 기존 앱이 8081~8085를 쓰므로 기본 포트는 8086입니다.
- 앱 계정은 기존 스키마에 SELECT만 하면 됩니다. 앱은 기존 스키마로 가는 문장이 잠금 없는 SELECT인지 실행 전에 확인합니다.
- 수집을 한 번만 돌리려면 `uv run python -m settlement.source_ingestion`를 씁니다(같은 환경 변수 사용).
- 정산서 작업을 한 번만 돌리려면 `uv run python -m settlement.statement generate --month YYYY-MM` 또는 `uv run python -m settlement.statement reflect`를 씁니다.
- 운영 시작 시각(`SETTLEMENT_OPERATION_STARTED_AT`)은 U9와 U10이 같이 씁니다. U10은 그 시각이 속한 KST 월보다 이른 달은 정산하지 않습니다.

## 로컬 실행

정산 전용 스키마를 먼저 만듭니다(`utf8mb4`, `utf8mb4_0900_ai_ci`).

```sql
CREATE DATABASE yeogi_settlement CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

```bash
cd settlement-service
uv sync --locked
uv run alembic upgrade head
uv run uvicorn settlement.main:app --port "${SETTLEMENT_PORT:-8086}" --no-access-log
```

시작할 때 설정, 공개 키, DB 연결, Alembic 리비전(head와 같은지)을 확인하고, 하나라도 실패하면 원인을 로그에 남기고 멈춥니다.
마이그레이션은 자동으로 적용하지 않으므로 `alembic upgrade head`를 먼저 실행합니다.

## 시험용 키 만들기

U3(IdentityAccess)가 생기기 전에는 로컬에서 직접 만든 키 쌍을 씁니다. 파일 이름(확장자 제외)이 `kid`입니다.
`local-keys/`는 `.gitignore`에 들어 있습니다.

```bash
cd settlement-service
mkdir -p local-keys
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out local-keys/dev-key-1.private.pem
openssl rsa -in local-keys/dev-key-1.private.pem -pubout -out local-keys/dev-key-1.pem
rm local-keys/dev-key-1.private.pem   # 토큰을 직접 발급할 때만 개인 키를 남기고, 키 디렉터리 밖에 둡니다
export SETTLEMENT_JWT_PUBLIC_KEYS_DIR=./local-keys
```

- 키 디렉터리에는 공개 키(`*.pem`)만 둡니다. 개인 키 파일이 `*.pem`으로 남아 있으면 공개 키로 읽지 못해 시작이 실패합니다.
- 키는 RSA 2048비트 이상이어야 하고, `kid`는 `^[A-Za-z0-9_.-]{1,64}$`를 따라야 합니다.
- 토큰은 RS256, `iss`는 `yeogi-identity`, 필수 클레임은 `sub`, `typ`(ADMIN·HOST·CUSTOMER), `iat`, `exp`, `jti`입니다.

## 테스트

작업 공간 루트에서 실행합니다.

```bash
# DB 없는 단위 테스트
uv run --directory settlement-service pytest -m "not db" tests

# 린트와 형식 검사
uv run --directory settlement-service ruff check . && uv run --directory settlement-service ruff format --check .

# 전체(DB 포함): 격리 스키마 생성, 마이그레이션, pytest와 커버리지 80% 하한, 끝나면 스키마 삭제
VERIFY_DB_NAME=yeogi_verify_<브랜치 요약> ./scripts/verify-settlement.sh
```

- `db` 테스트는 실제 MySQL이 필요합니다. `SETTLEMENT_DB_URL`이 없으면 건너뛰지 않고 실패합니다.
- `verify-settlement.sh`는 `.env` 또는 환경 변수의 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`로 접속하고, 스키마
  `${VERIFY_DB_NAME:-yeogi_verify}_stl`을 만들고 지웁니다. 스키마를 만들 권한이 없는 계정이면
  `MIGRATION_DB_USERNAME`, `MIGRATION_DB_PASSWORD`로 권한 있는 계정을 줍니다. 개발 스키마 이름과 같으면 멈춥니다.
- MySQL 클라이언트(`mysql`)가 PATH에 없으면 `scripts/migration/mysql-cli.sh`가 Docker 컨테이너의 클라이언트를 씁니다.
- 성능 테스트(`perf`)는 측정값을 `[perf]` 줄로 출력합니다. 실패 조건은 목표의 10배(조회 1,000회 20초, 요청 1건 3초)입니다.
- 시험용 RSA 키는 테스트가 실행 중에 만들고 지웁니다.
- U9 DB 테스트는 정산 격리 스키마 이름 뒤에 `_src`를 붙인 기존 스키마 대역을 만들고 지웁니다.
- 끝단 간 시험(`tests/e2e`, 표시 `e2e`)은 평소 실행에서 빠지고 `scripts/e2e/run-e2e.sh`(검증 단계 3)가 실행합니다.
  Spring 생산자 시험과 함께 `${VERIFY_DB_NAME}_e2e`, `${VERIFY_DB_NAME}_e2e_stl` 스키마를 만들고 지웁니다.
- U10 성능 시험(`perf`)의 월 초안 생성은 기본이 축소판(호스트 100명, 거래 1만 건)입니다. 전체 규모(호스트 1,000명, 거래 10만 건, 상한 10분)는 `SETTLEMENT_PERF_FULL=1 VERIFY_DB_NAME=yeogi_verify_<요약> ./scripts/verify-settlement.sh`로 실행합니다.
