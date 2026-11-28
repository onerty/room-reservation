# U9 인프라 명세: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-design/`(logical-components.md, security-design.md, scalability-design.md, reliability-design.md), `construction/u9-source-ingestion/functional-design/`(entities.md, functional-spec.md), `inception/domain-design/components.md`(SourceTransactionIngestion), `inception/domain-design/decisions.md`(ADR-001, ADR-002)
>
> 새 서버·외부 서비스는 없습니다. 기존 정산 서비스(U8) 프로세스 안에 수집 주기 작업과 관리자 API가 더해지고, 정산 스키마에 표 10개가 생깁니다.

## Deployment

| Facet | Choice | Rationale |
|---|---|---|
| Compute model | 기존 정산 서비스 프로세스(FastAPI, uvicorn). 수집은 그 안의 주기 작업 | ADR-001, tech-stack |
| Networking | 변화 없음. 관리자 API는 정산 서비스의 `/api/v1/admin/...` | C7 |
| Storage | 정산 스키마에 U9 표(Alembic `0002`). 기존 스키마는 읽기만 | entities.md, ADR-002 |
| 배포 순서 | Alembic `0002` → 서비스 재기동 → 수집 켜기 | cicd-pipeline 4절 |
| Environments | 로컬·검증·끝단 간: 격리 스키마. 운영: 범위 밖(설정 방법만) | Main 격리 규칙 |
| IaC | 없음 | 운영 국면 범위 밖 |
| Resource sizing | 변화 없음(연결 풀 U8 그대로, 수집은 연결 하나) | performance-design |

## Infrastructure Services

| Service | Role | Configuration | Notes |
|---|---|---|---|
| MySQL 8.4(로컬)·8.0.41(검증) | database | 정산 스키마 U9 표. 수집 트랜잭션은 REPEATABLE READ, 세션 잠금 대기 5초(실행 동안만) | U8 세션 UTC 그대로 |
| 기존 스키마(`SETTLEMENT_SOURCE_SCHEMA`) | shared schema(읽기) | `settlement_event`, `payment`, `payment_cancel`, `reservation`을 잠금 없는 SELECT로 읽음 | 운영 계정 권한 부여는 사람(ADR-002) |

## 환경 변수

| 이름 | 필수 | 기본값 | 용도 |
|---|---|---|---|
| `SETTLEMENT_SOURCE_SCHEMA` | 수집·대사를 쓰면 예 | - | 기존 스키마 이름(식별자 검증) |
| `SETTLEMENT_INGESTION_ENABLED` | 아니요 | `false` | 주기 수집 켜기 |
| `SETTLEMENT_INGESTION_INTERVAL_SECONDS` | 아니요 | `60` | 수집 주기(10~3600) |
| `SETTLEMENT_GAP_WAIT_SECONDS` | 아니요 | `600` | 빈틈 대기(1~86400). 측정 결과로 확정(NFR7.27) |
| `SETTLEMENT_INGESTION_BATCH_SIZE` | 아니요 | `500` | 한 번에 읽는 건수(1~5000) |
| `SETTLEMENT_OPERATION_STARTED_AT` | 아니요 | 없음 | 운영 시작 시각(UTC ISO 8601). B7 직전 사람이 정함 |

- `.env.sample`과 `.gitignore`는 사람의 파일이라 바꾸지 않습니다. 변수 이름은 README(정산 서비스)와 PR 본문에 적습니다.
- 값이 형식에 맞지 않으면 시작 때 설정 오류로 멈춥니다(U8 `ConfigError`).

## Shared Infrastructure

| 공유 대상 | 공유하는 쪽 | U9의 영향 |
|---|---|---|
| 기존 스키마 아웃박스·결제·환불·예약 표 | Spring 앱 전부(쓰기), 정산 서비스(읽기) | 잠금 없는 읽기만 함(NFR6.22). 쓰기 흐름을 막지 않음 |
| 정산 스키마 `settlement_lock` | U8 수수료율 등록, U9 수집·관리자 처리 | 새 이름 행 `source_ingestion`. U8 잠금 행과 독립 |
| 정산 서비스 연결 풀 | 요청 처리와 수집 | 수집이 실행마다 연결 하나를 씀. 세션 변수는 복원하거나 연결을 무효화함 |
