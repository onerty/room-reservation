# U7 신뢰성 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

## 1. 건별 트랜잭션 (NFR7.83, NFR7.84)

1. REQUIRES_NEW, READ COMMITTED를 열고 잠금 대기 3초를 겁니다.
2. 예약을 잠급니다. 없으면 NOT_TARGET입니다.
3. 초기 반영 사건이 있으면 ALREADY입니다.
4. 결제 상태·시각·체크아웃을 다시 봅니다. 어긋나면 NOT_TARGET입니다.
5. 결제 완료 사건이 있으면 PAYMENT_EVENT입니다.
6. 환불 행을 읽고 `BackfillRestorer`로 본문을 만듭니다.
7. 사건을 기록합니다. 이 INSERT가 트랜잭션의 유일하고 마지막인 쓰기입니다.
8. `finally`에서 잠금 대기를 되돌립니다.

- 1~6단계의 실패는 INSERT 전이라 순번을 쓰지 않습니다. 7단계 뒤(커밋 포함) 실패만 순번 빈틈을 남기고, 그 빈틈은 U9의 만료 빈틈 확인으로 닫습니다. 절차의 실행 뒤 확인에 빈틈 수 확인을 넣습니다.
- 시험: 잠금 실패 때 순번(AUTO_INCREMENT)이 늘지 않는지, 기록 뒤 롤백 때 사건이 없고 빈틈이 하나 생기며 다시 실행하면 기록되는지 확인합니다.

## 2. 판정 (NFR7.81, NFR7.85)

- `BackfillRestorer` 단위 시험이 functional-spec 4절의 모든 줄, 사유 겹침, 귀속 출처, 환불 합 64비트(int 상한을 넘는 합은 AMOUNT_MISMATCH)를 다룹니다. 결제 상태가 COMPLETED인 모든 조합에서 CONFIRMED가 나오지 않는지도 확인합니다(NFR7.89).
- "환불 기록 없음"(BR3.3 (1))은 T 전후를 가리지 않고 환불 행이 하나도 없다는 뜻입니다. T 이후 기록만 있으면 해당하지 않습니다.

## 3. 시각 (NFR7.82)

- T는 `Instant`입니다. 질의에는 JVM 시간대 `LocalDateTime`으로 바꿔 넘기고(Hibernate가 UTC로 바꿈), 엔티티 시각은 JVM 시간대로 읽어 `Instant`로 바꿉니다(U6과 같은 방식).
- 사건의 occurredAt은 Clock 값을 마이크로초로 자른 것입니다.
- 운영 시작 월 1일은 `T.atZone(Asia/Seoul).toLocalDate().withDayOfMonth(1)`입니다(U9와 같음).

## 4. U9 변경 (NFR7.86, NFR7.87)

- 대사 질의에 `AND NOT EXISTS (SELECT 1 FROM {s}.settlement_event e WHERE e.aggregate_type='PAYMENT' AND e.aggregate_id=p.id AND e.event_type='PAYMENT_COMPLETED')`를 더합니다.
- 환불 검사 조건은 `started is not None and transaction.origin != "EVENT" and event.canceledAt < started`입니다.
- 기존 시험 `test_refund_before_operation_start_is_conflict`는 EVENT 거래를 쓰므로 BACKFILL 거래로 바꾸고, EVENT·ADMIN 경우와 누적 초과를 새로 더합니다.

## 5. 끝단 간 (NFR7.88)

- `run-e2e.sh`의 기존 확인(생산자, `tests/e2e`)이 모두 통과한 뒤 같은 격리 스키마에서 2단계를 이어서 실행합니다. 기존 시나리오의 실제 결제(R4·R5)는 "결제 완료 사건이 이미 있는 예약"이 됩니다. 환경 변수, 파일, 건수는 cicd-pipeline 2절에서 정합니다.
  1. yeogi-batch 시험(생산자)을 앞에서 실행합니다. 이전 데이터를 JDBC로 넣고 시험용 T로 실제 작업을 실행합니다.
     - 예약 종류: 환불 0으로 지정할 COMPLETED, 전액 환불로 지정할 COMPLETED, 초기 반영 뒤 취소할 COMPLETED, T 전 환불이 있는 CANCELED, T 이후 취소된 CANCELED, 호스트 연결이 끊긴 것, 시작 월 전 체크아웃
     - 작업 뒤 "초기 반영 뒤 취소할" 예약을 U5와 같은 행·사건(결제·예약 CANCELED, 환불 기록, PaymentRefunded)으로 취소하고, 작업을 다시 실행해 초기 반영 사건이 늘지 않음을 확인합니다.
  2. Python 시험이 같은 T로 수집합니다. 단정은 예약 ID 기준이나 실행 전후 차이로 합니다.
     - 대사 초기 반영 원천 수와 정산 수의 증가가 같음, 확인 필요 건수
     - 지정 전에는 COMPLETED 건의 원천 거래와 정산서 항목이 0건
  3. 관리자 지정 기능으로 세 건을 지정합니다(환불 0, 전액 환불, T 이후 취소). 원천 거래 1건씩, 전액 환불은 지급 0원, 보류 환불은 지정 뒤 반영, 확인 대기 수 감소, 대사 정산 수는 그대로임을 확인합니다.
  4. 다시 수집해도 바뀌지 않음을 확인합니다.
- 앞 단계의 거래·빈틈·격리는 남아 있으므로 절대 건수는 쓰지 않습니다. 만료 스케줄러는 배치 시험 속성으로 꺼져 있습니다.

## 6. 운영 절차 (NFR7.93)

- `yeogi-batch/README.md`에 다음을 적습니다.
  - 실행 전: T 결정(OQ6), 두 설정의 T가 같은지, 가장 이른 대상 결제 시각의 수수료율 버전, 정산 서비스 수집 동작, 인스턴스 하나
  - 실행: T에서 10분 이상 지난 뒤(시계 차이 여유)
  - 실행 직후(담당: 실행한 관리자): 작업 상태와 요약 로그, 시작 로그의 T 비교, 대사 초기 반영 수, 빈틈 수, 끄기
  - 관리자 지정: functional-spec 5절 6번 표와 "정산 제외"(결제 자체가 없었다고 확인된 건). 제외한 뒤 들어오는 환불은 REFUND_WITHOUT_PAYMENT 충돌로 남습니다. OPEN인 동안 T 이후 환불은 보류되어 대사 미처리 수에 남습니다.
  - 조회문: 확인 필요 사건의 예약·결제·제안 귀속·환불 기록(관리자 확인용), T 전 환불 충돌 대조(BACKFILL·ADMIN 거래의 환불 합과 원천 환불 기록의 T 전 합이 같으면 반영 제외, 다르면 닫지 않고 확인)
- 시험이 README의 조회문을 읽어 실행하고 결과를 확인합니다.

## 7. 회귀 (NFR8.25)

- 기존 시험은 바뀐 U9 시험 외에 고치지 않습니다. 기준선 키트는 기본 설정(꺼짐)으로 돕니다.
