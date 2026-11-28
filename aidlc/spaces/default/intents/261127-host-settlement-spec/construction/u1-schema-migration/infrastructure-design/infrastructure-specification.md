# 인프라 명세: U1 u1-schema-migration

> 근거 문서: `construction/u1-schema-migration/nfr-design/security-design.md`, `inception/domain-design/components.md` (기존 서비스가 MySQL 스키마 하나를 공유), `inception/contract-design/contract-summary.md` (C1 아웃박스는 같은 MySQL), `construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md`
>
> 이 프로젝트에는 클라우드 배포 환경이 없습니다(운영 국면은 이번 범위 밖). U1의 인프라는 로컬 Docker Compose와 GitHub Actions의 MySQL이고, 새 자원은 만들지 않습니다.

## Deployment

| Facet | Choice | Rationale |
|---|---|---|
| Compute model | `yeogi-migration`은 한 번 실행하고 끝나는 JVM 프로세스입니다(`bootRun` 또는 boot jar). 상시 실행하지 않습니다 | 마이그레이션은 앱 기동 전 단계입니다(security-design 1절) |
| Networking | 로컬 `127.0.0.1:${DB_PORT}`, CI 서비스 컨테이너 `localhost:3306`. 외부 공개 없음 | 기존 `compose.yaml`, `main.yml`과 같음 |
| Storage | 기존 MySQL 스키마 하나. U1이 추가하는 테이블은 `flyway_schema_history`와 Spring Batch 메타 테이블(`IF NOT EXISTS`)뿐입니다 | ADR-009 |
| Environments | 로컬 개발(`yeogi-v2`), 검증용 격리 스키마(`yeogi_verify`, 기준선 키트는 `yeogi_baseline`), CI | 운영 환경 없음 |
| IaC | 없음. 저장소의 `compose.yaml`과 워크플로 파일이 전부입니다 | 사이드 프로젝트 규모 |
| Resource sizing | 기존과 같음 | 변경 없음 |
| 실행 순서 | `yeogi-migration` 실행 → 성공 시 앱 기동. `scripts/baseline/start-apps.sh`와 `scripts/verify.sh`가 이 순서를 지킵니다 | 다른 앱이 `validate` 모드라 먼저 뜨면 실패합니다 |

## Infrastructure Services

| Service | Role | Configuration | Notes |
|---|---|---|---|
| MySQL (로컬) | database | `mysql:8.4` (`compose.yaml`, 변경 없음) | 기준선 동등성 검증을 실행합니다 |
| MySQL (CI) | database | `mysql:8.0` → `mysql:8.4`로 변경 | 로컬과 버전을 맞춥니다(TS-U1-8) |
| MySQL 8.0 임시 컨테이너 | database (검증 전용) | U1 검증 때 한 번만 `docker run`으로 띄우고 지웁니다 | 8.0 호환 확인용. 저장소 설정에는 넣지 않습니다 |
| Redis | cache | 변경 없음 | U1과 무관 |

## Shared Infrastructure

| Shared Resource | Owner Unit | Consumer Units | Access Boundary |
|---|---|---|---|
| 기존 서비스 MySQL 스키마와 `db/migration` 버전 파일 | U1 (`yeogi-migration`) | U2~U7(기존 스키마를 바꾸는 단위는 여기에 버전 파일을 추가), customer·host·admin·batch(읽기·쓰기, DDL 없음) | 스키마 변경은 `yeogi-migration`만 합니다. 정산 전용 스키마(U8~U11, Alembic)는 별도입니다 |
| `scripts/verify.sh` | U1 (골격과 단계 1) | U2 이후 모든 단위(자기 단계 추가) | 기존 단계를 고치지 않고 추가만 합니다 |
