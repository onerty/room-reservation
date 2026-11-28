# U10 성능 설계: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-requirements/`(전체), `construction/u10-settlement-statement/functional-design/`(BR1~BR10, functional-spec), `inception/contract-design/contract-summary.md`(C7·C8, C9), U8·U9 코드(`settlement-service/src/settlement/`)

## 1. 월 초안 생성 (NFR1.4, NFR1.5)

- 대상 묶음 선정: 원천 거래에서 `check_out_date` 범위(그 달)로 (숙소, 호스트)를 한 번에 묶어 읽습니다. `source_transaction`에 (check_out_date) 인덱스가 없으면 0003에서 추가합니다. U9 표에 인덱스만 더하며, U9 동작은 바뀌지 않습니다.
- 묶음별 트랜잭션
  - 그 묶음의 원천 거래와 원천 환불을 각각 한 번씩 읽습니다(IN 목록, 500개씩).
  - 기존 항목·반영 기록도 각각 한 번씩 읽습니다.
  - 새 항목·반영 기록은 일괄 삽입하고, 바뀐 항목만 갱신합니다.
- 바뀐 것이 없으면 쓰지 않습니다. 그래서 재생성은 읽기만 하고 version도 그대로입니다(NFR1.5).
- 측정 시험(`perf`): 호스트 1,000명 × 숙소 1개, 원천 거래 10만 건(1만 건 환불)을 `WITH RECURSIVE`로 넣고 생성 시간을 `[perf]` 줄로 출력합니다. 실패 상한은 10분, 두 번째 실행은 첫 실행 × 1.5 + 1초입니다.

## 2. 확정 후 반영 작업 (NFR1.6)

- 미반영 환불: `source_refund` LEFT JOIN `refund_reflection` (반영 기록 없음) 한 번입니다.
- 미반영 거래: `source_transaction` 중 그 달 생성 실행이 있는 달의 것 LEFT JOIN 항목·조정·이월 대기 조정(원인 키) 한 번입니다.
- 원인 정산서별로 묶어 정산서 하나당 한 트랜잭션입니다. 시험: 미반영 환불 1,000건 1분 이내.

## 3. 조회 (NFR1.7)

- 상세: 정산서 1건, 항목(정산서 인덱스), 조정, 반영 기록(항목별 인덱스)을 각각 한 번씩 읽습니다. N+1은 없습니다. 원천 환불 내역은 반영 기록과 원천 환불을 결합해 한 번에 읽습니다.
- 목록: (대상 월, 상태), (호스트, 대상 월) 인덱스, `limit` 최대 200. 기한 초과 필터는 상태 DRAFT와 지급 예정일 조건입니다.
- 관리자 상세의 대사 경고는 U9 대사 조회(NFR7.28, 5초 기준)를 한 번 부릅니다. 시험 목표는 경고 포함 1초(로컬, 소규모)입니다.

## 4. 금액 연산 (NFR2.2)

- `calculation.py`는 int만 받습니다. 수수료 = (순결제 × bp) // 10000이고, 순결제 ≥ 0이라 버림과 같습니다.
- 단위 시험: FR15 예시, 결제 0·1원, bp 0·9999, 결제 2^31−1, 합계 64비트 범위. `calculation.py`에 float·Decimal이 없는지 소스 검사를 합니다.

## 5. 보충 (리뷰 1차 Minor 반영)

- 미반영 원천 환불 찾기에도 다음 조건을 넣습니다. 그래서 생성 전 달의 환불이 후보로 계속 쌓이지 않습니다.
  - 그 원천 거래의 체크아웃 월 ≥ 운영 시작 월
  - 그 달의 생성 실행이 COMPLETED이거나, 그 거래의 정산서가 있음
- 정산서가 없을 때 초안을 만드는 것은 생성 실행이 COMPLETED인 달뿐입니다(RUNNING인 달은 생성 실행이 다시 처리).
- U9 표에는 이미 (accommodation_id, host_id, check_out_date) 인덱스가 있습니다. 월 범위 질의는 이 인덱스나 check_out_date 단독 인덱스를 씁니다. 생성 성능 시험에서 EXPLAIN으로 전체 스캔이 아닌지 확인하고, 필요할 때만 0003에서 check_out_date 인덱스를 더합니다.
- 성능 시험 데이터는 `SET SESSION cte_max_recursion_depth`를 늘린 뒤 `WITH RECURSIVE`로 넣습니다.
- 초안 생성 API는 동기입니다. 작업 잠금을 잡고 그 달 생성을 끝낸 뒤 실행 결과(만든·갱신한 수)를 돌려줍니다. 10만 건 규모에서도 요청 제한 시간(로컬 기준) 안에 끝나도록 NFR1.4로 측정합니다. 넘으면 비동기 전환을 code-summary에 기록하고 Main에 보고합니다.
