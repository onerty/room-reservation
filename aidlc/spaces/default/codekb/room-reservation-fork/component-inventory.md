# 컴포넌트 목록 — room-reservation-fork (yeogi)

컴포넌트 단위는 Gradle 모듈입니다. 아래 다섯 개 제목은 `reverse-engineering-timestamp.md`의 `analyzed.components`와 글자 그대로 일치해야 합니다. 각 모듈 안의 하위 구성요소는 표로 정리했습니다.

## yeogi-common

- **유형**: 공유 라이브러리(부트 애플리케이션 클래스 포함, 포트 8081 설정이 있으나 독립 실행 용도는 확인되지 않음)
- **책임**: 모든 앱이 쓰는 JPA 엔티티·enum, 오류 체계, 응답 래퍼, 감사 기반 클래스, 실행 시간 로깅 AOP
- **의존**: Spring Data JPA, Spring Web, Spring AOP, QueryDSL APT(Q타입 생성), Lombok
- **피의존**: `yeogi-customer`, `yeogi-host`, `yeogi-admin`, `yeogi-batch`

| 하위 구성요소 | 종류 | 책임 |
|---------------|------|------|
| `Reservation` | 엔티티 | 예약. `@Version`(낙관적 락), `rooms`(OneToMany, cascade ALL), `payment`(OneToOne mappedBy, cascade ALL), `BaseEntity` 상속 |
| `Payment` | 엔티티 | 결제. `reservation`(OneToOne, `reservation_id`), 상태·금액·결제 시각. `@Version` 없음 |
| `PaymentCancel` | 엔티티 | 결제 취소 기록(취소 시각·사유·환불액, `payment` ManyToOne). 사용처 없음 |
| `Room` | 엔티티 | 날짜별 판매 단위. String UUID id, 상태, `roomType`, `reservation`, `date`. `@Version` 없음 |
| `RoomTypeStock` / `RoomTypeDateId` | 엔티티 / 복합키 | 객실 유형·날짜별 재고 수. `@Version` 없음 |
| `RoomType`, `Accommodation`, `ActualRoom` | 엔티티 | 객실 유형, 숙소, 실제 객실 |
| `User`, `Host` | 엔티티 | 고객(`users`), 호스트(`host`) |
| `Term`, `TermTitle` | 엔티티, enum | 약관(버전, `@Version jpaVersion`) |
| `ReservationStatus`, `PaymentStatus`, `RoomStatus` | enum | `PENDING/RESERVED/CANCELED`, `PENDING/COMPLETED/FAILED/CANCELED`, `AVAILABLE/RESERVED` |
| `ErrorType`, `YeogiException`, `GlobalExceptionHandler` | 예외 처리 | 오류 코드·HTTP 상태 매핑, `@RestControllerAdvice` |
| `BaseResponse`, `MessageResponse`, `Checkable`, `ValidationPatterns` | 유틸 | 응답 형식, 수동 검증 인터페이스, 정규식 |
| `BaseEntity` | 매핑 상위 클래스 | `createdAt`, `updatedAt`(JPA Auditing) |
| `Timed`, `TimeLoggingAspect`, `AopTimedSample`, `AopTimedSampleRunner` | AOP | 실행 시간 로그. 샘플 러너는 비활성 |

## yeogi-customer

- **유형**: Spring Boot 웹 애플리케이션(포트 8083)
- **책임**: 고객 대상 인증·회원가입, 검색, 예약, 결제, 결제 취소
- **의존**: `yeogi-common`, MySQL, Redis(Redisson, `StringRedisTemplate`), Spring Security, QueryDSL, jjwt

