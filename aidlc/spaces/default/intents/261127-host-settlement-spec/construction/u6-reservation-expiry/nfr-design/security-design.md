# U6 보안 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

## 1. 접근과 비밀값 (NFR7.60)

- 배치는 기존 `P6SPY_DB_URL`·`DB_USERNAME`·`DB_PASSWORD` 환경 변수와 연결 설정을 그대로 씁니다.
- 새 계정·권한·비밀값이 없고, 설정 파일에 새 비밀값을 넣지 않습니다.
- 새 설정 속성(`yeogi.batch.reservation-expiry.*`)은 모두 비밀이 아닌 운영값이고, 기본값을 코드에 둡니다.

## 2. 로그 (NFR7.61)

- 로거 이름은 `reservation.expire`입니다.
- 로그에 남기는 것은 예약 ID, 이전 PENDING 결제 ID, 결과 분류, 건수, 실행 시간, 오류 클래스 이름뿐입니다. 회원 ID·닉네임·금액·예외 메시지 본문은 남기지 않습니다. 예외 메시지에 SQL 값이 섞일 수 있기 때문입니다.
- 기존 배치 설정은 `com.p6spy: DEBUG`로 SQL 값을 로그에 씁니다(기존 동작). U6은 이 설정을 바꾸지 않고, 알려진 한계로 둡니다.

## 3. 사건 본문 (NFR7.62)

- `ReservationExpiredPayload`는 record 두 필드뿐입니다. U2 기록 기능의 전용 매퍼로 직렬화합니다.
- yeogi-common 단위 시험이 키 집합 {reservationId, cancelType}과 값 `UNPAID_EXPIRED`를 확인합니다.

## 4. 삭제·파괴 없음 (NFR5.6)

- 만료는 UPDATE와 사건 INSERT만 합니다.
- 기존 배치의 재고 직접 갱신 코드와 쓰지 않는 조회 메서드를 지우는 것은 코드 삭제이고, 데이터 삭제가 아닙니다.
- Flyway 파일은 더하지 않습니다.
