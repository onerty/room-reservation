# U9 성능 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/performance-requirements.md`(NFR7.25~NFR7.28), `scalability-requirements.md`(NFR7.30), `functional-design/rules.md`(BR1, BR9)

## 1. 수집 한 번의 비용 (NFR7.25)

- 아웃박스 읽기는 기본 키 범위 질의 하나(`sequence > S ORDER BY sequence LIMIT 500`)입니다. 미해결 빈틈 재조회는 `sequence IN (...)` 하나입니다.
- 처리 기록·원천 거래 조회는 유일 인덱스 단건 조회입니다. 사건 하나에 질의 3~6개이고, 저장점은 사건마다 하나입니다.
- 빈틈은 읽은 범위의 순번을 메모리에서 비교해 찾고, 새 빈틈만 한 번에 넣습니다.
- 결과: 500건에 질의 약 3,000개, 로컬 MySQL에서 수 초 수준이라 10초 목표 안입니다. 통합 테스트에서 재서 출력하고 단정합니다.

## 2. 대사 비용 (NFR7.28)

- 정산 쪽은 `processed_event(event_type, occurred_at)` 인덱스로 유형·기간별로 셉니다. 원천 쪽 시각 열(`paid_at`, `canceled_at`, `updated_at`)도 UTC로 저장됩니다(U1 세션 UTC).
- 그래서 양쪽 모두 같은 식 `DATE(<UTC 시각> + INTERVAL 9 HOUR)`로 KST 날짜를 묶습니다. KST는 서머타임이 없어 차이가 고정입니다.
- API의 기간 매개변수(KST 날짜)는 `zoneinfo("Asia/Seoul")`로 UTC 범위 [시작 포함, 종료 미포함)로 바꿔 넘깁니다(ADR-015). 두 방법은 결과가 같고, 자정 경계 테스트가 둘을 함께 확인합니다.
- 원천 쪽은 결제·환불·예약 표의 기존 열로 셉니다. 기존 스키마에 인덱스를 더하지 않으므로 전체 조회입니다. 사건 1만 건 규모에서는 문제가 없습니다. 운영 규모에서 느려지면 대사 기간 매개변수(기본: 운영 시작 이후 전체)를 좁힙니다.

## 3. 빈틈 대기·주기 값 측정 (NFR7.27)

- 측정 대상은 사건 기록 트랜잭션 시간입니다. 아웃박스 `occurred_at`(트랜잭션 안의 Clock 시각)과, 그 순번이 처음 읽힌 실행의 DB 시각의 차이를 재는데, 수집 주기를 뺀 값이 상한입니다.
- 측정 위치는 두 곳입니다.
  - 끝단 간 단계: 실제 예약 API와 기록 기능
  - 동시성 통합 테스트: U4 `ReservationConcurrencyTest`의 예약 생성 트랜잭션 시간(이미 출력 중)
- 결정 규칙: 빈틈 대기 = max(10분, 최대값 × 10)이고, 주기는 60초입니다. 결과와 근거는 code-summary에 남깁니다.

## 4. 반영 지연 (NFR7.26)

정상 경로의 지연은 "주기 + 실행 시간" 이하입니다. 커밋 직후 시작한 실행이 그 사건을 못 보더라도, 다음 실행은 새 스냅샷에서 읽습니다. 실행마다 새 트랜잭션이고 기본 격리 수준은 REPEATABLE READ인데, 트랜잭션의 첫 읽기 시점이 스냅샷이 되기 때문입니다.
