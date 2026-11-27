# 컴포넌트 인벤토리

각 컴포넌트의 정산 관련도는 **높음 / 중간 / 낮음**으로 표시했다. 컴포넌트 이름(`###` 제목)은 `reverse-engineering-timestamp.md`의 Scope of Analysis 블록과 동일하다.

## 공유 모듈 (yeogi-common)

### common-domain
- **위치**: `yeogi-common/src/main/java/com/onerty/yeogi/common/room/`, `room/enums/`, `user/`, `term/`, `util/BaseEntity.java`
- **책임**: 전 앱이 공유하는 JPA 엔티티와 상태 enum
- **정산 관련도**: 높음
- **의존**: Spring Data JPA, Lombok
- **정산 관점 세부**:
  | 엔티티 | 정산 관련 필드 | 관찰 |
  |---|---|---|
  | `Reservation` | `totalPrice:int`, `status`, `checkIn/checkOut:LocalDate`, `guestCount`, `roomType`, `user`, `payment`, `version(@Version)`, `createdAt/updatedAt` | 가격 스냅샷 보유. 호스트/숙소 ID 직접 보유 안 함. 상태 이력 없음 |
  | `Payment` | `amount:int`, `status`, `paidAt`, `reservation(@OneToOne)` | `BaseEntity` 미상속. 결제수단·PG 거래ID·통화 없음 |
  | `PaymentCancel` | `canceledAt`, `reason`, `refundAmount:int`, `payment(@ManyToOne)` | 정의만 있고 생성 코드 없음. 리포지토리도 없음 |
  | `RoomType` | `pricePerNight:int`, `capacity`, `accommodation` | 가격 변경 이력 없음 |
  | `Accommodation` | `host(@ManyToOne)`, `name`, `location` | `@Setter`로 host 변경 가능, 변경 이력 없음 |
  | `Host` | `id(host_id, 수동)`, `businessName`, `businessContact` | 지급계좌·사업자번호·수수료율 없음. `User`와 무관 |
  | `Room` | `id(UUID)`, `date`, `status`, `reservation` | 취소/만료 시 `reservation`을 `null`로 해제 → 과거 예약이 어떤 Room을 썼는지 사라짐 |
  | `RoomTypeStock` | `(roomTypeId, date)`, `stock:int` | 음수 방지 없음 |
  | enum | `ReservationStatus{PENDING,RESERVED,CANCELED}`, `PaymentStatus{PENDING,COMPLETED,FAILED,CANCELED}`, `RoomStatus{AVAILABLE,RESERVED}` | 숙박 완료·환불 유형 없음 |

### common-exception-response
- **위치**: `yeogi-common/.../exception/`, `util/BaseResponse.java`, `util/MessageResponse.java`, `util/Checkable.java`, `util/validation/ValidationPatterns.java`
- **책임**: `ErrorType` 카탈로그, `YeogiException`, 전역 예외 처리, 응답 포맷, 입력 검증 인터페이스
- **정산 관련도**: 중간 (신규 정산 오류코드 추가 시 접점; 단 Python 서비스는 공유 불가)
- **의존**: Spring Web
- **비고**: 오류코드 `r0001`~`r0003` 중복

### common-aop
- **위치**: `yeogi-common/.../aop/`
- **책임**: `@Timed` 메서드 실행시간 로깅(`TimeLoggingAspect`), 샘플 코드
- **정산 관련도**: 낮음
- **의존**: Spring AOP

## 고객 앱 (yeogi-customer)

### customer-reservation
- **위치**: `yeogi-customer/.../reservation/`
- **책임**: 예약 생성(`POST /api/reservation`): 날짜별 가용 Room 선점, 재고 차감, 총액 계산, `PENDING` 예약 저장
- **정산 관련도**: 높음 (정산 원천 금액 `totalPrice` 생성)
- **의존**: common-domain, customer-distributed-lock, customer-room-search의 리포지토리(`RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`), `customer/user/UserRepository`
- **구현 상태**: 동작 경로 구현됨. `@Transactional` 없음, 입력 검증 없음, 테스트 없음