| 하위 구성요소 | 종류 | 책임 | 주요 협력자 |
|---------------|------|------|-------------|
| `ReservationController` / `ReservationService` | Controller / Service | 예약 생성(빈 `Room` 선택 → 락 → `RESERVED`, 재고 −1 → `PENDING` 예약 저장) | `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `UserRepository`, `ReservationRepository`, `DistributedLockExecutor` |
| `PaymentController` / `PaymentService` | Controller / Service | 결제(`pay`), 결제 취소(`cancelPayment`: 상태 변경·재고 +1·`Room` 해제) | `PaymentRepository`, `ReservationRepository`, `RoomTypeStockRepository` |
| `DistributedLockExecutor` | Utility | Redisson `RLock.tryLock(wait, lease)` 래퍼. 실패 시 `LOCK_ACQUISITION_FAILED`/`LOCK_INTERRUPTED` | `RedissonClient` |
| `RoomController` / `RoomService` | Controller / Service | QueryDSL 숙소 페이지·커서 검색, 숙소 내 객실 유형 검색 | `JPAQueryFactory` |
| `AuthController` / `AuthService` / `JwtTokenProvider` / `JwtUtil` | 인증 | 로그인, 토큰 갱신, 로그아웃(블랙리스트) | `UserRepository`, `StringRedisTemplate` |
| `SecurityConfig` / `JwtAuthenticationFilter` / `CustomerUserDetails(Service)` | 보안 | stateless 필터 체인, `/api/users*` 토큰 해석 | `JwtTokenProvider`, `UserRepository` |
| `UserController` / `UserService` / `UserMapper` | 회원 | 가입, 약관 조회, 닉네임 추천, SMS 인증 | `UserRepository`, `AgreementRepository`, `TermRepository`, `NicknameRepository`, `StringRedisTemplate` |
| `Agreement`, `AgreementId`, `Nickname`, `NicknameType` | 엔티티 | 약관 동의, 닉네임 단어 사전 | — |
| `QuerydslConfig`, `RedissonConfig` | 설정 | `JPAQueryFactory`, `RedissonClient`(주소 하드코딩) | — |
| 저장소 9종 | Repository | `Payment`, `Reservation`, `Room`, `RoomType`, `RoomTypeStock`, `Agreement`, `Term`, `Nickname`, `User` | — |

## yeogi-host

- **유형**: Spring Boot 웹 애플리케이션(포트 8084)
- **책임**: 숙소·객실 유형·실제 객실 등록, 등록 시 오늘~다음 달 말일의 `Room`·`RoomTypeStock` 생성
- **의존**: `yeogi-common`, MySQL

| 하위 구성요소 | 종류 | 책임 |
|---------------|------|------|
| `host.room.RoomController` / `host.room.RoomService` | Controller / Service | `createAccommodation`, `generateRooms`, `updateStock` |
| 저장소 6종 | Repository | `Accommodation`, `ActualRoom`(객실 유형별 수 집계 쿼리), `Room`, `RoomType`, `RoomTypeStock`, `Host` |
| `RoomTypeCountProjection` | Projection | 객실 유형별 실제 객실 수 |

예약 조회·취소, 호스트 인증 구성요소는 없습니다.

## yeogi-admin

- **유형**: Spring Boot 웹 애플리케이션(포트 8082)
- **책임**: 약관 등록과 버전 갱신
- **의존**: `yeogi-common`, MySQL

| 하위 구성요소 | 종류 | 책임 |
|---------------|------|------|
| `TermController` / `TermService` | Controller / Service | 등록(version 1), 갱신(최신 버전 +1 새 행) |
| `admin.term.TermRepository` | Repository | `existsByTitle`, `findTopByTitleOrderByVersionDesc` |
| `RegisterTermRequest`, `UpdateTermRequest` | DTO | `Checkable.check()`로 필수값·`TermTitle` 검증 |

## yeogi-batch

- **유형**: Spring Batch 애플리케이션(포트 8085), 기동 시 Job 실행 후 종료하지 않는 웹 앱 형태(web 스타터 포함)
- **책임**: 미결제 예약 만료, 다음 달 판매 단위·재고 생성
- **의존**: `yeogi-common`, MySQL(p6spy 드라이버 경유), Spring Batch 메타 테이블(자동 생성 꺼짐)

| 하위 구성요소 | 종류 | 책임 |
|---------------|------|------|
| `ReservationExpireJobConfig` / `ReservationExpireJobRunner` | Job / Runner | `PENDING` 15분 경과 예약 취소, `Room` 해제, 재고 +1 |
| `batch.reservation.ReservationRepository` | Repository | `findExpiredWithRooms`(rooms fetch join), 미사용 `findByStatusAndUpdatedAtBefore` |
| `RoomGenerationJobConfig` / `RoomGenerationJobRunner` | Job / Runner | 다음 달 `Room` 삽입 → `RoomTypeStock` 생성(멱등 검사) |
| 저장소 4종 + projection | Repository | `ActualRoom`, `Room`, `RoomType`, `RoomTypeStock` |
| `RoomQueryTestRunner` | 실험 러너 | main 소스에 있는 스트림 조회 실험, 비활성 |
| `RoomInsertItem` | DTO | 미사용 |

## 인프라 구성요소(코드 밖)

| 구성요소 | 정의 위치 | 사용 모듈 |
|----------|-----------|-----------|
| MySQL 8.4 | `compose.yaml`(CI는 8.0) | 전 모듈 |
| Redis 7.4 | `compose.yaml` | `yeogi-customer` |
| SonarCloud | `.github/workflows/sonarcloud-analyze.yml` | 저장소 전체 |
