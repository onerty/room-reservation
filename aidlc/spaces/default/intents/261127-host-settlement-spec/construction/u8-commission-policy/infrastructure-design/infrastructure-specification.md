# 인프라 명세: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-design/logical-components.md`(1~3절), `construction/u8-commission-policy/nfr-design/security-design.md`(2·5절), `construction/u8-commission-policy/nfr-design/reliability-design.md`(2·4·5절), `construction/u8-commission-policy/nfr-design/scalability-design.md`(1절), `construction/u8-commission-policy/nfr-design/performance-design.md`, `construction/u8-commission-policy/nfr-design/observability-design.md`(3절), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF4), `inception/domain-design/components.md`(외부 의존성: MySQL 정산 전용 스키마), `inception/contract-design/contract-summary.md`(C4 키 배포)
>
> 배포와 운영 환경은 이번 실행의 범위 밖입니다(운영 국면 제외). U8은 로컬 개발과 검증(로컬·CI)에 필요한 인프라만 정합니다. 클라우드 자원은 만들지 않습니다.

## Deployment

| Facet | Choice | Rationale |
|---|---|---|
| 실행 방식 | 로컬 프로세스: `settlement-service/`에서 `uv run alembic upgrade head` 후 `uv run uvicorn <앱 모듈> --port ${SETTLEMENT_PORT:-8086}` | 기존 Spring 앱도 로컬 프로세스로 띄웁니다. 컨테이너 이미지와 배포는 운영 국면 범위 밖 |
| 포트 | 기본 8086 | 기존 앱이 8081~8085를 씁니다(common 8081, admin 8082, customer 8083, host 8084, batch 8085). 기준선 키트처럼 동시 실행할 때 겹치지 않게 환경 변수로 바꿀 수 있습니다 |
| 네트워크 | 로컬 루프백(127.0.0.1)만 사용. MySQL도 `compose.yaml`처럼 127.0.0.1에 바인딩 | 외부 노출 없음. HTTPS는 배포 시 결정(security-requirements 해당 없음) |
| 저장소 | 기존 MySQL 서버(로컬 `compose.yaml` 8.4, CI 서비스 8.4)에 정산 전용 스키마 추가 | ADR-002, TS-U8-10 |
| 환경 | 로컬 개발, 로컬 검증, CI 검증 3가지. 검증은 매번 새 격리 스키마를 만들고 지움 | U1 검증 방식과 같음 |
| IaC | 없음. 스키마는 Alembic, 계정과 권한은 아래 SQL 절차를 문서로 둠 | 배포 대상이 없어 IaC를 둘 곳이 없습니다 |
| 자원 크기 | 단일 프로세스, DB 연결 풀 5(+5) | reliability-design 5절 |

## Infrastructure Services

| Service | Role | Configuration | Notes |
|---|---|---|---|
| MySQL 정산 전용 스키마 | database | 이름 `SETTLEMENT_DB_URL`의 경로(로컬 기본 `yeogi_settlement`). 문자셋 `utf8mb4`, 콜레이션 `utf8mb4_0900_ai_ci`(U1 격리 스키마와 같음). 세션 시간대 `+00:00` | 표: `alembic_version`, `settlement_lock`, `commission_rate_version`. InnoDB 기본 격리 수준(REPEATABLE READ) 유지 |
| 공개 키 디렉터리 | 설정 파일 | `SETTLEMENT_JWT_PUBLIC_KEYS_DIR`, `<kid>.pem`. 저장소에 커밋하지 않음 | U3 전에는 로컬에서 직접 만든 시험용 키를 씁니다. 테스트는 키를 실행 중에 만들어 임시 디렉터리에 둡니다 |

캐시, 큐, 검색, CDN, DNS, 부하 분산기는 쓰지 않습니다(performance-design, scalability-design).

### 환경 변수

| 이름 | 필수 | 예 / 기본값 | 용도 |
|---|---|---|---|
| `SETTLEMENT_DB_URL` | 예 | `mysql+pymysql://<user>:<password>@127.0.0.1:3306/yeogi_settlement` | 앱 계정 접속 |
| `SETTLEMENT_MIGRATION_DB_URL` | 아니요 | 없으면 `SETTLEMENT_DB_URL` | Alembic 실행 계정 |
| `SETTLEMENT_JWT_PUBLIC_KEYS_DIR` | 예(앱 실행 시) | `./local-keys` | 공개 키 |
| `SETTLEMENT_PORT` | 아니요 | `8086` | 로컬 실행 포트 |

- `.env.sample`에 이름만 추가하고 값은 비웁니다. 실제 값은 `.gitignore`된 `.env`에 둡니다(NFR6.4).
- 비밀번호에 특수 문자가 있으면 URL 인코딩해서 넣습니다. `verify.sh`는 이 인코딩을 직접 합니다(cicd-pipeline 1절).

### 계정과 권한 (NFR6.5)

| 계정 | 권한 | 환경 |
|---|---|---|
| 앱 계정 | 정산 전용 스키마에 `SELECT`, `INSERT`, `UPDATE`. `DELETE`와 DDL 권한 없음. 기존 서비스 스키마 권한 없음(U9에서 아웃박스 표 `SELECT`만 추가) | 운영 시작 전 권장 구성 |
| 마이그레이션 계정 | 정산 전용 스키마에 DDL(`CREATE`, `ALTER`, `INDEX`, `REFERENCES`)과 `SELECT`, `INSERT`, `UPDATE` | 운영 시작 전 권장 구성 |
| 로컬·CI | 두 URL에 기존 `DB_USERNAME` 계정(CI는 root)을 함께 씀 | 개발 편의. U1 NFR6.1과 같은 방식 |

- `UPDATE` 권한은 잠금 행의 `SELECT ... FOR UPDATE`에 필요하고(MySQL 8.0.22 이후 `SELECT` 외에 `UPDATE`·`DELETE`·`LOCK TABLES` 중 하나 필요), U10의 정산서 상태 변경에도 필요합니다. 수수료율 버전 표에는 수정 경로가 코드에 없습니다(NFR5.1).
- 운영 계정 생성은 이번 범위에서 자동화하지 않습니다. 운영 시작 준비(OQ6) 때 이 표대로 만듭니다.

## Shared Infrastructure

| Shared Resource | Owner Unit | Consumer Units | Access Boundary |
|---|---|---|---|
| MySQL 서버 | 기존 서비스(U1이 스키마 관리 체계 소유) | U8~U11 | 정산 서비스는 정산 전용 스키마에만 쓰고, 기존 스키마는 U9의 아웃박스 읽기만 |
| 정산 전용 스키마와 Alembic 리비전 체계 | U8 | U9, U10, U11 | 각 단위가 자기 표의 리비전을 이어서 추가. 이미 적용된 리비전은 고치지 않음(NFR5.2) |
| `settlement_lock` 표 | U8 | U9, U10 | 잠금 이름으로 구분. 행 추가는 리비전으로만 |
| 공통 인증·오류·DB 기반 코드 | U8 | U9, U10, U11 | 계약(C4, C7 공통 규칙)을 바꾸려면 소유 단위 변경으로 진행 |
| 검증 스크립트 `scripts/verify.sh` | U1(골격) | U8(`stage_python`), U9(`stage_e2e`) | 자기 단계 함수만 수정 |
