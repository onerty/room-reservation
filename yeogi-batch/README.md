# yeogi-batch 운영 절차: 기존 데이터 초기 반영

정산을 시작할 때 한 번, 기존 예약을 정산 서비스로 넘기는 작업 `SettlementBackfillJob`의 절차입니다(U7, FR23, B7). 기본은 꺼져 있습니다.

- **T**: 운영 시작 시각. 실제 값은 운영 실행 직전에 사람이 정합니다(OQ6). 운영 시작 월은 T가 속한 KST 달입니다.
- **대상**: T 전에 결제되고(COMPLETED·CANCELED) 운영 시작 월 1일 이후에 체크아웃하는 예약 가운데, 결제 완료 사건이 없는 것
- 결제가 COMPLETED인 대상은 모두 **확인 필요**가 됩니다. U5 이전의 취소는 저장되지 않아 정상 예약과 구분할 수 없기 때문입니다. 관리자가 지정하기 전에는 지급되지 않습니다.
- 예약·결제·환불 행은 바꾸지 않습니다. 사건만 더하므로 되돌릴 수 없습니다.

## 1. 실행 전

1. T를 정하고, 정산 서비스의 `SETTLEMENT_OPERATION_STARTED_AT`을 같은 값으로 둡니다.
2. 결제·취소 사건 기록(U5)과 만료 사건 기록(U6)이 T보다 먼저 배포되어 동작하는지 확인합니다.
3. 가장 이른 대상 결제 시각에 유효한 수수료율 버전이 있는지 확인합니다. 없으면 `NO_COMMISSION_RATE` 충돌이나 지정 거부가 됩니다.
4. 정산 서비스 수집이 동작하는지, 대사의 빈틈 수(`unprocessed.pendingGaps`, `expiredGaps`)가 몇인지 적어 둡니다.
5. 배치 앱은 인스턴스 하나에서만 켭니다.

## 2. 실행

T에서 10분 이상 지난 뒤(서버 시계 차이 여유) 실행합니다. 정산 서비스에 T를 설정하지 않은 채로 실행하지 않습니다.

```bash
java -jar yeogi-batch.jar \
  --yeogi.batch.settlement-backfill.enabled=true \
  --yeogi.batch.settlement-backfill.operation-started-at=<T, 예: 2000-01-01T00:00:00+09:00>
```

- T가 없거나 미래이면 사건 없이 FAILED입니다(`result=refused`). 형식이 틀리거나 시간대가 없으면 앱이 기동하지 않습니다.
- 실패한 예약이 있으면 작업이 FAILED이고 단계 EXIT_MESSAGE에 예약 ID가 남습니다. 원인을 고치고 다시 실행합니다. 이미 기록된 예약은 건너뜁니다.

## 3. 실행 직후 확인 (담당: 실행한 관리자)

하나라도 어긋나면 4절로 넘어가지 않습니다.

1. `settlement.backfill result=start`의 `operationStartedAt`, `operationMonth`가 정산 서비스 설정과 같은지 확인합니다.
2. `result=run`의 `failed=0`과, `read`가 나머지 결과의 합인지 확인합니다.
   - `read = confirmedSnapshot + confirmedRestored + reviewSnapshot + reviewRestored + reviewUnattributed + already + paymentEvent + notTarget + failed`
3. 다음 수집 뒤 대사(`GET /api/v1/admin/reconciliation`)의 `backfill.source`와 `backfill.settlement`가 같은지 확인합니다.
4. `needsReview` 증가 수가 `reviewSnapshot + reviewRestored + reviewUnattributed`와 같은지 확인합니다.
5. 빈틈 수가 실행 전과 같은지 확인합니다. 사건 기록이나 커밋이 실패했다면 그 수만큼 늘 수 있고, U9의 빈틈 확인 절차로 닫습니다.
6. 설정을 빼고 배치 앱을 다시 띄워 작업을 끕니다.

## 4. 관리자 지정

고객 문의·상담 기록 등 시스템 밖 기록을 확인한 뒤 귀속 확인 API로 지정합니다. 잘못 지정한 값을 고치는 수단은 없으므로 환불 기록을 먼저 조회합니다.

