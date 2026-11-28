# U4 관측성 요구사항: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/functional-design/`(BR1.2, BR4, BR5), `inception/contract-design/contract-summary.md`(C2)
>
> 별도 지표 수집 도구는 없습니다(기존 구성). 로그 한 줄과 아웃박스 사건이 관측 수단입니다.

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.23 | 예약 생성마다 INFO 한 줄을 남깁니다: `reservation.create result=<success\|rejected> reservationId=<id>` 또는 `reason=<room_type_not_found\|user_not_found\|no_stock\|no_host\|lock_timeout>`. 잠금 실패는 WARN입니다 | 로그 캡처 테스트 | BR1.2, BR5.1, BR5.4, NFR7.13 |
| NFR7.24 | 상태 전이는 사건(ReservationStatusChanged)이 기록 수단입니다. 별도 로그를 남기지 않아도 예약별 상태 이력을 `settlement_event`에서 순서대로 읽을 수 있습니다 | 통합 테스트: 생성 뒤 사건 1건의 본문·순번 | BR4.2, FR4.1 |
