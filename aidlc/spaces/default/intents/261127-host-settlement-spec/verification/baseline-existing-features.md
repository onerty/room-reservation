# 기존 서비스 기능 기준선 검증

> 구현 단계 진입 전, 소스 코드를 바꾸지 않고 기존 숙박 서비스의 **전체 API와 배치 작업**을 실제로 실행해 현재 동작을 기록합니다(2026-11-28, 사람이 지시).
> 이 결과는 U4·U5·U6의 특성 테스트(변경 전 현재 동작을 고정하는 테스트, NFR8)의 기대값이 되고, 구현 단위마다 회귀 확인의 기준선이 됩니다.
> 근거 문서: `codekb/room-reservation-fork/code-quality-assessment.md`, `inception/requirements-analysis/requirements.md`, `inception/units-generation/unit-of-work.md`
> 검증 키트: [`scripts/baseline/`](../../../../../../scripts/baseline/README.md) · 요약: 저장소 루트 `README.md`의 "기존 서비스 기능 검증 현황"

**판정: 구현을 막는 선행 오류 없음.** 22개 검증 대상 중 PASS 10, FAIL 10, BLOCKED 1, NOT TESTED 1입니다(2026-11-29 #14 반영 후 23개 중 PASS 11: Redis 연결 설정 대상 추가. 같은 날 #15·#20·#17·#16·#21 반영 후 23개 중 PASS 16 · FAIL 5 · BLOCKED 1 · NOT TESTED 1. #18·#19 반영 후 PASS 18 · FAIL 3 · BLOCKED 1 · NOT TESTED 1. U4 반영 후 PASS 19 · FAIL 2 · BLOCKED 1 · NOT TESTED 1: 예약 생성 대상의 RS2·RS3 PASS. U5 반영 후 PASS 21 · FAIL 0 · BLOCKED 1 · NOT TESTED 1: 결제·결제 취소 대상의 PY2·PY3·PY4 PASS. #83 반영 후 PASS 22 · FAIL 0 · BLOCKED 0 · NOT TESTED 1: 흐름 FL1 PASS). 정산의 원천 데이터와 직접 관련된 결함(예약·결제·취소)은 승인된 단위(U3·U4·U5·U6)에서 해결됩니다. 회원 인증 보안 결함, 숙소 객실 조회 오류, 객실 생성 배치 오류는 승인된 범위 밖이므로 별도 bugfix 후보로 분리합니다.

## 1. 검증 대상 식별

Controller와 Batch 코드(`@RestController`, `@*Mapping`, `JobBuilder`, `ApplicationRunner`/`CommandLineRunner`)를 기준으로 식별했습니다.

| 모듈 | 대상 | 수 |
|---|---|---|
| yeogi-admin | `TermController` (약관 등록·개정) | 2 |
| yeogi-customer | `UserController` 5, `AuthController` 4, `RoomController` 3, `ReservationController` 1, `PaymentController` 2 | 15 |
| yeogi-host | `RoomController` (숙소 등록) | 1 |
| yeogi-batch | `ReservationExpireJob`, `RoomGenerationJob2`, `RoomQueryTestRunner`(비활성) | 3 |
| 사용자 흐름 | 결제 취소 뒤 재고 반환과 같은 날짜 재예약 | 1 |
| yeogi-common | 엔드포인트·배치 없음 (공통 라이브러리) | 0 |
| **합계** | | **22** |

## 2. 검증 환경

- 커밋: `feature-try-ai-dlc` `644bdd7` 기준 (소스 코드 변경 없음)
- DB: 로컬 `compose.yaml`의 MySQL 8.4, **격리 스키마 `yeogi_baseline`** (개발 스키마 `yeogi-v2`는 건드리지 않음). 실행마다 비우고 각 앱의 자동 스키마 갱신으로 테이블을 만듦
- Redis: 앱이 실제로 쓰는 `localhost:6379` DB 0. 앱은 `.env`의 `REDIS_HOST/REDIS_PORT`를 무시합니다(`RedissonConfig`의 고정 주소를 Redisson 스타터가 Spring Data Redis에도 씀). 그래서 테스트용 키만 만들고 실행 후 지움
  - 2026-11-29 #14([PR #32](https://github.com/onerty/room-reservation/pull/32)) 이후: 앱이 `spring.data.redis.*`(`REDIS_HOST`·`REDIS_PORT`)를 읽음. 키트는 `.env`의 Redis와 `BASELINE_REDIS_DB`(1~15)를 써서 브랜치마다 Redis 키를 분리함
- 앱: admin(8082), customer(8083), host(8084), batch(8085)를 boot jar로 실행. batch만 `P6SPY_DB_URL`, `SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=always`를 실행 시 환경 변수로 지정
- 외부 부작용: SMS 발송과 PG 연동 코드가 없음(인증번호는 Redis에만 저장, 결제는 금액 비교만). 외부 호출 없음
- 실행: 2026-11-28 1차(예약·결제·취소·동시성·만료·객실 생성), 같은 날 2차(전체 22개 대상, 키트로 재실행). 두 실행에서 겹치는 항목의 결과는 같았습니다.

## 3. 재현 절차

[`scripts/baseline/README.md`](../../../../../../scripts/baseline/README.md)를 따릅니다: `reset.sh` → `start-apps.sh` → `run-scenarios.sh` → `run-batch.sh` → `stop-apps.sh`. 항목별 결과는 `build/baseline/results.tsv`에 남습니다.

테스트 데이터는 API로 만들 수 없는 것만 `seed.sql`로 넣습니다(호스트 1명, 닉네임 사전, 보조 고객 1명). 나머지는 사용자 흐름 순서대로 API로 만듭니다: 관리자 약관 등록 → 고객 약관 조회·인증·가입·로그인 → 호스트 숙소 등록 → 고객 검색·예약·결제·취소 → 배치.

## 4. 항목별 기대 결과와 실제 결과

"기대"는 기능이 올바를 때의 동작입니다. 실제와 다르면 FAIL입니다. ID는 `results.tsv`의 ID와 같습니다.

### yeogi-admin

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| AD1 | 약관 3종 등록 | 200, version 1 행 3개 | 200, 3행 | PASS |
| AD2 | 같은 제목 재등록 | 4xx | 409 "이미 존재하는 약관입니다." | PASS |
| AD3 | 정의되지 않은 제목 | 4xx | 403 "유효하지 않은 약관 제목입니다." | PASS |
| AD4 | 약관 개정 | 200, 버전 1·2 모두 보존 | 200, 버전 1,2 | PASS |
| AD5 | 등록되지 않은 약관 개정 | 4xx | 404 | PASS |

### yeogi-customer: 회원·인증

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| CU1 | 최신 약관 조회 | 200, 3건, 이용약관은 최신 버전 id | 200, 최신 버전 id 반환 | PASS |
| CU2 | 닉네임 추천 | 200, 사전 조합 8개 | 200, 8개 | PASS |
| CU3 | 인증번호 발송 | 200, Redis에 코드, TTL ≤ 300초 | 200, 저장됨, TTL 300초 | PASS |
| CU3b | 인증번호 비노출 | 응답에 인증번호 없음 | **응답 메시지에 인증번호 포함** → 2026-11-29 #15([PR #34](https://github.com/onerty/room-reservation/pull/34)) 후 응답에 인증번호·전화번호 없음 | PASS |
| CU4 | 인증번호 확인 | 틀린 코드 4xx, 맞는 코드 200, 키 삭제 | 401 / 200 / 삭제됨 | PASS |
| CU5 | 회원가입 | 200, users 1행, 약관 동의 3행(마케팅 미동의) | 200, 저장됨 | PASS |
| CU5b | 비밀번호 저장 형태 | 해시 저장 | **평문 저장** → 2026-11-29 #16([PR #39](https://github.com/onerty/room-reservation/pull/39)) 후 BCrypt 해시 저장·비교 | PASS |
| CU6 | 중복 가입 | 4xx | 409 | PASS |
| CU7 | 필수 약관 미동의 가입 | 4xx | 400 | PASS |
| CA1 | 로그인 | 틀린 비밀번호 4xx, 맞으면 200과 토큰 2개 | 401 / 200, 토큰 발급 | PASS |
| CA1b | 로그인 응답 | 비밀번호 비노출 | **응답의 `user` 객체에 비밀번호 포함** → 2026-11-29 #17([PR #38](https://github.com/onerty/room-reservation/pull/38)) 후 회원 요약(userId·userIdentifier·nickname·userType)만 반환 | PASS |
| CA2 | 내 정보 | 토큰 있으면 200, 없으면 401/403 | 200 / **500** (인증 주체가 없을 때 처리 안 됨) → 2026-11-29 #19([PR #45](https://github.com/onerty/room-reservation/pull/45)) 후 토큰 없으면 401 | PASS |
| CA3 | 토큰 갱신 | 200, 새 access 토큰 | 200 (새 access 토큰이 `refreshToken` 필드에 담김) | PASS |
| RD1 | 앱이 지정한 Redis 사용 (2026-11-29 추가) | `.env`·`BASELINE_REDIS_DB`가 지정한 Redis에 키 저장, `localhost:6379` DB 0에는 없음 | #14 수정 후 지정한 Redis·DB에 저장, DB 0에 없음 | PASS (신규) |
| CA4 | 로그아웃 | 200, 블랙리스트 등록, 이후 그 토큰과 refresh 토큰 거부 | 200, 등록됨, **로그아웃한 토큰으로 /me 200, refresh 갱신 200** (블랙리스트를 아무도 확인하지 않음) → 2026-11-29 #18([PR #44](https://github.com/onerty/room-reservation/pull/44)) 후 로그아웃한 access 토큰 401, refresh 갱신 거부 | PASS |

참고: 회원가입은 휴대폰 인증을 마쳤는지 확인하지 않습니다(인증 없이 가입 가능). 요구사항이 정의되지 않아 판정 대상에서 뺐습니다.

### yeogi-host

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| HO1 | 숙소·객실 유형·객실 등록 | 200, 오늘~다음 달 말 날짜별 객실과 재고 | 200, 객실 68개(2026-11-28~12-31), 재고 34일×2 | PASS |
| HO2 | 없는 호스트 | 4xx | 404 | PASS |

### yeogi-customer: 숙소 검색

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| RO1 | 숙소 검색(페이지) | 200, 1건, 최저가 50000 | 200, 1건, 50000 | PASS |
| RO2 | 숙소 검색(스크롤) | 200, 1건 | 200, 1건 | PASS |
| RO3 | 숙소의 예약 가능 객실 유형 | 200, 1건, 2박 100000 | **500 "eq(null) is not allowed"**. 요청 레코드 필드가 `AccommodationId`(대문자)라 경로 변수 `accommodationId`가 바인딩되지 않음 → 2026-11-29 #20([PR #37](https://github.com/onerty/room-reservation/pull/37)) 후 200, 잘못된 조건은 400 | PASS |

### yeogi-customer: 예약·결제·취소

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| RS1 | 예약 생성(2박) | 200, PENDING, 객실 2개 연결, 재고 2→1 | 일치 | PASS |
| RS2 | 동시 예약 3건(객실 2개) | 2건만 성공, 객실 2개 연결, 재고 0 | 기준선: **3건 모두 성공, 객실 연결 1개, 재고 1** (차감 유실). U4 반영 후(2026-11-29): 예약 2건, 객실 연결 2개, 재고 0 | PASS |
| RS3 | 이어서 같은 날짜 예약 | 4xx(재고 없음) | 기준선: **200**. 객실 2개에 예약 4건, 그중 2건은 객실 없음. U4 반영 후: 404, 예약 2건, 재고 0 | PASS |
| RS4 | 없는 객실 유형 | 4xx | 404 | PASS |
| PY1 | 결제(정확한 금액) | 200, 예약 RESERVED, 결제 COMPLETED | 일치 | PASS |
| PY2 | 결제 취소 | 200, 예약·결제 CANCELED, 객실 해제, 재고 복구, 환불 기록 1건, 재취소 4xx | 기준선: **200인데 DB 변화 없음**(RESERVED/COMPLETED, 객실 유지, 재고 그대로, 환불 기록 0건). **재취소도 200**. U5 반영 후(2026-11-29): 200, CANCELED/CANCELED, 객실 0, 재고 1→2, 환불 기록 1건, 재취소 400 | PASS |
| PY3 | 금액 불일치 후 재결제 | 1차 4xx, 2차 200, COMPLETED 결제 1건 | 1차 400(FAILED 행에 결제 시각 기록), **2차 500**(`payment.reservation_id` 유니크 제약). **예약은 RESERVED로 저장되어 확정 결제 없는 RESERVED 예약이 남음**. U5 반영 후: 1차 400, 2차 200, RESERVED·COMPLETED | PASS |
| PY4 | 남의 예약 결제·취소 거부(토큰 없음 401, 다른 고객 403) | 401/403 | 기준선: **둘 다 200** (요청 본문의 예약 ID만으로 누구나 처리). U5 반영 후: 토큰 없음 401·401, 다른 고객 403 p0002·403 p0002, 예약 그대로 | PASS |
| FL1 | 취소 뒤 재고 반환과 같은 날짜 재예약 | 재고가 돌아오고 재예약 가능 | **BLOCKED**: PY2가 저장되지 않아 취소 경로의 재고 반환을 확인할 수 없음. 테스트 데이터로 상태를 꾸미면 취소 기능이 아니라 데이터를 검증하게 되므로, 독립 검증 불가로 판단함. 재고 반환 로직 자체는 만료 경로(BA1)에서 PASS. U5 반영 후 PY2에서 취소 시 객실 해제·재고 복구는 확인됨. #83(PR #84, 2026-11-29)에서 흐름 시나리오 추가 후: 매진(추가 예약 404) → 취소 200, 객실 해제·재고 0→1 → 같은 날짜 재예약 200·PENDING·풀린 객실 연결·재고 1→0 | PASS |

### yeogi-batch

| ID | 확인 내용 | 기대 | 실제 | 판정 |
|---|---|---|---|---|
| BA1 | `ReservationExpireJob` (앱 기동 시 1회) | COMPLETED, 대상 예약 CANCELED, 객실 해제, 재고 복구 | 일치 | PASS |
| BA2 | `RoomGenerationJob2` | COMPLETED, 이후 날짜 객실 생성 | **FAILED** `IllegalStateException: stream has already been operated upon or closed`. 객실 마지막 날짜 변화 없음 → 2026-11-29 #21([PR #40](https://github.com/onerty/room-reservation/pull/40)) 후 COMPLETED, KST 기준 다음 달 객실 생성, 재실행 중복 없음 | PASS |
| BA3 | `RoomQueryTestRunner` | - | `@Component`가 주석 처리되어 실행되지 않는 코드. 코드를 바꾸지 않고는 실행할 수 없음 | NOT TESTED |

BA1 참고: 만료 배치는 앱을 띄울 때 한 번만 돌고 주기 실행이 없습니다(FR9.1). 이번 판정은 "한 번 실행했을 때의 처리"만 다룹니다. 주기 실행은 U6에서 구현합니다.

## 5. 기능별 판정과 처리

| 기능 | 판정 | 처리 | 근거 |
|---|---|---|---|
| 예약 생성 (동시성·매진) | 해결 (RS2·RS3 PASS) | U4 (#5) | FR8.1, FR8.2. 기준선 회귀 0건. DB 트랜잭션과 재고 행 잠금으로 바꿈 |
| 결제 (원자성·실패 결제·결제 시각) | 해결 (PY3 PASS) | U5 (#8), PR #81 머지(2026-11-29) | FR1.2, FR6.1, FR6.2. 기준선 회귀 0건 |
| 결제·취소 요청자 확인 | 해결 (PY4 PASS) | U3 (#4), U5 (#8) | FR7.1. 다른 고객 403 p0002 |
| 결제 취소 (미저장·환불 기록) | 해결 (PY2 PASS) | U5 (#8) | FR1.1, FR2 |
| 취소 뒤 재고 반환·재예약 | 해결 (FL1 PASS) | U5 (#8), #83 PR #84 머지(2026-11-29) | FR1.1. 기준선 회귀 0건 |
| 만료 배치 주기 실행 | (BA1 범위 밖) | U6 (#9) | FR9.1 |
| 인증번호 응답 노출, 비밀번호 평문 저장, 로그인 응답 비밀번호 노출 | 해결 (CU3b·CU5b·CA1b PASS) | #15·#16·#17 머지(2026-11-29, PR #34·#39·#38) | 기준선 회귀 0건 |
| 로그아웃 무효화 안 됨, 토큰 없는 /me 500 | 해결 (CA4·CA2 PASS) | #18·#19 머지(2026-11-29, PR #44·#45) | 기준선 회귀 0건. 로그아웃은 그 회원의 refresh 토큰 전체를 무효화(다른 기기 포함) |
| 숙소의 예약 가능 객실 유형 조회 | 해결 (RO3 PASS) | #20 머지(2026-11-29, PR #37) | 기준선 회귀 0건 |
| 객실 생성 배치 | 해결 (BA2 PASS) | #21 머지(2026-11-29, PR #40) | 기준선 회귀 0건. 실행 방식(주기 실행)은 U6에서 바꿈 |
| 앱과 DB의 시각 기준 차이 (앱 KST, MySQL `NOW()` UTC) | 결정됨 | decisions ADR-015: 저장 UTC, 업무 날짜·기간 KST. U1에서 세션 UTC 설정, 각 Unit에 적용 | 2026-11-28 사람 결정 |
| Redis 설정 무시 (`.env` 대신 `localhost:6379` 고정) | 해결 (RD1 PASS) | #14, [PR #32](https://github.com/onerty/room-reservation/pull/32) 머지(2026-11-29) | 기준선 회귀 0건. U3가 RS256 키 주입 방식을 정할 때 같은 `spring.*` 설정 방식을 참고 |

## 6. 특성 테스트 기대값으로 쓸 현재 동작

U4·U5·U6은 변경 전에 아래 현재 동작을 테스트로 고정한 뒤 고칩니다(NFR8). 고친 뒤에는 바뀐 동작의 테스트로 교체합니다.

- U5: 취소 응답은 성공이지만 결제·예약·객실·재고가 바뀌지 않고, 재취소도 성공(PY2). 실패 결제 뒤 재결제가 500으로 실패하고, 예약은 RESERVED로 남음(PY3). 인증 없이 결제·취소됨(PY4).
- U4: 동시 예약 시 객실 수보다 많은 예약이 생기고 재고 차감이 유실됨(RS2·RS3).
- U6: 만료 배치는 한 번 실행하면 대상 예약을 CANCELED로 바꾸고 재고를 복구함(BA1).

## 7. 재검증 방법

각 구현 단위가 끝나면 같은 키트를 다시 실행하고, 다음을 확인합니다.

1. 그 단위가 고치기로 한 항목이 PASS로 바뀌었는지 (예: U5 완료 후 PY2·PY3·PY4·FL1)
2. 이전에 PASS였던 항목이 FAIL로 바뀌지 않았는지 (회귀)
3. 범위 밖 FAIL 항목은 그대로인지 (의도하지 않은 변경 확인)

단위별로 기대하는 변화:

| 단위 | PASS로 바뀌어야 하는 항목 |
|---|---|
| U3 (#4) | PY4 (결제·취소 요청자 확인, U5와 함께) |
| U4 (#5) | RS2, RS3 |
| U5 (#8) | PY2, PY3, PY4, FL1 |
| U6 (#9) | BA1 유지, 주기 실행 확인 항목 추가 |

인증 방식이 바뀌면(U3·U5) 결제·취소 시나리오에 토큰을 넣도록 키트도 함께 고쳐야 합니다. 이 변경은 해당 단위의 PR에 포함합니다.