### customer-payment
- **위치**: `yeogi-customer/.../payment/`
- **책임**: 결제(`POST /api/payment`)와 결제취소(`DELETE /api/payment`)
- **정산 관련도**: 높음 (결제 금액·시각·취소 상태의 유일한 생성자)
- **의존**: common-domain, `reservation/ReservationRepository`, `room/RoomTypeStockRepository`
- **구현 상태**: 부분 구현. PG 연동 없음, `pay()` 비원자적, `cancelPayment()` 영속 미보장 및 `PaymentCancel` 미기록, 테스트 없음

### customer-room-search
- **위치**: `yeogi-customer/.../room/`, `config/QuerydslConfig.java`
- **책임**: 숙소 검색(페이지/커서), 숙소별 가용 객실타입 조회
- **정산 관련도**: 낮음
- **의존**: QueryDSL(`JPAQueryFactory`), common-domain

### customer-distributed-lock
- **위치**: `yeogi-customer/.../utils/DistributedLockExecutor.java`, `config/RedissonConfig.java`
- **책임**: Redisson `RLock` 기반 `executeWithLock(key, wait, lease, action)`
- **정산 관련도**: 중간 (동시성 처리 방식의 참고 지점)
- **의존**: Redisson, Redis(`redis://localhost:6379` 하드코딩)

### customer-auth-security
- **위치**: `yeogi-customer/.../auth/`, `security/`
- **책임**: 로그인/토큰 갱신/로그아웃(JWT, Redis 블랙리스트), Spring Security 필터 체인
- **정산 관련도**: 낮음 (단, 현재 사용자 식별이 API에 적용되지 않는다는 사실은 결제·취소 신뢰성에 영향)
- **의존**: Spring Security, jjwt 0.9.1, Spring Data Redis

### customer-user-term
- **위치**: `yeogi-customer/.../user/`, `term/`
- **책임**: 회원가입(약관 동의 저장), 닉네임 추천, 휴대폰 인증코드, 최신 약관 조회
- **정산 관련도**: 낮음
- **의존**: common-domain(`User`, `Term`), Spring Data Redis

## 호스트 앱 (yeogi-host)

### host-accommodation
- **위치**: `yeogi-host/.../room/`, `user/HostRepository.java`
- **책임**: 숙소·객실타입·실객실 등록, 오늘~다음 달 말 날짜별 Room/재고 생성
- **정산 관련도**: 중간 (호스트-숙소-객실타입 연결을 만드는 유일한 지점)
- **의존**: common-domain
- **구현 상태**: 등록만 구현. 호스트 생성·인증·조회, 숙소 수정 없음. `@Transactional` 없음(중간 실패 시 일부만 저장)

## 관리자 앱 (yeogi-admin)

### admin-term
- **위치**: `yeogi-admin/.../term/`
- **책임**: 약관 등록, 새 버전 생성
- **정산 관련도**: 낮음
- **의존**: common-domain(`Term`)
- **구현 상태**: 구현됨. 단위 테스트 3건(`TermServiceTest`)

## 배치 앱 (yeogi-batch)

### batch-reservation-expire
- **위치**: `yeogi-batch/.../reservation/`
- **책임**: `updatedAt` 기준 15분 경과 `PENDING` 예약을 `CANCELED`로, 재고 +1, Room 해제
- **정산 관련도**: 높음 (만료 취소와 고객 취소가 같은 상태값으로 합쳐짐)
- **의존**: Spring Batch, common-domain, `room/repository/RoomTypeStockRepository`
- **구현 상태**: 구현됨. 기동 시 1회 실행, 스케줄 없음, Writer 예외 삼킴, 테스트 없음

### batch-room-generation
- **위치**: `yeogi-batch/.../room/`
- **책임**: 다음 달 날짜별 Room 생성(`roomInsertStep`), 다음 달 재고 생성(`stockUpdateStep`, 기존 재고는 건너뜀)
- **정산 관련도**: 낮음
- **의존**: Spring Batch, common-domain
- **구현 상태**: 결함 의심(같은 Stream에 `findFirst()` 반복 호출), 테스트 없음

## 인프라·설정

| 항목 | 위치 | 비고 |
|---|---|---|
| MySQL | `compose.yaml`, 각 `application.yaml` (`DB_URL` 등 환경변수) | 단일 공유 스키마, `ddl-auto: update` |
| Redis | `compose.yaml`, `RedissonConfig` | customer만 사용 |
| CI | `.github/workflows/main.yml` | 빌드 + `./gradlew test` |
| 정적 분석 | `.github/workflows/sonarcloud-analyze.yml` | `continue-on-error: true` |
