# CI/CD 파이프라인: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-design/reliability-design.md`(4·6·7절), `construction/u8-commission-policy/nfr-design/performance-design.md`(3절), `construction/u8-commission-policy/nfr-design/security-design.md`(5·6절), `construction/u8-commission-policy/nfr-design/logical-components.md`(3절 검증용 격리 스키마), `construction/u8-commission-policy/nfr-design/scalability-design.md`, `construction/u8-commission-policy/nfr-design/observability-design.md`, `construction/u8-commission-policy/functional-design/functional-spec.md`(7절), `inception/domain-design/components.md`, `inception/contract-design/contract-summary.md`
>
> 배포 파이프라인은 없습니다(운영 국면 범위 밖). U8은 `scripts/verify.sh`의 `stage_python`과 CI의 Python 설치 단계를 정합니다. U1이 만든 `stage_spring`은 고치지 않습니다(NFR8.1).

## 1. `stage_python` 순서

`stage_spring`처럼 서브셸 함수로 만들어, 환경 변수와 `trap`이 다른 단계에 새지 않게 합니다.

| 순서 | 작업 | 실패 조건 |
|---|---|---|
| 1 | `settlement-service/pyproject.toml`이 없으면 "Python 검증 단계 건너뜀" 한 줄을 출력하고 끝냄 | - |
| 2 | `uv`가 있는지 확인 | 없음(설치 안내 출력). 건너뛰지 않음 |
| 3 | `DB_URL`을 `stage_spring`과 같은 정규식으로 읽어 호스트·포트·질의 문자열을 얻음. 값은 출력하지 않음 | 형식을 읽을 수 없음 |
| 4 | 정산 격리 스키마 이름 = `${VERIFY_DB_NAME:-yeogi_verify}_stl`. `VERIFY_DB_NAME` 형식 검사는 `stage_spring`과 같고, 결과 이름이 원래 스키마·`DB_NAME`·`yeogi_settlement`와 같으면 멈춤 | 이름 규칙 위반 |
| 5 | `mysql_cli`(마이그레이션 계정)로 정산 격리 스키마를 지우고 다시 만듦(`utf8mb4`, `utf8mb4_0900_ai_ci`). 종료·중단 시 지우는 `trap` 설치 | 권한 부족 |
| 6 | `SETTLEMENT_DB_URL`, `SETTLEMENT_MIGRATION_DB_URL`을 `mysql+pymysql://<인코딩한 사용자>:<인코딩한 비밀번호>@<호스트>:<포트>/<정산 격리 스키마>`로 만들어 이 서브셸에만 내보냄. 인코딩은 Python 표준 라이브러리로 함 | - |
| 7 | `cd settlement-service` 후 `uv sync --locked` | 잠금 파일과 불일치, 설치 실패 |
| 8 | `uv run ruff check .`, `uv run ruff format --check .` | 린트·형식 위반 |
| 9 | `uv run alembic upgrade head` (정산 격리 스키마) | 실패 |
| 10 | `uv run pytest --cov=<패키지> --cov-report=term-missing --cov-fail-under=80` | 테스트 실패 또는 줄 커버리지 80% 미만 |
| 11 | 정산 격리 스키마 정리(`trap`) | 정리 실패 시 종료 코드 1 |

- 시험용 RSA 키는 pytest가 실행 중에 만들어 임시 디렉터리에 두고 지웁니다. 검증에 키 파일이나 비밀값이 필요 없습니다.
- 동시성 테스트(scalability-design 4절)와 시간대 테스트(reliability-design 8절)는 9단계 스키마에서 실제 MySQL로 실행합니다. 테스트 사이 데이터 정리는 테스트 코드가 합니다(마이그레이션이 아니므로 NFR5.2와 무관).
- 성능 측정값(performance-design 3절)은 pytest 출력에 남깁니다. 실패 조건은 10배 상한과 질의 방식뿐입니다.
- 커버리지 80%는 `feature` 범위의 하한(org.md Testing Posture)입니다. 기존 Java의 변경분 커버리지 검사(`diff-coverage.py`)와 별도로, 정산 서비스 패키지 전체에 적용합니다.

### 여러 브랜치 동시 검증

- 정산 격리 스키마 이름이 `VERIFY_DB_NAME`에서 파생되므로, 브랜치마다 `VERIFY_DB_NAME`을 다르게 주면 Spring·Python 스키마가 모두 분리됩니다(project.md, #13).
- 다만 #13·#25가 병합되기 전에는 다른 작업 공간과 동시에 검증하지 않습니다(사람 지시, 2026-11-28). U8 검증은 그 PR들이 병합된 뒤, 사람에게 알리고 실행합니다.

## 2. CI 워크플로 변경 (`.github/workflows/main.yml`)

| 변경 | 내용 | 근거 |
|---|---|---|
| uv 설치 | `Run Tests` 앞에 `astral-sh/setup-uv` 단계 추가(캐시 사용, 잠금 파일 기준) | TS-U8-3, TS-U8-13 |
| Python 설치 | 같은 단계에서 `settlement-service/.python-version`의 버전(3.14)을 `uv python install`로 설치 | TS-U8-2, bolt-plan "CI에서도 같은 버전" |
| MySQL 클라이언트 | 추가하지 않음. 기존 `MYSQL_CONTAINER` 경로(`mysql_cli`의 docker 실행)를 그대로 씀 | U1 CI 설정 재사용 |
| 트리거 | 바꾸지 않음. 현재 `feature-try-ai-dlc` push와 `main`·`dev` 대상 PR에서 실행 | #28 결정(단위 PR은 로컬 검증) 유지 |
| 비밀값 | 추가 없음. `SETTLEMENT_*`는 `verify.sh`가 `DB_*`에서 만듦 | NFR6.4 |

## 3. 단계와 판정

| 단계 | 판정 | 실행 위치 |
|---|---|---|
| `stage_spring` | U1 기준 그대로 | 로컬, CI |
| `stage_python` | 1절 2~11단계 모두 성공 | 로컬, CI |
| `stage_e2e` | U9 전까지 건너뜀 한 줄 출력 | - |
| 기준선 키트 `scripts/baseline/` | 회귀 0건(이전 PASS 항목 유지) | 로컬, PR 본문 첨부 |

## 4. 배포와 되돌리기

- 배포 단계는 없습니다. 운영 배포 방식은 운영 국면에서 정합니다.
- 스키마 되돌리기: 검증 스키마는 매번 새로 만들고 지우므로 되돌릴 필요가 없습니다. 로컬 개발 스키마에서 U8 리비전을 되돌려야 하면 `uv run alembic downgrade base`를 씁니다. 이는 개발용이며 운영 절차가 아닙니다(reliability-design 6절).
- 코드 되돌리기: U8 PR을 되돌리면 기존 Spring 코드와 스키마는 영향이 없습니다(NFR8.1).
