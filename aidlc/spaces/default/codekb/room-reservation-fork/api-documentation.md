# API 문서

모든 엔드포인트는 JSON 바디를 사용하며, 별도 표기가 없으면 응답은 `BaseResponse` 포맷(`{data, meta}`)이다. 오류는 `GlobalExceptionHandler`가 `{url, statusCode, statusMessage, message, stack, meta:{message, code}}`로 응답한다. API 버전 표기는 일부 경로(`/v1/`)에만 있고, OpenAPI 명세는 없다.

인증 현황: `yeogi-customer`는 Spring Security를 쓰지만 `/api/**`를 모두 `permitAll`로 열어 두었고, JWT 필터는 `/api/users`로 시작하는 경로에서만 토큰을 해석한다(실패해도 차단하지 않음). `yeogi-host`, `yeogi-admin`에는 보안 설정이 없다. 즉 **현재 모든 API가 인증 없이 호출 가능**하다.

## yeogi-customer (포트 8083)

### 예약·결제 (정산 핵심)

| 메서드 | 경로 | 요청 | 응답 `data` | 오류 |
|---|---|---|---|---|
| POST | `/api/reservation` | `{userId, roomTypeId, checkIn: date, checkOut: date, guestCount: int}` | `{reservationId, checkIn, checkOut, guestCount, totalPrice: int, status: "PENDING", roomTypeId, userId}` | `ROOM_TYPE_NOT_FOUND`(404), `ROOM_STOCK_NOT_FOUND`(404), `USER_NOT_FOUND`(404), `LOCK_ACQUISITION_FAILED`(409), `LOCK_INTERRUPTED`(500) |
| POST | `/api/payment` | `{reservationId, amount: int}` | `{id, amount: int, paidAt: datetime, reservationId}` | `RESERVATION_NOT_FOUND`(404), `RESERVATION_ALREADY_PAID`(409), `RESERVATION_AMOUNT_MISMATCH`(400), `CONCURRENT_RESERVATION_CONFLICT`(409) |
| DELETE | `/api/payment` | `{reservationId}` (DELETE 요청 바디) | `{reservationId}` | `RESERVATION_NOT_FOUND`(404), `RESERVATION_NOT_PAYABLE`(400), `PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED`(400), `STOCK_NOT_FOUND`(404) |

관찰 사항:
- `userId`를 인증 주체가 아니라 요청 바디에서 받는다. 결제·취소도 요청자 본인 확인이 없다.
- 입력 검증 없음: `checkOut > checkIn`, `guestCount ≤ capacity`, `amount > 0` 검사 없음.
- 결제 취소 응답에 환불 금액·취소 시각이 없다.
- 결제는 멱등 키가 없다(같은 요청 재전송 시 두 번째는 `RESERVATION_ALREADY_PAID`).
- 예약·결제·취소 내역을 **조회**하는 API는 없다(고객용, 호스트용 모두). 정산이 읽을 수 있는 조회 API가 현재 존재하지 않는다.

### 숙소 검색

| 메서드 | 경로 | 요청(쿼리) | 응답 |
|---|---|---|---|
| GET | `/api/rooms/page` | `location, checkIn, checkOut, guestCount`, Spring `Pageable`(`page`, `size`) | Spring `Page<{name, location, lowestPrice}>` (BaseResponse 미적용) |
| GET | `/api/rooms/scroll` | 위 조건 + `lastId`(선택), `size`(기본 10) | `List<{name, location, lowestPrice}>` (BaseResponse 미적용, accommodation.id 내림차순 커서) |
| GET | `/api/rooms/{accommodationId}/rooms` | `AccommodationId, checkIn, checkOut, guestCount` (`@ModelAttribute`; 경로 변수가 아닌 쿼리/바인딩 필드 `AccommodationId` 사용) | `List<{roomName, capacity, price(=pricePerNight×박수), description}>` |

### 회원·인증·약관 (필요한 만큼만 기록)

