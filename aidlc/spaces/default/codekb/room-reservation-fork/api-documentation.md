# API 문서 — room-reservation-fork (yeogi)

OpenAPI/Swagger 문서는 없으며, 아래는 컨트롤러 코드에서 직접 추출한 내용입니다. 모든 엔드포인트는 요청 본문을 JSON으로 받고(`@RequestBody`), 검색 API만 쿼리 파라미터를 씁니다.

## 공통 규약

### 성공 응답 — `BaseResponse.success<T>`

```json
{ "data": { }, "meta": { "message": null, "code": null } }
```

예외: 고객 검색 3종은 `Page`/`List`를 래퍼 없이 반환하고, `GET /api/users/v1/auth/me`는 일반 문자열을 반환합니다.

### 오류 응답 — `BaseResponse.error`

```json
{
  "url": "uri=/api/payment",
  "statusCode": 400,
  "statusMessage": "BAD_REQUEST",
  "message": "결제 완료된 예약만 취소할 수 있습니다.",
  "stack": "",
  "meta": { "message": "결제 완료된 예약만 취소할 수 있습니다.", "code": "r0004" }
}
```

- `YeogiException(ErrorType)` → `ErrorType`의 HTTP 상태·코드·메시지.
- 그 밖의 모든 `Exception` → 500, 코드 `common`.

### 인증

| 앱 | 방식 | 실제 적용 범위 |
|----|------|----------------|
| `yeogi-customer` | `Authorization: Bearer <JWT>`(HS512, subject = `userIdentifier`(이메일), access 1시간, refresh 7일) | `SecurityConfig`가 `/api/**`를 모두 `permitAll`. `JwtAuthenticationFilter`는 `/api/users`로 시작하는 경로에서만 토큰을 해석해 `SecurityContext`를 채우며, 토큰이 없거나 잘못돼도 요청을 막지 않음 |
| `yeogi-host` | 없음 | Spring Security 의존 없음 |
| `yeogi-admin` | 없음 | Spring Security 의존 없음 |

따라서 예약·결제·결제 취소 API는 인증 없이 호출되며, 사용자 식별은 요청 본문의 `userId`(예약)나 `reservationId`(결제·취소)에 의존합니다.

## yeogi-customer (포트 8083)

### 인증 — `AuthController` (`/api/users`)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /api/users/v1/auth/token` | `{email, password}` | `LoginResponse{accessToken, refreshToken, user}` — `user`는 `User` 엔티티 전체(비밀번호 포함) | `USER_NOT_FOUND`(b0001, 404), `INVALID_PASSWORD`(b0002, 401) |
| `PATCH /api/users/v1/auth/token` | `{refreshToken}` | `TokenRefreshResponse{refreshToken}` — 필드명과 달리 새 access token | `INVALID_REFRESH_TOKEN`(b0004, 403), `LOGGED_OUT_TOKEN`(b0007, 401) |
| `DELETE /api/users/v1/auth/token` | 헤더 `Authorization` | `MessageResponse{message}` | `INVALID_ACCESS_TOKEN`(b0003, 401) |
| `GET /api/users/v1/auth/me` | 헤더 `Authorization` | 문자열 `"Hi, <username>"` | 토큰 없으면 `userDetails` null → 500 가능 |

### 회원 — `UserController` (`/api/users`)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /api/users/signup` | `UserSignupRequest{signupType, nick, phoneNumber, gender, birth, agreements[{termId,isAgreed}], uid, upw}` | `UserSignupResponse{uno, marketingAcceptance}` | a0004~a0010 |
| `GET /api/users/v1/terms/agree` | — | `TermResponse{terms[{id,title,content,isRequired}]}` | `TERMS_NOT_FOUND`(a0001) |
| `GET /api/users/v1/nicknames-recommendation` | — | `NicknameResponse{nicknames[20]}` | — |
| `GET /api/users/v1/phone/certification?phoneNumber=` | 쿼리 | `MessageResponse` — 메시지에 인증 코드 포함 | — |
| `POST /api/users/v1/phone/certification` | `{phoneNumber, certificationNumber}` | `MessageResponse` | `SMS_AUTH_FAILED`(a0003) |

### 숙소·객실 검색 — `customer.room.RoomController` (`/api/rooms`)

| 메서드·경로 | 파라미터 | 응답(래퍼 없음) |
|-------------|----------|----------------|
| `GET /api/rooms/page` | `location, checkIn, checkOut, guestCount` + `Pageable(page,size,sort)` | `Page<SearchAccommodationResponse{name, location, lowestPrice}>` |
| `GET /api/rooms/scroll` | 위와 같음 + `lastId`(선택), `size`(기본 10) | `List<SearchAccommodationResponse>` — 숙소 id 내림차순 커서 |
| `GET /api/rooms/{accommodationId}/rooms` | `@ModelAttribute`: `AccommodationId, checkIn, checkOut, guestCount` | `List<SearchAccommodationRoomResponse{roomName, capacity, price, description}>` |

