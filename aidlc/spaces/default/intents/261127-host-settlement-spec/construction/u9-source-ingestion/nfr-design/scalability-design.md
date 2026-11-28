# U9 확장성 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/scalability-requirements.md`(NFR7.29, NFR7.30), `functional-design/rules.md`(BR1.1, BR3.3)

## 1. 직렬 실행과 잠금 대기 (NFR7.29)

- 수집과 관리자 처리는 모두 같은 트랜잭션 안에서 `settlement_lock` 행 `source_ingestion`을 `SELECT … FOR UPDATE`로 잡습니다(U8 `acquire_lock`).
- 잠금 대기 한도는 5초입니다. 그 트랜잭션의 첫 문장으로 `SET SESSION innodb_lock_wait_timeout = 5`를 실행합니다.
  - `try/finally`에서 `DEFAULT`로 되돌립니다(U4와 같은 방식, 연결 풀 오염 방지).
  - 되돌리기가 실패하거나 연결이 끊겼으면 그 연결을 무효화(`connection.invalidate()`)해 풀에 돌려보내지 않습니다.
  - 수집: 대기 초과면 그 주기를 건너뛰고 INFO 한 줄을 남깁니다.
  - 관리자 처리: 409 `INGESTION_BUSY`입니다.
- 같은 프로세스 안의 겹침은 주기 작업이 실행 중 표시(`threading.Lock().acquire(blocking=False)`)로 막습니다. 앞 실행이 끝나지 않았으면 다음 틱을 건너뜁니다.
- 종료: 수명 주기 종료 때 주기 작업에 중단 신호를 보냅니다.
  - 실행은 사건마다 신호를 확인하고, 신호가 오면 남은 사건을 처리하지 않고 롤백합니다. 다음 기동에서 같은 위치부터 다시 합니다.
  - 최대 30초 기다린 뒤에도 끝나지 않으면 엔진을 정리합니다(`dispose`). 끊긴 트랜잭션은 DB가 롤백하므로 데이터는 그대로입니다.

## 2. 읽기 위치 (NFR7.30)

`scannedPosition`부터 읽습니다(BR1.1). 미해결 빈틈 재조회의 `IN (...)`은 500개씩 나눠 조회합니다. 대기 빈틈에 확정 위치가 멈춰 있어도 새 사건을 계속 처리합니다. 읽기 건수는 설정 `SETTLEMENT_INGESTION_BATCH_SIZE`(기본 500, 1~5,000)입니다.

## 3. 규모 한계

- 수집은 인스턴스 수와 관계없이 하나씩만 돕니다. 처리량은 실행 한 번 500건을 60초마다 처리하는 것입니다.
- 이 서비스 규모(사이드 프로젝트, 월 예약 10만 건 목표 → 하루 수천 건)에서는 충분합니다. 적체가 생기면 주기를 줄이거나 읽기 건수를 늘립니다(설정만 바꿈).
