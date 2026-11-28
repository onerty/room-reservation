# U10 인프라 명세: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-design/`(전체), `construction/u10-settlement-statement/nfr-requirements/`, `construction/u10-settlement-statement/functional-design/functional-spec.md`(2절 API, 3절 흐름), `inception/domain-design/components.md`(외부 의존성), U8·U9 구성(`settlement-service/`, `scripts/verify.sh`, `scripts/verify-settlement.sh`)

U10은 새 인프라를 더하지 않습니다. U8·U9와 같은 정산 서비스 프로세스와 같은 MySQL 정산 스키마를 씁니다.

## 1. 저장소

- Alembic `0003_settlement_statement`
  - 표 8개(entities.md)와 유일·외래 키·검사 제약·인덱스를 만듭니다.
  - `settlement_lock` 행 `statement_jobs`를 넣습니다.
  - 만들기만 하고, 기존 표를 바꾸거나 지우지 않습니다. 마이그레이션 파괴 문장 검사(U8 `test_migrations`)를 통과해야 합니다.
- U9 표에는 쓰지 않습니다. 인덱스가 필요하면 0003에서 추가만 합니다(performance-design 5절: EXPLAIN으로 확인한 뒤).
- Flyway(기존 스키마)는 바꾸지 않습니다. V7은 쓰지 않습니다.

## 2. 환경 변수 (정산 서비스, `settlement-service/README.md`에 기록)

| 이름 | 기본값 | 범위 | 용도 |
|---|---|---|---|
| `SETTLEMENT_STATEMENT_JOBS_ENABLED` | `false` | true/false | 앱 안에서 초안 생성·확정 후 반영 주기 작업 실행 |
| `SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS` | `300` | 60~3600 | 주기 |
| `SETTLEMENT_OPERATION_STARTED_AT` | 없음 | 시간대 있는 ISO 8601 | U9와 공유. 운영 시작 월 하한 |

- 해석은 엄격합니다. 불리언은 true/false/1/0/yes/no(대소문자 무시)만 받고, 주기는 정수 문자열만 받습니다. 운영 시작 시각은 시간대가 있어야 합니다. 그 밖의 값이나 범위를 벗어난 값이면 시작 시 설정 오류로 멈춥니다(U8 시작 확인 방식, 설정 시험).
- 주기 작업을 끈 환경에서도 API(조회, 생성 요청, 확정, 지급 기록)는 동작합니다.

## 3. 실행

- 같은 FastAPI 앱에 관리자·호스트 라우터를 붙입니다(`startup.py`).
- 주기 작업은 수명 주기 안의 asyncio 작업입니다(U9 스케줄러와 같은 방식). 종료할 때는 중단 신호를 보내고 최대 30초 기다립니다.
- 명령줄 한 번 실행: `python -m settlement.statement generate --month YYYY-MM`, `python -m settlement.statement reflect`(시험·운영 수동 실행)

## 4. 보안 구성

- 비밀값은 추가하지 않습니다. DB 접속과 JWT 공개 키는 U8 설정을 그대로 씁니다.
- 앱 계정 권한은 바꾸지 않습니다(정산 스키마 읽기·쓰기는 U8 그대로).
