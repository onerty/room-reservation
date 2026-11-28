# 기술 스택 결정: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1~WF4, 7절), `construction/u8-commission-policy/functional-design/rules.md`(BR1~BR4), `inception/requirements-analysis/requirements.md`(NFR2, NFR5, NFR6, NFR8), `inception/contract-design/contract-summary.md`(C4, C7, C9, 4절), `inception/domain-design/decisions.md`(ADR-002, ADR-004, ADR-005, ADR-009, ADR-015), `inception/delivery-planning/bolt-plan.md`(B2, 검증 스크립트), `codekb/room-reservation-fork/technology-stack.md`
>
> U8은 Python 정산 서비스의 첫 단위라 U9~U11이 함께 쓸 기술 기반을 여기서 정합니다. 실행 기준(github-tracking)이 이 단계에 배정한 결정은 Python 버전·의존성 도구 고정과 정산 서비스 디렉터리 이름입니다.
> 모두 바꾸기 쉬운 구현 사항이라 질문 없이 기본값으로 정하고 근거를 남겼습니다(project.md Corrections). U8 Code Generation 계획 승인 때 다시 확인할 수 있습니다.

## 현재 상태 (확인한 사실)

- 저장소에 Python 코드와 패키지 관리 파일이 없습니다(technology-stack.md).
- 개발 PC에는 `uv` 0.9.18과 Python 3.13.5, 3.14.0, 3.15.2가 있습니다.
- `scripts/verify.sh`에 `stage_python`, `stage_e2e` 자리가 있고, 아직 건너뛴다는 한 줄만 출력합니다(U1 TS-U1-9).
- CI(`.github/workflows/main.yml`)는 MySQL 8.4 서비스와 Java 17을 설치하고 `./scripts/verify.sh`를 실행합니다. Python 설치 단계는 없습니다.

## 결정

| ID | 결정 | 선택 | 근거 |
|---|---|---|---|
| TS-U8-1 | 정산 서비스 디렉터리 | 저장소 루트의 `settlement-service/` | bolt-plan "검증 스크립트"의 기본값. Gradle 모듈(`yeogi-*`)과 섞이지 않게 루트에 따로 둡니다 |
| TS-U8-2 | Python 버전 | 3.14. `settlement-service/.python-version`에 `3.14`, `pyproject.toml`에 `requires-python = ">=3.14,<3.15"` | 2025년 10월 정식 출시 후 1년이 지나 FastAPI·SQLAlchemy·Pydantic이 모두 지원합니다. 3.15는 출시 직후라 의존성 호환 위험이 있습니다 |
| TS-U8-3 | 의존성 관리 도구 | `uv`, 잠금 파일 `uv.lock`을 커밋. 설치는 `uv sync --locked`, 실행은 `uv run` | bolt-plan "Python 버전과 의존성 고정". 잠금 파일로 로컬과 CI가 같은 버전을 씁니다. 개발 PC에 이미 있습니다 |
| TS-U8-4 | API 계층 | FastAPI, 요청·응답 모델은 Pydantic v2, 서버는 Uvicorn | ADR-004 |
| TS-U8-5 | 데이터 접근 | SQLAlchemy 2.x 동기 방식, 드라이버 PyMySQL | ADR-004. 관리자 API와 배치 위주라 비동기의 이점이 작고, 동기 방식이 테스트와 트랜잭션 경계가 단순합니다. PyMySQL은 순수 Python이라 별도 C 라이브러리 설치가 없습니다 |
| TS-U8-6 | 마이그레이션 | Alembic, 정산 전용 스키마에만 적용. 리비전은 `settlement-service/migrations/` | ADR-002, ADR-009, unit-of-work U1 경계(정산 전용 스키마는 U8~U11이 Alembic으로 관리) |
| TS-U8-7 | 토큰 검증 | PyJWT(`cryptography` 포함), 알고리즘은 RS256만 허용 | 계약 C4. 보안 요구사항 NFR6.2 |
| TS-U8-8 | 테스트 | pytest, FastAPI TestClient(httpx), pytest-cov. 실제 MySQL의 격리 스키마에서 실행 | 기존 Spring 테스트도 실제 MySQL을 씁니다. MySQL 잠금·유일 제약 동작(BR2.4, BR2.5)은 실제 DB에서만 확인됩니다 |
| TS-U8-9 | 린트·포매터 | Ruff(린트와 포맷) | org.md Code Style(Python은 Black 또는 Ruff). 하나로 둘 다 처리합니다 |
| TS-U8-10 | 저장소 | 기존 MySQL 서버의 정산 전용 스키마. 기본 이름 `yeogi_settlement`, 설정으로 바꿀 수 있음 | ADR-002 |
| TS-U8-11 | 설정 주입 | 환경 변수(`SETTLEMENT_` 접두사)로 받고, 저장소에 기본 비밀값을 두지 않습니다. 이름은 security-requirements NFR6.4에 적습니다 | 구현 단계 Security 규칙 |
| TS-U8-12 | 검증 스크립트 | `verify.sh`의 `stage_python`을 채웁니다. `settlement-service/pyproject.toml`이 있으면 `uv sync --locked`, `ruff check`, `ruff format --check`, Alembic 적용, `pytest`(커버리지 80% 미만이면 실패)를 차례로 실행합니다. `uv`나 MySQL이 없으면 실패합니다 | bolt-plan "단계 2, Python", 실행 기준(단위마다 자기 단계를 추가, 건너뛰어 통과 처리 금지) |
| TS-U8-13 | CI 반영 | CI에 `astral-sh/setup-uv`로 uv를 설치하고 `uv python install`로 `.python-version`의 버전을 설치하는 단계를 `./scripts/verify.sh` 앞에 추가합니다 | 실행 기준이 U8 Code Generation에 배정. bolt-plan "CI에서도 같은 버전을 설치" |

