# U4 관측성 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/observability-requirements.md`(NFR7.23, NFR7.24), `security-requirements.md`(NFR7.13)

## 1. 예약 생성 결과 로그 (NFR7.23)

- 로거 이름은 `reservation.create`입니다(U3 `identity.login`과 같은 방식). 테스트가 로그를 잡을 수 있게 고정합니다.
- 성공(INFO): `reservation.create result=success reservationId=<id>`
- 거부(INFO): `reservation.create result=rejected reason=<room_type_not_found|no_host|no_stock|user_not_found>`
- 잠금 실패(WARN): `reservation.create result=rejected reason=lock_timeout`
  - 대기 초과와 교착을 구분하지 않습니다. 원인 예외의 종류는 DEBUG로 남깁니다.
- 기존 `YeogiException` 처리기의 WARN 스택 로그는 그대로 둡니다(기존 동작).

## 2. 상태 이력 (NFR7.24)

상태 전이마다 `settlement_event`에 `RESERVATION_STATUS_CHANGED` 행이 생깁니다. `aggregate_type = RESERVATION`이고, `aggregate_id`는 예약 ID입니다. 예약별 이력은 `sequence` 순서로 읽습니다. 별도 이력 표나 로그는 두지 않습니다.
