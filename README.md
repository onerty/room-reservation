# f-lab-springboot-jpa-project-template

## 기존 서비스 기능 검증 현황

정산 기능 구현 전에 기존 숙박 서비스의 전체 API와 배치 작업을 실제로 실행해 확인한 결과입니다. 소스 코드는 바꾸지 않고 격리된 로컬 환경에서 실행했습니다(2026-11-28, 커밋 `644bdd7`). 코드 분석만 하고 실행하지 않은 기능은 PASS로 처리하지 않았습니다.

- 상세 환경, 재현 절차, 기대·실제 결과: [`verification/baseline-existing-features.md`](aidlc/spaces/default/intents/261127-host-settlement-spec/verification/baseline-existing-features.md)
- 재검증 스크립트와 테스트 데이터: [`scripts/baseline/`](scripts/baseline/README.md)

**집계: 검증 대상 23개 — PASS 22 · FAIL 0 · BLOCKED 0 · NOT TESTED 1**

| 모듈 | 대상 | PASS | FAIL | BLOCKED | NOT TESTED |
|---|---|---|---|---|---|
| yeogi-admin | 2 | 2 | 0 | 0 | 0 |
| yeogi-customer | 17 | 17 | 0 | 0 | 0 |
| yeogi-host | 1 | 1 | 0 | 0 | 0 |
| yeogi-batch | 3 | 2 | 0 | 0 | 1 |

