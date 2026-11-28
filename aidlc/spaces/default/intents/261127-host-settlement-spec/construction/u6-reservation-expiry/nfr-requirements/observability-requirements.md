# U6 관측 요구사항: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.69 | 실행마다 INFO 한 줄을 남깁니다: `reservation.expire result=run targets=… expired=… skipped=… failed=… noCreatedAt=… elapsedMs=…` | 로그 캡처 테스트 | FR9.3, BR2.5 |
| NFR7.70 | 건별 실패는 WARN `reservation.expire result=failed reservationId=… error=<분류>`, 확정 결제가 연결된 건은 WARN `reservation.expire result=needs_review reservationId=… paymentId=…`, 이전 PENDING 결제가 있는 만료는 INFO `reservation.expire result=expired reservationId=… legacyPendingPaymentId=…`입니다 | 로그 캡처 테스트 | BR2.3, BR2.4, BR2.5 |
| NFR7.71 | 실행 기록(Spring Batch)에 대상·만료·건너뜀·실패 수와 실패 예약 ID가 남습니다. 작업 상태는 건별 실패가 있어도 COMPLETED입니다(기준선 BA1). 단계 실행 기록의 READ_COUNT=대상, WRITE_COUNT=만료, FILTER_COUNT=건너뜀, PROCESS_SKIP_COUNT=실패이고, EXIT_MESSAGE에 실패 예약 ID를 남깁니다. ID 목록이 길이 제한을 넘으면 앞부분과 전체 수만 남깁니다 | yeogi-batch 통합 테스트: BATCH_JOB_EXECUTION·BATCH_STEP_EXECUTION 조회 | FR9.3 "실패 목록으로 확인", BR2.5, NFR 리뷰 1차 |