| 확인 결과 | 지정 | 이후 |
|---|---|---|
| 취소가 없었음 | 환불 0으로 지정 | 원천 거래가 되어 정산됨 |
| U5 이전에 취소됨 | 전액 환불로 지정 | 원천 거래가 되지만 지급 0원 |
| T 이후 U5로 취소됨(아래 조회의 `refunds_after_start`가 있음) | 환불 0으로 지정 | 보류된 환불이 이어서 반영되어 지급 0원. 전액 환불로 지정하면 `REFUND_EXCEEDS_PAYMENT` 충돌 |
| 결제 자체가 없었음 | 정산 제외 | 그 뒤 들어오는 환불은 `REFUND_WITHOUT_PAYMENT` 충돌로 남음 |
| 확인할 수 없음 | 지정하지 않음(OPEN) | 원천 거래가 없으므로 지급되지 않음 |

OPEN인 동안 T 이후의 환불은 보류(HELD)되어 대사의 미처리 수에 남습니다. 지정하면 풀립니다.

확인용 조회(기존 서비스 스키마, 읽기 전용). `@started_at`은 T의 UTC 값입니다.

<!-- runbook:review-list -->
```sql
SELECT e.aggregate_id AS reservation_id,
       JSON_UNQUOTE(JSON_EXTRACT(e.payload, '$.attribution.issues')) AS issues,
       r.status AS reservation_status, p.id AS payment_id, p.status AS payment_status, p.amount, p.paid_at, r.check_out,
       JSON_UNQUOTE(JSON_EXTRACT(e.payload, '$.attribution.accommodationId')) AS proposed_accommodation_id,
       JSON_UNQUOTE(JSON_EXTRACT(e.payload, '$.attribution.hostId')) AS proposed_host_id,
       COALESCE((SELECT SUM(c.refund_amount) FROM payment_cancel c
                  WHERE c.payment_id = p.id AND c.canceled_at < @started_at), 0) AS refunds_before_start,
       COALESCE((SELECT SUM(c.refund_amount) FROM payment_cancel c
                  WHERE c.payment_id = p.id AND c.canceled_at >= @started_at), 0) AS refunds_after_start
  FROM settlement_event e
  JOIN reservation r ON r.id = e.aggregate_id
  JOIN payment p ON p.reservation_id = r.id
 WHERE e.event_type = 'SETTLEMENT_BACKFILLED' AND e.aggregate_type = 'RESERVATION'
   AND JSON_UNQUOTE(JSON_EXTRACT(e.payload, '$.attribution.status')) = 'NEEDS_REVIEW'
 ORDER BY e.aggregate_id;
```

## 5. T 전 환불 충돌(`REFUND_BEFORE_OPERATION_START`)

결제 완료 사건이 없는 예약을 U5 배포 뒤 T 전에 취소했다면, 환불 사건이 이 충돌로 남습니다. 환불은 초기 반영 합산에 이미 들어 있습니다.

1. 정산 스키마에서 충돌과 원천 거래의 합산 환불을 조회합니다.

<!-- runbook:conflicts -->
```sql
SELECT q.id AS quarantine_id, q.reservation_id, t.payment_id, t.origin, t.backfilled_refund_amount
  FROM quarantined_event q
  JOIN source_transaction t ON t.reservation_id = q.reservation_id
 WHERE q.reason_code = 'REFUND_BEFORE_OPERATION_START' AND q.status = 'OPEN'
 ORDER BY q.id;
```

2. 기존 서비스 스키마에서 같은 결제의 T 전 환불 합을 조회합니다.

<!-- runbook:refunds-before-start -->
```sql
SELECT c.payment_id, SUM(c.refund_amount) AS refunded_before_start
  FROM payment_cancel c
 WHERE c.canceled_at < @started_at
 GROUP BY c.payment_id
 ORDER BY c.payment_id;
```

3. 두 값이 같으면 격리 사건을 반영 제외로 닫습니다. 다르면 닫지 않고 원인을 확인합니다. 이 충돌의 수는 `confirmedCanceled`와 지정한 환불 건 수를 넘지 않아야 합니다.
