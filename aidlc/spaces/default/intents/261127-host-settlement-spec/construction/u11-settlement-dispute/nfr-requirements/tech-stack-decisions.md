# U11 기술 스택 결정: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

U10과 같은 스택을 씁니다. 새 의존성은 없습니다.

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·프레임워크 | Python 3.14, FastAPI, SQLAlchemy 2, pydantic 2, Alembic(정산 서비스) | 기존 서비스 |
| 위치 | 새 패키지 `settlement/dispute/`(models, service, api), 라우터를 `startup.py`에 연결 | U10 `statement/`와 같은 구조 |
| 트랜잭션 | U10 정산서 세션 팩토리(READ COMMITTED) + `session.begin()`. 결정은 이의 행 `FOR UPDATE` 뒤 U10 `add_adjustment`(정산서 행 잠금) | BR3.1, U10 이의 조정 규칙 |
| 스키마 | Alembic 0004(표 두 개, 만들기만) | entities.md, 기존 서비스 Flyway 변경 없음 |
| 인증 | 기존 `require_host`·`require_admin` | NFR6.31, NFR6.32 |
| 정합성 | U10 `consistency` 점검에 이의 불변식 추가(U11 모듈 함수, 시험 끝 자동 점검에 포함) | NFR4.4 |
