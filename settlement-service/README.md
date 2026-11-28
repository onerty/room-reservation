# 정산 서비스 (settlement-service)

숙소 운영자 정산 기능의 Python 서비스입니다. 지금은 공통 골격(설정, DB, 인증, 오류 형식, 상태 확인, Alembic)과
플랫폼 수수료율 버전 관리(U8)만 들어 있습니다.

- Python 3.14(`.python-version`), 의존성 도구 [uv](https://docs.astral.sh/uv/)
- FastAPI, SQLAlchemy 2, PyMySQL, Alembic, PyJWT
- API
  - `POST /api/v1/admin/commission-rates`: 수수료율 버전 등록(관리자 토큰 필요)
  - `GET /api/v1/admin/commission-rates`: 수수료율 버전 목록(적용 시작 시각 내림차순, 관리자 토큰 필요)
  - `GET /health`: 상태 확인(인증 없음, DB 연결되면 200, 아니면 503)

## 환경 변수

| 이름 | 필수 | 예 / 기본값 | 용도 |
|---|---|---|---|
| `SETTLEMENT_DB_URL` | 예 | `mysql+pymysql://<user>:<password>@127.0.0.1:3306/yeogi_settlement` | 앱 계정 접속 |
| `SETTLEMENT_MIGRATION_DB_URL` | 아니요 | 없으면 `SETTLEMENT_DB_URL` | Alembic 실행 계정 |
| `SETTLEMENT_JWT_PUBLIC_KEYS_DIR` | 예(앱 실행 시) | `./local-keys` | JWT 검증용 공개 키 디렉터리(`<kid>.pem`) |
| `SETTLEMENT_PORT` | 아니요 | `8086` | 로컬 실행 포트(아래 명령에서 씀) |

- 비밀번호에 특수 문자가 있으면 URL 인코딩해서 넣습니다(`python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1], safe=""))' '<비밀번호>'`).
- 실제 값은 저장소에 올리지 않습니다. 셸에서 내보내거나 `.gitignore`된 저장소 루트 `.env`에 둡니다.
- 기존 앱이 8081~8085를 쓰므로 기본 포트는 8086입니다.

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