관련 이슈는 [onerty/room-reservation](https://github.com/onerty/room-reservation/issues) 기준입니다. "범위 밖"은 정산 기능 구현 범위에 포함되지 않아 별도 bugfix가 필요한 항목입니다.

### yeogi-admin

| 기능 | Method / Endpoint | 결과 | 오류 원인 또는 미검증 사유 | 관련 이슈 |
|---|---|---|---|---|
| 약관 등록 | `POST /admin/api/terms` | PASS | 중복·잘못된 제목 거부도 확인 | - |
| 약관 개정 | `PATCH /admin/api/terms` | PASS | 새 버전 생성, 이전 버전 보존 | - |

### yeogi-customer

| 기능 | Method / Endpoint | 결과 | 오류 원인 또는 미검증 사유 | 관련 이슈 |
|---|---|---|---|---|
| 최신 약관 조회 | `GET /api/users/v1/terms/agree` | PASS | | - |
| 닉네임 추천 | `GET /api/users/v1/nicknames-recommendation` | PASS | 닉네임 사전은 등록 API가 없어 테스트 데이터로 넣음 | - |
| 휴대폰 인증번호 발송 | `GET /api/users/v1/phone/certification` | PASS | 기준선에서는 인증번호가 응답 메시지에 그대로 포함됐음. #15에서 응답에서 제거(CU3b). 실제 SMS 발송 코드는 아직 없어, `local`·`dev` 프로필에서만 인증번호를 로그에 남김(`prod`에서는 남기지 않음) | [#15](https://github.com/onerty/room-reservation/issues/15) |
| 휴대폰 인증번호 확인 | `POST /api/users/v1/phone/certification` | PASS | | - |
| 회원가입 | `POST /api/users/signup` | PASS | 기준선에서는 비밀번호를 평문으로 저장했음. #16에서 BCrypt 해시로 저장하고 로그인도 해시로 비교하도록 수정(CU5b) | [#16](https://github.com/onerty/room-reservation/issues/16) |
| 로그인 | `POST /api/users/v1/auth/token` | PASS | 기준선에서는 응답의 `user`에 회원 엔티티(비밀번호 포함)를 그대로 담았음. #17에서 회원 요약(`userId`·`userIdentifier`·`nickname`·`userType`)만 담도록 수정(CA1b). 비밀번호 비교는 #16에서 BCrypt로 변경 | [#17](https://github.com/onerty/room-reservation/issues/17) |
| 토큰 갱신 | `PATCH /api/users/v1/auth/token` | PASS | 새 access 토큰이 `refreshToken` 필드에 담기는 이름 문제 있음 | - |
| 로그아웃 | `DELETE /api/users/v1/auth/token` | PASS | 기준선에서는 블랙리스트를 확인하는 곳이 없어 로그아웃한 토큰과 refresh 토큰이 계속 동작했음. #18에서 인증 필터가 블랙리스트에 있는 접근 토큰을 401로 거부하고, 로그아웃 시 그 회원이 로그아웃 시각까지 발급받은 refresh 토큰을 모두 무효로 함(Redis 저장 유지, CA4). 다른 회원의 토큰은 영향 없음 | [#18](https://github.com/onerty/room-reservation/issues/18) |
| Redis 연결 설정 | (설정) `spring.data.redis.*` | PASS | 기준선에서는 `.env`를 무시하고 `localhost:6379`를 고정해 썼음. #14에서 수정 후 지정한 Redis·DB 사용 확인(RD1) | [#14](https://github.com/onerty/room-reservation/issues/14) |
| 내 정보 | `GET /api/users/v1/auth/me` | PASS | 기준선에서는 모든 `/api/**`가 인증 없이 허용돼, 토큰 없이 호출하면 401이 아니라 500이었음. #19에서 현재 인증 주체를 읽는 이 경로만 인증을 요구하고, 토큰이 없거나 잘못됐거나 만료됐으면 401로 응답(CA2). 다른 공개 흐름은 그대로 | [#19](https://github.com/onerty/room-reservation/issues/19) |
| 숙소 검색(페이지) | `GET /api/rooms/page` | PASS | | - |
| 숙소 검색(스크롤) | `GET /api/rooms/scroll` | PASS | | - |
| 숙소의 예약 가능 객실 유형 | `GET /api/rooms/{accommodationId}/rooms` | PASS | 기준선에서는 500(요청 필드 `AccommodationId`(대문자)가 경로 변수와 바인딩되지 않음). #20에서 필드 이름을 고치고, 조건이 잘못되면(값 누락, 0박 이하, 인원 1 미만) 400으로 응답(RO3) | [#20](https://github.com/onerty/room-reservation/issues/20) |
| 예약 생성 | `POST /api/reservation` | PASS | 동시 예약 시 객실 수만큼만 성공, 재고 0 미만 없음(U4). #63에서 인증을 요구하고 예약자를 토큰의 회원으로 정함: 토큰 없음 401, 본문에 다른 회원 id 403(RS5) | [#5](https://github.com/onerty/room-reservation/issues/5) (U4), [#63](https://github.com/onerty/room-reservation/issues/63) |
| 결제 | `POST /api/payment` | PASS | 기준선에서는 실패 결제 뒤 재결제 500, 확정 결제 없는 RESERVED 예약 발생, 인증 없이 결제 가능했음. U5에서 결제 시도를 확정 결제와 분리해 재결제 가능(PY3), 토큰 없음 401·다른 고객 403 p0002(PY4) | [#8](https://github.com/onerty/room-reservation/issues/8) (U5), [#4](https://github.com/onerty/room-reservation/issues/4) (U3) |
| 결제 취소 | `DELETE /api/payment` | PASS | 기준선에서는 성공 응답이지만 DB에 반영 안 됨, 환불 기록 없음, 재취소도 성공, 인증 없이 취소 가능했음. U5에서 예약·결제 CANCELED, 객실 해제, 재고 복구, 환불 기록 1건, 재취소 400(PY2), 토큰 없음 401·다른 고객 403 p0002(PY4) | [#8](https://github.com/onerty/room-reservation/issues/8) (U5), [#4](https://github.com/onerty/room-reservation/issues/4) (U3) |
| 취소 뒤 재고 반환·재예약 (흐름) | `DELETE /api/payment` → `POST /api/reservation` | PASS | 기준선에서는 결제 취소가 저장되지 않아 확인 불가(BLOCKED)였음. U5 후 #83에서 흐름 시나리오 추가: 매진 → 취소 200·재고 0→1 → 같은 날짜 재예약 200·풀린 객실 연결·재고 1→0(FL1) | [#8](https://github.com/onerty/room-reservation/issues/8) (U5), [#83](https://github.com/onerty/room-reservation/issues/83) |

### yeogi-host

| 기능 | Method / Endpoint | 결과 | 오류 원인 또는 미검증 사유 | 관련 이슈 |
|---|---|---|---|---|
| 숙소·객실 등록 | `POST /api/rooms/accommodation` | PASS | 다음 달 말까지 날짜별 객실·재고 생성. 호스트 생성 API가 없어 호스트는 테스트 데이터로 넣음 | - |

### yeogi-batch

| 기능 | Job | 결과 | 오류 원인 또는 미검증 사유 | 관련 이슈 |
|---|---|---|---|---|
| 미결제 예약 만료 | `ReservationExpireJob` | PASS | 앱 기동 시 1회 실행 기준. 주기 실행이 없는 문제는 별도 구현 예정 | [#9](https://github.com/onerty/room-reservation/issues/9) (U6) |
| 날짜별 객실 생성 | `RoomGenerationJob2` | PASS | 기준선에서는 `IllegalStateException: stream has already been operated upon or closed`로 실패했음. #21에서 Reader를 고치고 대상 월을 KST 기준으로 계산, 이미 있는 날짜의 객실은 다시 만들지 않음(BA2). 앱 기동 시 1회 실행 기준이며 주기 실행은 U6 | [#21](https://github.com/onerty/room-reservation/issues/21) |
| 객실 조회 테스트 실행기 | `RoomQueryTestRunner` | NOT TESTED | `@Component`가 주석 처리된 비활성 코드. 코드 변경 없이 실행 불가 | - |