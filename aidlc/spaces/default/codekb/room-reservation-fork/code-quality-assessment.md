# 코드 품질 평가 — room-reservation-fork (yeogi)

이 문서는 결함·기술 부채 발견 사항을 기록하는 소유 문서입니다. 다른 문서는 이곳을 참조합니다. 런타임 동작에 관한 서술은 코드와 Spring/JPA 기본 동작에 근거한 정적 분석이며, 빌드·테스트·실행으로 검증하지 않았습니다.

## 요약 평가

### 이번 의도(예약 취소 개선)와 직접 관련된 핵심

상세는 [예약·결제·취소 정합성 관련 발견](#예약결제취소-정합성-관련-발견의도-관련-핵심)에 있습니다.

- **Q1** 애플리케이션 서비스 전체에 선언적 트랜잭션(`@Transactional`)이 없고, 쓰기는 `save()`마다 따로 커밋됩니다.
- **Q2** 현재 유일한 취소 경로 `PaymentService.cancelPayment()`의 변경분이 DB에 저장되지 않을 가능성이 높습니다.
- **Q3** 취소 정책(체크인·취소 시점 판단), 환불 금액 계산, 취소 기록(`PaymentCancel`)이 없습니다.
- **Q4** 예약 생성의 분산 락이 실제 DB 쓰기를 감싸지 않고, `Room`·`RoomTypeStock`에 버전 검사가 없습니다.
- **Q5** 결제의 예약 상태 저장과 결제 저장이 별도 트랜잭션입니다.
- **Q6** 배치 만료 Job은 예외를 삼켜 부분 반영이 생길 수 있고, 고객 결제와 경합합니다.
- **Q7** 취소 후 복구 로직이 고객 앱과 배치에 두 벌로 있습니다.
- **Q8** 재고가 `Room.status`와 `RoomTypeStock.stock` 두 곳에 이중으로 표현됩니다.
- **Q9** 인증이 사실상 꺼져 있어(`/api/**` permitAll) "본인 예약만 취소" 판정에 쓸 사용자 식별이 없고, 호스트 앱에는 인증 자체가 없습니다.
- **Q10** 취소 API 오류 코드 `r0001`이 다른 오류와 겹치고, 만료 Job은 스케줄 없이 기동 때만 실행됩니다.
- 예약·결제·취소 핵심 경로에 테스트가 하나도 없어 회귀 기준선이 없습니다([테스트](#테스트)).

### 일반 품질 지표

| 항목 | 평가 | 근거 |
|------|------|------|
| 명명 명확성 | 보통(fair) | 대체로 의도가 드러나지만 `TokenRefreshResponse.refreshToken`(실제는 access token), `RESERVATION_NOT_PAYABLE`(취소 오류에 사용), record 필드 `AccommodationId`(대문자) 등 불일치 |
| 함수 크기 | 보통 | 대부분 30줄 안팎. `ReservationService.reserveRoom`(약 70줄), `RoomGenerationJobConfig` 리더가 큼 |
| 오류 처리 | 보통 | `ErrorType`/`GlobalExceptionHandler` 체계는 일관. 배치 writer의 예외 삼킴, 오류 코드 중복이 흠 |
| 테스트 존재 | 미흡(poor) | 핵심 경로(예약·결제·취소·배치·인증) 테스트 0개 |
| 중복 | 미흡 | 모듈별 저장소 재정의, 취소 후 복구 로직 2벌(고객 앱·배치), 검색 쿼리 조건 3벌 |
| 죽은 코드 | 보통 | 주석 처리된 러너, 미사용 DTO/엔티티/쿼리 메서드, `System.out.println` |

CI 설정 문제, Java 버전 불일치, JWT 키·비밀번호 처리 등 취소 개선과 무관한 지적은 [이번 의도(예약 취소 개선) 범위 밖 지적](#이번-의도예약-취소-개선-범위-밖-지적)에 모았습니다.

## 예약·결제·취소 정합성 관련 발견(의도 관련 핵심)

### Q1. 선언적 트랜잭션 부재

- 애플리케이션 서비스 전체에 `@Transactional`이 없습니다(유일한 사용처는 비활성 `RoomQueryTestRunner`).
- 쓰기는 각 `save()`/`saveAll()`의 Spring Data 기본 트랜잭션으로 따로 커밋됩니다.
- `spring.jpa.open-in-view`를 설정하지 않아 웹 앱에서는 요청 단위 영속성 컨텍스트(OSIV 기본값 true)가 유지되는 것으로 보이며, 서비스 코드의 setter 변경은 "다음 쓰기 트랜잭션 커밋" 때 함께 flush되는 구조에 우연히 기대고 있습니다.

### Q2. 결제 취소 변경분이 저장되지 않을 가능성

- 위치: `yeogi-customer/src/main/java/com/onerty/yeogi/customer/payment/PaymentService.java:74-109`
- `cancelPayment()`는 `Payment.status`, `Reservation.status`, 날짜별 `RoomTypeStock.stock`, `Room.status`/`Room.reservation`을 setter로만 바꾸고, `save()`·flush·쓰기 트랜잭션이 없습니다. 메서드 안의 DB 호출은 조회(`findById`, 읽기 전용 트랜잭션)뿐입니다.
- 정적 분석상 이 변경은 DB에 반영되지 않을 가능성이 높습니다. 실제 동작은 테스트로 기준선을 확인해야 합니다.

### Q3. 취소 정책·소유권·기록 부재

- 요청자 본인 확인 없음(인증 미적용, 본문 `reservationId`만 사용. 근거는 Q9).
- 체크인 날짜·취소 시점 기반 취소 가능 판단 없음. 이미 지난 숙박도 `RESERVED`면 취소 가능.
- `PENDING` 예약은 고객이 취소할 수 없음(`RESERVED`만 허용).
- `PaymentCancel` 엔티티(취소 시각·사유·환불액)는 정의만 있고 생성 코드 없음. 환불 금액 계산 없음.
- 취소 시각을 별도로 남기지 않음(`Reservation.updatedAt` 감사 값만 존재).

### Q4. 예약 생성의 동시성 보호가 실제 쓰기를 감싸지 않음

- 위치: `ReservationService.java:42-94`
- 빈 `Room` 선택(`findFirstByRoomTypeAndDateAndStatus`)은 락 밖에서 이뤄집니다.
- 락(`lock:room:{roomId}`, wait 3초, lease 10초) 안에서는 요청마다 따로 읽어 둔 메모리 엔티티의 상태만 확인·변경하므로, 두 요청이 같은 방을 골랐다면 둘 다 `AVAILABLE`로 보고 통과할 수 있습니다.
- 실제 DB 쓰기는 락 해제 이후 `reservationRepository.save()` 커밋 때 일어나는 것으로 보입니다.
- `RoomTypeStock`은 `@Version`도 행 잠금도 없이 `stock - 1` read-modify-write → 서로 다른 방(다른 락)을 잡은 동시 요청 사이에서 갱신 유실 가능.
- `Room`에도 `@Version`이 없어 이중 배정을 DB가 막지 못합니다.
- 다박 예약 도중 일부 날짜에서 실패하면 예외가 전파되어 `save()`가 호출되지 않으므로, 메모리 변경분은 flush되지 않고 버려지는 것으로 보입니다(정적 분석).

### Q5. 결제가 원자적이지 않음

- 위치: `PaymentService.java:30-72`
- 예약 상태 저장(52행)과 결제 저장(64행)이 별도 트랜잭션입니다. 사이에서 실패하면 `RESERVED` 예약에 결제 행이 없을 수 있습니다.
- 금액 불일치 시 `FAILED` 결제를 저장(45행)합니다. `Payment`↔`Reservation`이 `@OneToOne`이라 한 예약에 결제 행이 둘 이상 생길 수 있고, 이후 `reservation.getPayment()` 로딩에서 오류가 날 수 있습니다.
- 낙관적 락 충돌은 `ObjectOptimisticLockingFailureException`만 잡아 `CONCURRENT_RESERVATION_CONFLICT`로 변환합니다.

### Q6. 배치 만료 Job의 부분 반영과 경합

- 위치: `yeogi-batch/src/main/java/com/onerty/yeogi/batch/reservation/ReservationExpireJobConfig.java:60-123`
- 리더가 빈 생성 시점(애플리케이션 기동 시)에 대상 목록을 한 번에 적재하므로, Job 실행 시점과 조회 시점이 다르고 기준 시각도 기동 시각입니다.
- 만료 기준은 `createdAt`이 아니라 `updatedAt < now - 15분`입니다.
- writer는 `catch (Exception)` 후 로그만 남깁니다. 날짜 루프 도중 `STOCK_NOT_FOUND`가 나거나 `reservationRepository.save()`(분리 엔티티 병합)에서 버전 충돌이 나면, 이미 증가시킨 재고는 청크 커밋에 포함되고 예약은 `PENDING`(또는 동시에 결제된 `RESERVED`)으로 남을 수 있습니다.
- 고객 결제와 동시에 실행될 때 `Room`/재고 쪽에는 버전 검사가 없습니다.
- 결제 행(`FAILED` 등)은 정리하지 않습니다.

### Q7. 취소 후 복구 로직의 중복

- 고객 앱 `PaymentService.cancelPayment()`와 배치 `ReservationExpireJobConfig`가 "예약 `CANCELED` → 날짜별 재고 +1 → `Room` `AVAILABLE`·연결 해제"를 각자 구현합니다. 저장 방식(미저장 vs 병합 저장)과 예외 처리 방식이 서로 다릅니다.

### Q8. 재고의 이중 표현

- `Room.status`(개별 판매 단위)와 `RoomTypeStock.stock`(집계)이 같은 사실을 나타내며 DB 제약이나 단일 갱신 지점 없이 서비스 코드가 매번 함께 맞춥니다. 검색은 `RoomTypeStock`만 봅니다.

### Q9. 취소 권한 판정에 닿는 인증·소유권 사실

"본인 예약만 취소"와 호스트 대리 취소를 판정하려면 신뢰할 수 있는 요청자 식별이 필요한데, 현재 코드에는 그 기반이 없습니다.

| 발견 | 위치 |
|------|------|
| `/api/**` 전부 `permitAll`, JWT 필터는 `/api/users*`에서만 해석하고 실패해도 통과 | `customer/security/SecurityConfig.java:28`, `JwtAuthenticationFilter.java:28-52` |
| 예약 API가 본문의 `userId`를 신뢰(예약 소유자 값이 요청 본문에서 정해짐) | `CreateReservationRequest` |
| host·admin 앱 인증 없음 | `yeogi-host`, `yeogi-admin` 빌드 파일 |

### Q10. 취소 경로에 닿는 기타 부채

| 항목 | 위치 |
|------|------|
| `ErrorType` 코드 중복: `r0001`(ROOM_TYPE_NOT_FOUND/RESERVATION_NOT_FOUND), `r0002`(ROOM_STOCK_NOT_FOUND/RESERVATION_ALREADY_PAID), `r0003`(ROOM_STOCK_EMPTY/RESERVATION_AMOUNT_MISMATCH). 현재 취소 API의 `RESERVATION_NOT_FOUND`(r0001)가 여기에 해당 | `common/exception/ErrorType.java:38-44` |
| 배치 두 Job이 기동 시마다 모두 실행, 스케줄 없음(미결제 만료 시점이 배치 기동 시점에 묶임) | `ReservationExpireJobRunner`, `RoomGenerationJobRunner` |

## 테스트

| 모듈 | 테스트 | 성격 |
|------|--------|------|
| `yeogi-common` | `YeogiCommonApplicationTests.contextLoads` | `@SpringBootTest`, 실제 MySQL 필요 |
| `yeogi-customer` | `YeogiCustomerApplicationTests.contextLoads` | `@SpringBootTest`, MySQL + Redis 필요(Redisson 빈이 기동 시 연결) |
| `yeogi-admin` | `YeogiAdminApplicationTests.contextLoads`, `TermServiceTest`(3개) | Mockito 단위 테스트. `updateTermContent_OptimisticLocking`은 실행기 스레드 안에서 단언하므로 단언 실패가 테스트 실패로 전파되지 않음 |
| `yeogi-host` | 없음(`src/test` 없음) | — |
| `yeogi-batch` | 없음(`src/test` 없음) | `spring-batch-test` 의존만 있음 |

- 커버리지 도구(JaCoCo 등) 설정 없음. 커버리지 수치 측정 불가.
- 테스트 프로필·Testcontainers·임베디드 DB 설정 없음. 테스트가 외부 DB/Redis에 의존.
- 기존 예약·결제 흐름에 대한 회귀 기준선이 될 테스트가 없음.

## 린트·정적 분석

- 린터/포매터 설정 없음(Checkstyle, Spotless, PMD, `.editorconfig` 모두 없음).
- SonarCloud·CI 워크플로·배포 파이프라인 관련 지적은 [범위 밖 지적의 CI·빌드 환경](#ci빌드-환경)으로 옮겼습니다.

## 문서화

- `README.md`: 템플릿 제목 한 줄. 실행 방법·모듈 설명 없음.
- `HELP.md`: Spring Initializr 기본문(이미지 태그 안내가 `latest` 기준으로 실제 `compose.yaml`과 다름).
- API 문서 도구 없음. 코드 주석은 짧은 한국어 설명 위주이며 Javadoc 없음.
- `.github/pull_request_template.md`가 있어 PR에 이슈·변경·기술 결정·검증을 적도록 안내.
- `docs/reservation-cancellation-spec.md`: 이번 취소 개선의 요구 원문.

## 이번 의도(예약 취소 개선) 범위 밖 지적

아래 항목은 저장소를 전체 스캔하면서 발견해 참고용으로 기록한 것이며, 예약 취소 개선 작업의 범위에 포함되지 않습니다.

### CI·빌드 환경

- SonarCloud: PR마다 실행되지만 `continue-on-error: true`라 품질 게이트가 병합을 막지 않음. `CACHED_DEPENDENCIES_PATHS: '**/node_modules'`는 이 Java 프로젝트와 무관한 템플릿 잔재.
- CI(`.github/workflows/main.yml`):
  - 앱 모듈별 `build -x test` 후 `./gradlew test` 실행.
  - 서비스 컨테이너는 MySQL 8.0뿐이고 Redis가 없어 `yeogi-customer` `contextLoads`가 실패할 가능성이 높음.
  - 마지막 단계 `docker-compose -f docker-compose.yml build`는 저장소에 없는 파일(`compose.yaml`만 존재)을 참조.
  - `P6SPY_DB_URL`을 설정하지 않아 배치 모듈 컨텍스트가 필요한 경우 실패 가능.
- 배포(CD) 파이프라인 없음.
- Java 21 API `List.removeFirst()` 사용, Gradle toolchain은 17 → 서로 맞지 않으므로 실제 빌드 JDK 확인 필요(`RoomGenerationJobConfig.java:58,113,162`).

### 보안

| 발견 | 위치 |
|------|------|
| JWT 서명 키 하드코딩 `"TEMP_SECRET_KEY"` | `customer/auth/JwtTokenProvider.java:13` |
| 비밀번호 평문 저장·비교(`PasswordEncoder` 없음) | `AuthService.java:32`, `UserMapper.from` |
| 로그인 응답에 `User` 엔티티(비밀번호 포함) 노출 | `auth/dto/LoginResponse.java` |
| SMS 인증 코드를 API 응답에 포함, `Math.random()` 사용 | `UserService.sendCertification` |
| 로그아웃 블랙리스트(access token 키)를 필터가 확인하지 않음. 갱신은 refresh token 키를 확인하므로 로그아웃이 갱신을 막지 못함 | `AuthService.logout/refreshToken`, `JwtAuthenticationFilter` |
| Redis 주소 하드코딩 | `customer/config/RedissonConfig.java:15` |
| jjwt 0.9.1(2018년 계열, 현재 0.12.x) 사용 | `yeogi-customer/build.gradle` |

취소 권한 판정에 직접 닿는 인증·소유권 사실(`/api/**` permitAll, 본문 `userId` 신뢰, host·admin 인증 없음)은 범위 안의 Q9에 있습니다.

### 기타 기술 부채

| 항목 | 위치 |
|------|------|
| `Room.id`는 `String`인데 저장소는 `JpaRepository<Room, Long>` | customer·host·batch `RoomRepository` |
| `RoomGenerationJobConfig` 리더가 `Stream.findFirst()`를 반복 호출(스트림 재사용) | `RoomGenerationJobConfig.java:87` |
| 스키마 관리가 `ddl-auto: update`뿐, 마이그레이션 없음 | 각 `application.yaml` |
| Hibernate 6에서 비권장/제거된 설정 `MySQL8Dialect`, `hibernate.id.new_generator_mappings` | 각 `application.yaml` |
| 모든 연관이 기본 EAGER, `cascade = ALL` 다수 | `common/room/*` |
| 호스트 숙소 등록이 여러 독립 트랜잭션으로 나뉘어 부분 생성 가능 | `host/room/RoomService.createAccommodation` |
| 모듈별 저장소 중복 정의 | [dependencies.md](dependencies.md) 참조 |
| `System.out.println` 디버그 출력 | `UserService.java:75,80`, `AopTimedSample.java:16`, `RoomQueryTestRunner` |
| 미사용 코드: `PaymentCancel`, `RoomInsertItem`, `ScrollResponse`, `PhoneVerificationRequest`, `ActualRoomProjection`(빈 인터페이스), `findByStatusAndUpdatedAtBefore`, `ROOM_STOCK_EMPTY` | 각 파일 |
| main 소스에 실험용 러너 | `batch/room/test/RoomQueryTestRunner.java` |
| `GET /api/users/v1/auth/me`는 인증이 없으면 `userDetails`가 null이라 NPE → 500 | `AuthController.java:42-45` |
| TODO/FIXME/HACK 주석 | 0건 |

`ErrorType` 코드 중복과 배치 Job 실행 방식은 취소 경로에 닿으므로 범위 안의 Q10에 있습니다.
