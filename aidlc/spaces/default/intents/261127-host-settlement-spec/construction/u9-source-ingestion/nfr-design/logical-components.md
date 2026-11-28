# U9 논리 구성: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/`(전체), `construction/u9-source-ingestion/functional-design/`(BR1~BR10), `inception/contract-design/contract-summary.md`(C2, C7, C9), U8 코드(`settlement-service/src/settlement/`)

## 1. 구성 요소 (`settlement-service/src/settlement/source_ingestion/`)

| 구성 요소 | 책임 | 근거 |
|---|---|---|
| `models.py` | 정산 스키마 표 10개의 ORM 모델(entities.md 물리 타입, U8 `Base`·`UtcDateTime`) | entities.md |
| `settings.py` | 수집 설정: 기존 스키마 이름(식별자 검증), 켜기, 주기, 빈틈 대기, 읽기 건수, 운영 시작 시각 | NFR6.23, tech-stack |
| `source.py` | 기존 스키마 읽기 전용 질의(아웃박스 범위·순번 조회, 대사 원천 건수). 잠금 없는 SELECT만, 스키마 이름은 백틱으로 감쌈 | NFR6.22, NFR6.23 |
| `events.py` | 사건 유형별 pydantic 엄격 모델과 검증 결과(정상, 형식 오류 사유·필드) | BR2.3, BR3.1 |
| `handlers.py` | 유형별 반영 규칙(원천 거래, 원천 환불, 만료, 이력, 초기 반영)과 결과(APPLIED, DUPLICATE, IGNORED, 격리 사유) | BR4~BR7 |
| `ingest.py` | 수집 실행 한 번: 잠금, 미해결 빈틈 재조회, 범위 읽기, 사건별 저장점, 빈틈 기록·만료, 보류 재시도, 위치 갱신, 결과 요약 | BR1, BR3.4, BR3.5 |
| `admin.py` | 관리자 처리: 격리 재처리·제외, 귀속 지정·제외, 빈틈 롤백 확인. 각 처리 뒤 그 예약의 HELD 재시도 | BR1.6, BR3.3, BR8 |
| `reconciliation.py` | 대사 결과 계산(네 범주, KST 날짜) | BR9 |
| `queries.py` | U10용 C9 함수: `find_source_transactions`, `find_refunds_since`, `reconciliation_status` | BR10.1 |
| `api.py` | 관리자 API 6개(FastAPI 라우터, `require_admin`) | C7, NFR6.20 |
| `scheduler.py` | 주기 실행(수명 주기 작업), 겹침 방지, 종료 대기 | NFR7.29 |
| `__main__.py` | 명령줄 한 번 실행(테스트·끝단 간 단계) | tech-stack |
| Alembic `0002_source_ingestion` | 표·제약·인덱스, 잠금 행 `source_ingestion`, `ingestion_state` 첫 행 | entities.md |

## 2. 의존 방향

- `api` → `admin`·`reconciliation`·`ingest` → `handlers` → `events`·`source`·`models`
- `handlers`는 U8 `commission_policy.service.effective_rate_at`을 부릅니다.
- U8 공통 모듈(`db`, `auth`, `errors`, `config`)은 그대로 씁니다. U8 코드는 고치지 않고, 앱 조립(`startup`)에 라우터와 수명 주기 작업만 더합니다.

## 3. 실패 영역

| 실패 | 영향 | 격리 |
|---|---|---|
| 사건 하나의 형식 오류·예상하지 못한 오류 | 그 사건(과 같은 예약의 이후 사건 보류) | 저장점, 격리 표(NFR7.32) |
| 기존 스키마 접속·권한 오류 | 그 실행 전체 | 롤백, 다음 주기 재시도, ERROR 로그(NFR7.33) |
| 잠금 경합 | 그 주기 | 건너뛰기(INFO), 관리자는 409(NFR7.29) |
| 수집 작업 스레드 오류 | 수집만 | API·수수료율 기능은 계속 동작. 다음 주기 재시도 |