### TS-U8-5 대안 비교

| 대안 | 장점 | 단점 | 판단 |
|---|---|---|---|
| **A. SQLAlchemy 동기 + PyMySQL (선택)** | 트랜잭션 경계와 테스트가 단순합니다. FastAPI는 동기 처리 함수를 스레드 풀에서 실행합니다 | 동시 요청이 많으면 스레드를 씁니다 | 관리자 API 규모에 충분해 선택 |
| B. SQLAlchemy 비동기 + aiomysql/asyncmy | 동시 처리량이 높습니다 | 세션 수명과 잠금 처리, 테스트 설정이 복잡해집니다. U9 수집 배치에는 이점이 없습니다 | 거절 |
| C. mysqlclient 드라이버 | 빠릅니다 | MySQL C 클라이언트 라이브러리 설치가 필요해 CI와 개발 PC 설정이 늘어납니다 | 거절 |

### TS-U8-3 대안 비교

| 대안 | 장점 | 단점 | 판단 |
|---|---|---|---|
| **A. uv + uv.lock (선택)** | 버전 설치와 잠금을 한 도구로 합니다. 빠릅니다 | 팀이 새 도구를 알아야 합니다 | 선택 |
| B. pip + requirements.txt | 익숙합니다 | 간접 의존성까지 고정하려면 pip-tools가 따로 필요하고, Python 버전 고정은 별도입니다 | 거절 |
| C. Poetry | 잠금 파일을 지원합니다 | 개발 PC에 설치되어 있지 않고, Python 버전 설치를 하지 않습니다 | 거절 |

## 후속 단계로 넘기는 사항

| 단계 | 사항 |
|---|---|
| NFR Design | 등록 직렬화(BR2.5)의 잠금 방식, 등록 시각 기준 시계, 공통 오류 처리와 인증 의존성의 구조 |
| Infrastructure Design | 정산 스키마 접속 계정과 권한, 로컬·CI에서 격리 스키마 이름과 정리 방법, `.env` 항목 |
| Code Generation | 패키지 구조, 의존성 버전 범위와 `uv.lock`, Alembic 첫 리비전, `verify.sh`·CI 수정 |
