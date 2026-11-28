# U10 논리 구성: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-requirements/`(전체), `construction/u10-settlement-statement/functional-design/`(BR1~BR10, functional-spec), `inception/contract-design/contract-summary.md`(C7·C8, C9), U8·U9 코드(`settlement-service/src/settlement/`)

## 1. 구성 요소 (`settlement-service/src/settlement/statement/`)

| 구성 요소 | 책임 | 근거 |
|---|---|---|
| `models.py` | 표 8개의 ORM 모델(entities.md 물리 타입, U8 `Base`·`UtcDateTime`) | entities.md |
| `settings.py` | 정산서 작업 설정: 켜기(`SETTLEMENT_STATEMENT_JOBS_ENABLED`, 기본 false), 반영 주기(`SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS`, 기본 300, 60~3600), 운영 시작 시각(U9와 같은 `SETTLEMENT_OPERATION_STARTED_AT`) | BR1.2, BR5.5 |
| `months.py` | KST 월·날짜 계산: 대상 월, 지급 예정일, 끝난 달, KST 월의 UTC 범위, 오늘 KST 날짜(DB 시각 기준) | BR3.5, BR9.1, ADR-015 |
| `calculation.py` | 순수 함수: 수수료·지급액(정수 basis points), 합계, 부호 → 상태 | BR2, BR4.1, BR6.1, NFR2.2 |
| `aggregate.py` | 정산서 한 건의 트랜잭션 안 작업: 행 잠금·version 확인, 항목 추가·갱신, 반영 기록, 조정 추가, 합계 재계산, 부호 전이, 이력 | BR2.3, BR3.2, BR5.1, BR6, ADR-014 |
| `generation.py` | 월 초안 생성 실행(생성 실행 기록, 묶음 선정, 묶음별 트랜잭션, 이월 대기 조정 붙이기) | BR3, BR5.6 |
| `reflection.py` | 확정 후 반영 작업(미반영 환불·거래 찾기, 원인 정산서별 처리, 붙일 곳 결정, 이월 대기) | BR5 |
| `warnings.py` | 확정 전 대사 경고(관련·전역 구분) | BR8 |
| `service.py` | 관리자 처리: 확정, 지급·회수 기록, 생성 요청. U11용 `add_adjustment`, `get_statement_state` | BR4, BR6.2, BR10 |
| `views.py` | 조회: 목록·상세 응답 본문(근거, 환불 내역, 경고, 기한 초과, 이력) | BR7 |
| `consistency.py` | 정합성 점검 함수(NFR4.1)와 재계산 점검(NFR4.2) | BR2.3, BR2.4 |
| `jobs.py` | 작업 잠금(전용 연결), 같은 프로세스 겹침 방지, 주기 실행(수명 주기 작업), 종료 대기 | NFR3.10 |
| `api.py` | 관리자·호스트 라우터(`require_admin`, 새 `require_host`) | C7·C8, NFR6.26, NFR6.27 |
| Alembic `0003_settlement_statement` | 표·제약·인덱스, 잠금 행 `statement_jobs` | entities.md, NFR3.10 |

## 2. 의존 방향

- `api` → `service`·`views`·`generation` → `aggregate` → `calculation`·`months`·`models`
- `reflection`·`generation` → `aggregate`; `warnings` → U9 `reconciliation`·`models`(읽기)
- U9 쪽은 읽기만 합니다(원천 거래·원천 환불·격리 사건·귀속 확인·대사). U9 코드를 바꾸지 않습니다.
- `auth.py`에 `require_host`를 더합니다(`require_admin`과 같은 방식, typ=HOST만, hostId 필수는 이미 검증됨).
- `startup.py`가 라우터와 정산서 작업 스케줄러를 연결합니다.

## 3. 다른 단위와의 경계

- U11: `add_adjustment(session, statement_id, source_type="DISPUTE", source_id, amount, reason, actor)`, `get_statement_state(session, statement_id)`. 호출한 쪽 세션의 트랜잭션 안에서 실행되며, 정산서 행을 잠급니다.
- U9: `reconciliation_status()`와 표 읽기. C9의 `find_refunds_since`는 쓰지 않습니다(BR5.5 근거).