| 메서드 | 경로 | 요약 |
|---|---|---|
| POST | `/api/users/signup` | `{signupType, nick, phoneNumber, gender, birth, agreements:[{termId,isAgreed}], uid(email), upw}` → `{uno, marketingAcceptance}` |
| GET | `/api/users/v1/terms/agree` | 최신 버전 약관 목록 |
| GET | `/api/users/v1/nicknames-recommendation` | 랜덤 닉네임 20개 |
| GET | `/api/users/v1/phone/certification?phoneNumber=` | 인증코드 생성·Redis 저장(5분). 응답 메시지에 코드 포함 |
| POST | `/api/users/v1/phone/certification` | `{phoneNumber, certificationNumber}` 검증 |
| POST | `/api/users/v1/auth/token` | 로그인 `{email, password}` → `{accessToken, refreshToken, user}` (User 엔티티 전체를 응답, 비밀번호 필드 포함) |
| PATCH | `/api/users/v1/auth/token` | `{refreshToken}` → 새 액세스 토큰(응답 필드명은 `refreshToken`) |
| DELETE | `/api/users/v1/auth/token` | `Authorization: Bearer` 액세스 토큰을 Redis 블랙리스트에 저장 |
| GET | `/api/users/v1/auth/me` | `"Hi, {username}"` 문자열 |

## yeogi-host (포트 8084)

| 메서드 | 경로 | 요청 | 응답 `data` | 오류 |
|---|---|---|---|---|
| POST | `/api/rooms/accommodation` | `{name, location, hostId, roomTypes:[{name, capacity, pricePerNight: int, description, rooms:[{roomNumber, floor}]}]}` | `{AccommodationId}` | `HOST_NOT_FOUND`(404) |

관찰 사항: 호스트 생성/조회 API가 없다(`host` 행은 외부에서 미리 존재해야 함). 호스트가 자신의 예약·매출을 조회하는 API도 없다. 숙소/객실타입 수정·삭제 API 없음.

## yeogi-admin (포트 8082)

| 메서드 | 경로 | 요청 | 응답 `data` | 오류 |
|---|---|---|---|---|
| POST | `/admin/api/terms` | `{title(TermTitle 이름), isRequired, content}` | `{termId, title, isRequired, content, version}` | `TERM_MISSING_FIELD`(400), `INVALID_TERM_TITLE`(403), `ALREADY_EXIST_TERM`(409) |
| PATCH | `/admin/api/terms` | `{title, content}` | 새 버전 약관 | `TERM_NOT_FOUND`(404), `TERM_CONFLICT`(409) |

관찰 사항: 관리자용 예약·결제·정산 관리 API는 없다.

## yeogi-batch (포트 8085)

HTTP API 없음. 앱 기동 시 두 Job이 실행된다.

| Job | 트리거 | 파라미터 |
|---|---|---|
| `ReservationExpireJob` (`reservationExpireStep`) | `ReservationExpireJobRunner` (CommandLineRunner) | `time = currentTimeMillis` |
| `RoomGenerationJob2` (`roomInsertStep` → `stockUpdateStep`) | `RoomGenerationJobRunner` (ApplicationRunner) | `time = currentTimeMillis` |

## 내부 API / 통합 지점

- 앱 간 HTTP 호출, 메시지 브로커, 도메인 이벤트 발행: 없음.
- 외부 결제대행(PG), SMS 발송 서비스: 연동 없음(SMS는 코드 생성만).
- 유일한 통합 지점은 공유 MySQL 테이블(`reservation`, `payment`, `payment_cancel`, `room_type`, `accommodation`, `host`, `users` 등; 테이블·컬럼 이름은 Hibernate 기본 네이밍 전략으로 생성)이다.

## 오류 코드 참고

`ErrorType`(`yeogi-common/.../exception/ErrorType.java`)에서 `r0001`, `r0002`, `r0003` 코드가 객실/재고 오류와 예약 오류에 중복 사용된다. 클라이언트나 정산 서비스가 코드로 오류를 구분하면 혼동된다.
