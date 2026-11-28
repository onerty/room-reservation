# U5 성능 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

## 1. 응답 시간 (NFR8.12)

- 결제는 예약 행 잠금 1번, 결제·시도 INSERT 2번, 예약 UPDATE 1번, 사건 INSERT 2번입니다. 취소는 여기에 숙박일마다 재고 행 잠금·UPDATE와 객실 UPDATE가 더해집니다(U4 `ReservationInventory`).
- 측정: 통합 시험에서 2박 예약의 결제·취소 시간을 출력하고 10초(목표 1초의 10배)를 넘으면 실패합니다.

## 2. 잠금 대기 (NFR8.13)

- 트랜잭션 시작 직후 `SET SESSION innodb_lock_wait_timeout = 3`을 실행하고, `finally`에서 원래 값으로 되돌립니다. 되돌리기에 실패하면 연결을 버립니다(U4 `ReservationService`와 같은 방식).
- 모든 쓰기는 `try` 안의 명시적 `flush()`로 대기 설정 아래 실행합니다. 커밋 때 남은 쓰기가 기본 대기(50초)로 실행되는 일은 없습니다(reliability-design 1절).
- 최악 대기는 결제가 약 3초, 취소가 약 3초 × (숙박일 + 1)입니다.
