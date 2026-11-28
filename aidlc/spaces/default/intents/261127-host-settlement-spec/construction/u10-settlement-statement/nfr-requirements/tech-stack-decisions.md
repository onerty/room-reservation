# U10 기술 스택 결정: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

U8·U9와 같은 스택을 씁니다. 새 의존성은 없습니다.

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·프레임워크 | Python 3.14, FastAPI | ADR-004, U8에서 고정 |
| 저장소·접근 | MySQL 정산 스키마, SQLAlchemy 2, Alembic 다음 리비전(0003) | ADR-002, U8·U9 체계 |
| 요청 검증 | pydantic 2 엄격 모델 | NFR6.29, U9와 같음 |
| 동시성 | 정산서 행 `SELECT … FOR UPDATE` + version, 작업 이름 잠금(`settlement_lock` 행 `statement_jobs`) | ADR-014, NFR3.10, NFR3.11. 대안(낙관적 잠금만, UPDATE … WHERE version)은 시스템 작업이 충돌 때마다 재시도해야 해서 쓰지 않음 |
| 주기 작업 | 정산 서비스 수명 주기 안의 asyncio 작업(U9 수집과 같은 방식, 설정으로 켬) | BR3.1, BR5.5. 대안(외부 cron)은 운영 요소가 늘어 쓰지 않음 |
| 금액 계산 | 정수 연산(basis points) | NFR2.2. 대안(Decimal)은 정수만으로 충분해 쓰지 않음 |
| 날짜 | zoneinfo Asia/Seoul로 KST 월·날짜 계산, 저장은 UTC | ADR-015 |
