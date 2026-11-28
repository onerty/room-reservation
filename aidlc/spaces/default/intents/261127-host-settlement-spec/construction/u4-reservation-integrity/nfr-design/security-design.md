# U4 보안 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/security-requirements.md`(NFR7.10~NFR7.15), `functional-design/rules.md`(BR1, BR5), `inception/contract-design/contract-summary.md`(C2), 구현 단계 Security 규칙

U4는 인증·권한 구조를 바꾸지 않습니다. 아래는 데이터 무결성, 입력과 오류, 사건·로그의 개인정보에 대한 통제입니다.

## 1. 귀속 스냅샷 위조·변경 방지 (NFR7.10)

- `CreateReservationRequest`에 필드를 더하지 않습니다. 스냅샷은 서버가 `roomType.accommodation`과 `accommodation.host`에서 읽습니다.
- `Reservation`의 두 참조는 생성 때만 설정합니다. 열 매핑을 수정 불가(`updatable = false`)로 둡니다. 그러면 이후 상태 전이나 다른 코드가 엔티티 값을 바꿔도 UPDATE 문에 들어가지 않습니다.
  - 이 속성은 DB 스키마 비교에 영향을 주지 않습니다(매핑 속성).
- 스냅샷을 바꾸는 API는 없습니다. U7 초기 반영도 기존 행의 열을 쓰지 않고 사건으로만 귀속을 판단합니다(BR1.3).

## 2. 음수 재고·이중 배정 방지 (NFR7.11)

통제를 두 겹으로 둡니다.
- **첫째, 재고 행 배타 잠금(BR5.1):** 같은 날짜·객실 유형의 생성자를 차례로 세웁니다.
- **둘째, 조건부 UPDATE(BR5.3):**
  - 재고: `UPDATE room_type_stock SET stock = stock - 1 WHERE room_type_id = ? AND date = ? AND stock >= 1`
  - 객실: `UPDATE room SET status = 'RESERVED', reservation_id = ? WHERE id = ? AND status = 'AVAILABLE' AND reservation_id IS NULL`
  - 바뀐 행 수가 1이 아니면 거부하고 롤백합니다. 잠금을 거치지 않는 기존 쓰기가 섞여도 음수와 이중 배정은 남지 않습니다.

벌크 UPDATE 뒤에는 같은 트랜잭션에서 그 재고·객실 엔티티를 다시 쓰지 않습니다. 영속성 문맥의 오래된 값이 덮어쓰지 않게 하기 위해서입니다.

알려진 한계: 기존 취소·만료 코드의 재고 값 어긋남은 남습니다(nfr-requirements NFR7.11).

## 3. 입력과 오류 응답 (NFR7.14)

| 경우 | 응답 | 검사 시점 |
|---|---|---|
| 객실 유형 없음 | 404 r0001 "존재하지 않는 RoomType입니다." | 트랜잭션 시작 직후, 잠금 전 |
| 숙소 또는 숙소 호스트 없음 | 409 r0006 "숙소의 호스트 정보가 없어 예약할 수 없습니다"(신규) | 트랜잭션 시작 직후, 잠금 전 |

트랜잭션은 `reserveRoom` 하나뿐입니다(reliability-design 1절). 검사를 다른 메서드로 나누지 않습니다. 같은 클래스 안에서 부르면 트랜잭션 프록시를 거치지 않기 때문입니다.
| 재고·객실 없음, 조건부 UPDATE 실패 | 404 r0002 "해당 날짜에 대한 재고가 없습니다." | 잠금 후 |
| 사용자 없음 | 404 b0001 | 저장 전(롤백) |
| 잠금 대기 초과·교착 | 409 l0001 "락을 획득하지 못했습니다." | 어디서든 |

- 잠금 실패는 예외 종류가 아니라 원인으로 판정합니다.
  - `ReservationInventory`는 `EntityManager`를 직접 쓰는 일반 컴포넌트라 Spring Data의 예외 변환이 적용되지 않습니다. 그래서 MySQL 1205·1213은 `jakarta.persistence.PessimisticLockException`·`LockTimeoutException`·`PersistenceException` 등으로 올라올 수 있습니다.
  - 판정 기능 하나(`LockFailures.isLockFailure`)가 예외의 원인 사슬을 따라가며 판정합니다. `SQLException`의 MySQL 오류 번호 1205·1213, SQLState `40001`, `PessimisticLockingFailureException`, `jakarta.persistence.PessimisticLockException`, `LockTimeoutException` 중 하나가 있으면 잠금 실패입니다.
  - 잠금 실패이면 `YeogiException(LOCK_ACQUISITION_FAILED)`으로 바꿔 던집니다. 그 밖의 예외는 그대로 전파합니다.
- 커밋할 때 늦게 나는 오류도 잡도록 메서드 끝에서 명시적으로 flush합니다. 이 flush도 같은 판정을 거칩니다.
- 대기 초과와 교착 각각 통합 테스트로 409와 변경 0건을 확인합니다(NFR8.4, NFR8.8).
- 응답 본문은 공통 오류 형식이고, 예외 메시지와 스택은 넣지 않습니다(기존 `GlobalExceptionHandler`).

## 4. 사건과 로그의 개인정보 (NFR7.12, NFR7.13)

- 상태 변경 사건 본문은 `{reservationId, previousStatus, newStatus, cause}` 네 필드로 고정한 값 객체(record)로 만듭니다. 사용자·금액·날짜는 넣지 않습니다.
- 결과 로그(observability-design)는 예약 ID와 사유 분류만 남깁니다. `userId`, 요청 본문, 이메일·전화번호는 넣지 않습니다.

## 5. 보안 설정 파일 (NFR7.15)

`JwtAuthenticationFilter`, `SecurityConfig`는 바꾸지 않습니다. 예약 API `/api/reservation`의 인증 여부도 그대로입니다. PR 전에 `git diff`로 확인합니다.