가용성 판단: 투숙 기간(`checkIn` ~ `checkOut-1`)의 모든 날짜에 `RoomTypeStock.stock > 0`이고 `capacity >= guestCount`. 경로 변수 `{accommodationId}`는 바인딩에 쓰이지 않고 쿼리/폼 필드 `AccommodationId`(대문자 A)가 쓰입니다.

### 예약 — `ReservationController` (`/api/reservation`)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /api/reservation` | `CreateReservationRequest{userId, roomTypeId, checkIn, checkOut, guestCount}` | `CreateReservationResponse{reservationId, checkIn, checkOut, guestCount, totalPrice, status("PENDING"), roomTypeId, userId}` | `ROOM_TYPE_NOT_FOUND`(r0001), `ROOM_STOCK_NOT_FOUND`(r0002), `USER_NOT_FOUND`(b0001), `LOCK_ACQUISITION_FAILED`(l0001, 409), `LOCK_INTERRUPTED`(l0002, 500) |

예약 조회·목록·취소 엔드포인트는 없습니다.

### 결제 — `PaymentController` (`/api/payment`)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /api/payment` | `CreatePaymentRequest{reservationId, amount}` | `CreatePaymentResponse{id, amount, paidAt, reservationId}` | `RESERVATION_NOT_FOUND`(r0001, 404), `RESERVATION_ALREADY_PAID`(r0002, 409), `RESERVATION_AMOUNT_MISMATCH`(r0003, 400), `CONCURRENT_RESERVATION_CONFLICT`(l0003, 409) |
| `DELETE /api/payment` | 본문 `CancelPaymentRequest{reservationId}` | `CancelPaymentResponse{reservationId}` | `RESERVATION_NOT_FOUND`(r0001), `RESERVATION_NOT_PAYABLE`(r0004, 400), `PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED`(p0001, 400), `STOCK_NOT_FOUND`(s0001, 404) |

`DELETE /api/payment`가 현재 유일한 취소 API입니다. DELETE에 요청 본문을 싣는 형태이며, 처리 내용과 결함은 [architecture.md](architecture.md) Interaction Diagrams 3과 [code-quality-assessment.md](code-quality-assessment.md)에 있습니다.

## yeogi-host (포트 8084)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /api/rooms/accommodation` | `CreateAccommodationRequest{name, location, hostId, roomTypes[{name, capacity, pricePerNight, description, rooms[{roomNumber, floor}]}]}` | `CreateAccommodationResponse{AccommodationId}` | `HOST_NOT_FOUND`(h0001, 404) |

호스트용 예약 조회·취소 API는 없습니다.

## yeogi-admin (포트 8082)

| 메서드·경로 | 요청 | 응답 `data` | 주요 오류 |
|-------------|------|-------------|-----------|
| `POST /admin/api/terms` | `RegisterTermRequest{title(TermTitle 이름), isRequired, content}` | `TermResponse{termId, title, isRequired, content, version}` | `TERM_MISSING_FIELD`(t0003), `INVALID_TERM_TITLE`(t0004, 403), `ALREADY_EXIST_TERM`(t0001) |
| `PATCH /admin/api/terms` | `UpdateTermRequest{title, content}` | `TermResponse`(version +1인 새 행) | `TERM_NOT_FOUND`(t0002), `TERM_CONFLICT`(t0005) |

## 내부 인터페이스

### 배치 Job (`yeogi-batch`)

| Job | 실행 방식 | 단계 | 입력 → 출력 |
|-----|-----------|------|-------------|
| `ReservationExpireJob` | `ReservationExpireJobRunner`(CommandLineRunner), 기동 시 1회, 파라미터 `time` | `reservationExpireStep`(chunk 100) | `PENDING` 이고 `updatedAt < 기동시각-15분`인 예약 → `CANCELED`, `Room` 해제, 재고 +1 |
| `RoomGenerationJob2` | `RoomGenerationJobRunner`(ApplicationRunner), 기동 시 1회 | `roomInsertStep` → `stockUpdateStep`(chunk 100) | 다음 달 1일~말일의 `Room`(실제 객실 수만큼) → 같은 기간 `RoomTypeStock`(이미 있으면 건너뜀) |

`spring.batch.job.enabled: false`이므로 Boot 자동 실행은 꺼져 있고, 위 러너 두 개가 기동할 때마다 두 Job을 모두 실행합니다. 스케줄러(`@Scheduled`, cron)는 없습니다.

### 모듈 간 공개 계약

`yeogi-common`이 제공하는 것: JPA 엔티티와 enum, `ErrorType`/`YeogiException`, `GlobalExceptionHandler`(컴포넌트 스캔으로 각 앱에 등록), `BaseResponse`/`MessageResponse`, `Checkable`, `ValidationPatterns`, `@Timed`. 상세 의존은 [dependencies.md](dependencies.md)에 있습니다.

### 오류 코드 표

`ErrorType` 전체 목록은 `yeogi-common/src/main/java/com/onerty/yeogi/common/exception/ErrorType.java`에 있습니다. 코드 `r0001`~`r0003`은 객실 계열과 예약 계열이 같은 값을 공유합니다(→ [code-quality-assessment.md](code-quality-assessment.md)).
