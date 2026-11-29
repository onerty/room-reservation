# U11 논리 구성: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `SettlementDispute`, `DisputeStatusHistory` | `settlement/dispute/models.py` | 표 두 개(entities.md). 상태 CHECK, 상태별 결정 필드 조합 CHECK, 인덱스 | entities.md |
| Alembic 0004 | `migrations/versions/0004_settlement_dispute.py` | 표·인덱스·외래 키 만들기. downgrade는 역순 삭제 | NFR5.7 |
| `dispute.service` | `settlement/dispute/service.py` | `submit(session, statement_id, host_id, content)`, `decide(session, dispute_id, decision, reason, amount, actor)`, `list_disputes(session, status, statement_id, limit, offset)`. 오류는 U10 `StatementError`(상태 코드·코드·메시지) 형식 | BR1, BR2, BR4 |
| `dispute.consistency` | `settlement/dispute/consistency.py` | `check_disputes(session) -> list[str]`: NFR4.4 (1)~(4). U10 `consistency`는 바꾸지 않음 | NFR4.4 |
| `dispute.api` | `settlement/dispute/api.py` | `admin_router`(`/api/v1/admin/disputes`, `require_admin`), `host_router`(`/api/v1/host/statements/{id}/disputes`, `require_host`). 세션은 `app.state.statement_session_factory` + `session.begin()`(U10 확정과 같은 방식). 엄격 본문 모델 | NFR6.31~6.33 |
| 라우터 연결 | `settlement/startup.py` | 두 라우터를 `include_router` | 계약 C7·C8 |
| 마이그레이션 시험 반영 | `migrations/env.py`, `tests/db/test_schema.py`, `tests/test_migrations.py` | U11 모델과 0004 반영(U10 때와 같은 곳) | 스키마 비교 |
| 시험 정리 순서 | `tests/db/conftest.py` `_U10_TABLES` | `dispute_status_history`, `settlement_dispute`를 목록 맨 앞에 넣습니다. 두 표가 정산서·조정을 외래 키로 참조하므로, 빼면 U10 DB 시험 정리가 외래 키 오류로 깨집니다(NFR 설계 리뷰 1차 Major) | NFR8.22 |
| 시험 | `tests/db/statement/dispute/`(`__init__.py` 포함, U10 conftest의 픽스처·자동 점검을 물려받음) + 그 안의 `conftest.py`(자동 `check_disputes`, `allow_inconsistency` 표시가 있으면 건너뜀) | 흐름·권한·입력·경합·실패 주입·점검·성능 | NFR 전체 |

## 2. 의존 방향

- `dispute.api` → `dispute.service` → U10 `statement.aggregate.lock_statement`, `statement.service.add_adjustment`·`StatementError`·`StatementAlreadyProcessed`, `statement.models`
- U10 `statement`는 `dispute`를 부르지 않습니다(순환 없음). U10 자동 점검·반영 작업은 그대로입니다(NFR8.22).
- 호스트 정산서 상세의 조정 항목(U10)은 이미 DISPUTE 조정을 보여 줍니다. U11은 그 응답을 바꾸지 않습니다.
