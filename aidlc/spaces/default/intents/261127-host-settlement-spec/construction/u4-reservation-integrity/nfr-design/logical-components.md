# U4 논리 구성: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/`(전체), `construction/u4-reservation-integrity/functional-design/`(BR1~BR5), `inception/contract-design/contract-summary.md`(C2, C3)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `CancelType`, `ReservationStatusCause` 열거 | yeogi-common `room.enums` | 취소 유형 두 값, 사건 원인 네 값(C2와 같은 문자열) | BR2.1, BR4.1 |
| `Reservation` 엔티티 변경 | yeogi-common `room` | 열 `accommodation_id`·`host_id`(외래 키 참조), `cancel_type` 추가. V5와 같은 이름·타입 | entities.md |
| `ReservationInventory` | yeogi-common `reservation` (신규 패키지) | 재고 행을 날짜 오름차순으로 배타 잠금 조회, 조건부 재고 차감·반환, 조건부 객실 배정·해제. `EntityManager`만 씀(앱별 리포지토리에 기대지 않음) | BR4.3, BR5.1~BR5.3 |
| `ReservationLifecycle` | yeogi-common `reservation` | `recordCreated`(U4), `markPaid`·`cancelByCustomer`(U5), `expireUnpaid`(U6). 허용 전이 검사, 취소 유형 지정, 취소 시 `ReservationInventory`로 해제·반환, 상태 변경 사건 기록. 트랜잭션 필수(`MANDATORY`) | BR2.1, BR4.1~BR4.4 |
| `LockFailures` | yeogi-common `reservation` | 예외 원인 사슬에서 잠금 대기 초과·교착(1205, 1213, SQLState 40001, JPA·Spring 잠금 예외)을 판정 | security-design 3절 |
| `StayCompletionRule` | yeogi-common `reservation` | `isStayCompleted(status, checkOut)`: Clock 주입, Asia/Seoul 오늘과 비교 | BR3.1 |
| `ReservationService.reserveRoom` 변경 | yeogi-customer `reservation` | 흐름 2.1. 트랜잭션(읽기 커밋 격리) 하나 안에서 다음 순서로 진행합니다.
1. 잠금 대기 3초 설정
2. 객실 유형·숙소·호스트 확인
3. `ReservationInventory`로 재고 행 잠금과 객실 선택
4. 사용자 확인
5. 예약 저장(ID 확보)
6. 조건부 차감·객실 배정
7. `recordCreated`
8. flush
9. `finally`에서 대기 설정 복원

잠금 실패는 `LockFailures`로 판정해 409로 바꿉니다. 결과 로그는 한 줄입니다. | BR1.1, BR1.2, BR5, NFR8.4 |
| `DistributedLockExecutor` | yeogi-customer `utils` | 사용처가 예약 생성뿐이므로 지움. `RedissonConfig`는 그대로 둠 | BR5.5 |
| `ErrorType.ACCOMMODATION_HOST_NOT_FOUND` | yeogi-common `exception` | r0006, 409, "숙소의 호스트 정보가 없어 예약할 수 없습니다" | BR1.2 |
| V5 마이그레이션 | yeogi-migration | `reservation`에 열 3개와 외래 키 2개 추가 | entities.md |

## 2. 빈 등록과 의존 방향

- `ReservationInventory`, `ReservationLifecycle`, `StayCompletionRule`은 yeogi-common의 `@Component`입니다. 네 앱이 `com.onerty.yeogi`를 스캔하므로 모두 등록됩니다. 의존하는 것은 `EntityManager`, `SettlementEventRecorder`(U2, 공통), `Clock`(없으면 `Clock.systemUTC()`)뿐이라 host·admin에서도 시작이 깨지지 않습니다.
- 의존 방향: customer·batch → yeogi-common `reservation` → yeogi-common `settlement.outbox`. 공통 쪽은 앱 패키지를 참조하지 않습니다.

## 3. 실패 영역

| 실패 | 영향 범위 | 격리 |
|---|---|---|
| 재고 행 잠금 대기·교착 | 같은 객실 유형·같은 숙박일의 예약 요청 | 409로 끝나고 롤백. 다른 날짜·객실 유형은 영향 없음(NFR7.16) |
| 사건 기록 실패(DB) | 그 예약 한 건 | 예약 전체 롤백(NFR7.19) |
| Redis 장애 | 예약 생성에 영향 없음(Redis 잠금 제거) | 블랙리스트·인증 코드 등 다른 기능은 기존 그대로 |
