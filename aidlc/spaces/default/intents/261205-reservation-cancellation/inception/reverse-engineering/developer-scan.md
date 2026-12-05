# 개발자 코드 스캔 결과 — room-reservation-fork

- 스캔 일자: 2026-12-05
- 기준 커밋(snapshot head_commit): 343b9be4a2bd4af439b2c860628676d52c28664c
- 스캔 범위: 저장소 전체(full scan, 첫 스캔, NO_STORE). 스냅숏 경로 `./`
- 방식: 코드 읽기만 수행. 프로젝트의 빌드·테스트·프로그램은 실행하지 않음. 아래 런타임 동작에 대한 서술은 모두 코드와 Spring/JPA 기본 동작에 근거한 정적 분석 결과이며, 실행으로 검증되지 않았음.

## Developer Code Scan Results

### Scan Coverage
- **Analyzed deeply**:
  - `build.gradle`
  - `settings.gradle`
  - `compose.yaml`
  - `.env.sample`
  - `gradle/wrapper/gradle-wrapper.properties`
  - `.github/workflows/`
  - `.github/pull_request_template.md`
  - `docs/reservation-cancellation-spec.md`
  - `yeogi-common/` (build.gradle, src/main, src/test 전체)
  - `yeogi-customer/` (build.gradle, src/main, src/test 전체)
  - `yeogi-batch/` (build.gradle, src/main 전체)
  - `yeogi-host/` (build.gradle, src/main 전체)
  - `yeogi-admin/` (build.gradle, src/main, src/test 전체)
- **Skimmed only**:
  - `README.md` (한 줄짜리 템플릿 제목)
  - `HELP.md` (Spring Initializr 기본 안내문)
  - `.vscode/settings.json` (Java null 분석 설정 1개)
  - `gradlew`, `gradlew.bat` (Gradle 래퍼 스크립트, 생성물)
- **Left out**:
  - `build/` (루트 빌드 출력, `build/worktrees/` 포함 — .gitignore 대상)
  - `yeogi-admin/bin/`, `yeogi-batch/bin/`, `yeogi-common/bin/`, `yeogi-customer/bin/`, `yeogi-host/bin/` (IDE 컴파일 출력·generated-sources — .gitignore 대상)
  - `yeogi-admin/build/`, `yeogi-batch/build/`, `yeogi-common/build/`, `yeogi-customer/build/`, `yeogi-host/build/` (Gradle 빌드 출력)
  - `.gradle/` (Gradle 캐시)
  - `gradle/wrapper/gradle-wrapper.jar` (바이너리)
  - `.env` (.gitignore 대상, 비밀값 파일 — 열지 않음)
  - AI-DLC 설치물: `.claude/`, `aidlc/`, `aidlc.settings.json`, `.gitignore`의 AI-DLC 표시 구간

### Packages Found
- `yeogi-common` — 공유 라이브러리(부트 애플리케이션 클래스도 보유) — Java 17 — JPA 엔티티(`room`, `user`, `term`), 공통 예외(`ErrorType`, `YeogiException`, `GlobalExceptionHandler`), 응답 래퍼(`BaseResponse`), 감사 기반 클래스(`BaseEntity`), 실행 시간 로깅 AOP(`@Timed`)
- `yeogi-customer` — Spring Boot 웹 애플리케이션(포트 8083) — Java 17 — 고객용 API: 인증(JWT), 회원가입·약관·닉네임·SMS 인증, 숙소/객실 검색(QueryDSL), 예약 생성, 결제·결제 취소, Redisson 분산 락
- `yeogi-host` — Spring Boot 웹 애플리케이션(포트 8084) — Java 17 — 호스트용 숙소 등록 API, 등록 시 날짜별 `Room` 및 `RoomTypeStock` 생성
- `yeogi-admin` — Spring Boot 웹 애플리케이션(포트 8082) — Java 17 — 관리자용 약관 등록·버전 갱신 API
- `yeogi-batch` — Spring Batch 애플리케이션(포트 8085) — Java 17 — 미결제(PENDING) 예약 만료 Job, 다음 달 `Room`/`RoomTypeStock` 생성 Job
- 루트 프로젝트 `yeogi` — Gradle 멀티모듈 루트(소스 없음)

### Build System
- **Type**: Gradle 8.12.1 멀티모듈(Groovy DSL), Spring Boot Gradle 플러그인 3.4.3, `io.spring.dependency-management` 1.1.7, Java toolchain 17
- **Config Files**: `build.gradle`, `settings.gradle`, `yeogi-*/build.gradle`, `gradle/wrapper/gradle-wrapper.properties`, `yeogi-*/src/main/resources/application.yaml`, `yeogi-customer/src/main/resources/spy.properties`, `yeogi-batch/src/main/resources/spy.properties`, `compose.yaml`, `.env.sample`
- **Build Dependencies**: `yeogi-customer` → `yeogi-common`; `yeogi-host` → `yeogi-common`; `yeogi-admin` → `yeogi-common`; `yeogi-batch` → `yeogi-common`. 모듈 간 다른 의존 없음. 루트 `subprojects {}` 블록이 모든 하위 모듈에 web, data-jpa, lombok, p6spy, mysql-connector-j, docker-compose(developmentOnly), starter-test를 일괄 적용(따라서 `yeogi-common`·`yeogi-batch`도 web 스타터를 가짐)

### APIs Discovered
- REST(고객) — `yeogi-customer` — 15개 엔드포인트
  - `POST /api/users/v1/auth/token`, `PATCH /api/users/v1/auth/token`, `DELETE /api/users/v1/auth/token`, `GET /api/users/v1/auth/me` (`AuthController`)
  - `POST /api/users/signup`, `GET /api/users/v1/terms/agree`, `GET /api/users/v1/nicknames-recommendation`, `GET /api/users/v1/phone/certification`, `POST /api/users/v1/phone/certification` (`UserController`)
  - `GET /api/rooms/page`, `GET /api/rooms/scroll`, `GET /api/rooms/{accommodationId}/rooms` (`customer.room.RoomController`)
  - `POST /api/reservation` (`ReservationController`)
  - `POST /api/payment`, `DELETE /api/payment` (요청 본문 `{reservationId}`, `PaymentController`) — 현재 유일한 "취소" 진입점
- REST(호스트) — `yeogi-host` — 1개: `POST /api/rooms/accommodation`
- REST(관리자) — `yeogi-admin` — 2개: `POST /admin/api/terms`, `PATCH /admin/api/terms`
- 배치 Job — `yeogi-batch` — 2개: `ReservationExpireJob`(`ReservationExpireJobRunner`, CommandLineRunner), `RoomGenerationJob2`(`RoomGenerationJobRunner`, ApplicationRunner). 둘 다 애플리케이션 기동 시 실행되며 `spring.batch.job.enabled: false`
- 응답 규약: 성공 `BaseResponse.success{data, meta}`, 오류 `BaseResponse.error{url,statusCode,statusMessage,message,stack,meta{message,code}}`. 단 `customer.room.RoomController`는 `Page`/`List`를 그대로 반환하고 `AuthController.getMe`는 문자열을 반환(래퍼 미사용)

### Frameworks & Libraries
- Spring Boot — 3.4.3 — 애플리케이션 프레임워크(아래 Spring 계열 버전은 Boot BOM이 관리, 명시 버전 없음)
- Spring Web MVC — Boot BOM — REST 컨트롤러
- Spring Data JPA / Hibernate — Boot BOM — 영속성, `ddl-auto: update`
- Spring Security — Boot BOM — `yeogi-customer`만 사용, 상태 없는(stateless) 필터 체인
- Spring Batch — Boot BOM — `yeogi-batch`
- Spring Data Redis(`StringRedisTemplate`) — Boot BOM — 로그아웃 블랙리스트, SMS 인증 코드 저장
- Spring Boot Validation 스타터 — Boot BOM — 의존만 있고 `@Valid` 사용처 없음(수동 `Checkable.check()` 사용)
- Spring AOP — Boot BOM — `yeogi-common`의 `TimeLoggingAspect`
- Redisson(`redisson-spring-boot-starter`) — 3.23.2 — 분산 락(`DistributedLockExecutor`)
- QueryDSL JPA(jakarta) — 5.0.0 — 고객 검색 쿼리. APT는 `yeogi-common`에서 Q타입 생성
- jjwt — 0.9.1 — JWT 발급·검증(HS512)
- javax.xml.bind:jaxb-api — 2.3.0 — jjwt 0.9.x 의 런타임 요구
- p6spy — 3.9.1 — SQL 로깅(배치는 드라이버로 사용)
- Lombok — Boot BOM — 보일러플레이트 제거
- MySQL Connector/J — Boot BOM — DB 드라이버
- 인프라 이미지(compose): MySQL 8.4, Redis 7.4. CI 서비스 컨테이너는 MySQL 8.0
- 테스트: JUnit 5(Jupiter), Mockito(MockitoExtension), spring-boot-starter-test, spring-security-test, spring-batch-test

### Test Coverage
- **Test Directories**: `yeogi-common/src/test/java`, `yeogi-customer/src/test/java`, `yeogi-admin/src/test/java`. `yeogi-batch`, `yeogi-host`에는 `src/test` 자체가 없음
- **Test Frameworks**: JUnit 5, Mockito, Spring Boot Test
- **Test 목록**: `@SpringBootTest contextLoads` 3개(common, customer, admin; 실제 MySQL·Redis 필요), `TermServiceTest` 3개(Mockito 단위 테스트). 예약·결제·취소·재고·배치·인증에 대한 테스트는 0개
- **Coverage Config**: 없음(JaCoCo 등 미설정)

### Code Quality Indicators
- **Linting**: 없음(Checkstyle/Spotless/PMD/EditorConfig 미설정). SonarCloud 분석 워크플로가 PR에서 실행되나 `continue-on-error: true`
- **CI/CD**: `.github/workflows/main.yml`(main/dev push·PR 시 각 앱 모듈 `build -x test` 후 `./gradlew test`, 마지막에 존재하지 않는 `docker-compose.yml` 빌드 단계), `.github/workflows/sonarcloud-analyze.yml`. 배포(CD) 파이프라인 없음
- **Documentation**: `README.md`는 템플릿 제목 한 줄, `HELP.md`는 Initializr 기본문. API 문서(springdoc/OpenAPI) 없음. 코드 주석은 한국어 짧은 설명 위주. `docs/reservation-cancellation-spec.md`가 이번 의도의 요구 원문

### Technical Debt Signals
- **트랜잭션 경계 부재**: 애플리케이션 서비스 어디에도 `@Transactional`이 없음(유일한 사용처는 주석 처리된 `yeogi-batch/.../room/test/RoomQueryTestRunner.java:29`). 각 `save()`가 Spring Data 기본 트랜잭션으로 따로 커밋됨. `spring.jpa.open-in-view`는 설정되지 않아 Spring Boot 기본값(true)이 적용되는 것으로 보임
- **결제 취소 변경분 미저장 가능성**: `yeogi-customer/.../payment/PaymentService.java:74-109` `cancelPayment()`는 엔티티 setter로 상태(`Payment.status`, `Reservation.status`, `RoomTypeStock.stock`, `Room.status/reservation`)만 바꾸고 `save()`/flush를 호출하지 않으며 트랜잭션도 없음. 정적 분석상 이 변경은 DB에 반영되지 않을 가능성이 높음(실행 검증 필요)
- **예약 생성의 락 범위와 쓰기 시점 불일치**: `ReservationService.java:42-70` — 빈 `Room`을 락 없이 먼저 조회한 뒤 객실별 Redisson 락(`lock:room:{roomId}`, wait 3s, lease 10s) 안에서 메모리상 엔티티 상태만 확인·변경함. 실제 DB 쓰기는 락 해제 후 `reservationRepository.save()`(94행) 커밋 시점에 OSIV 영속성 컨텍스트 flush로 일어나는 구조로 보임. 같은 방을 두 요청이 동시에 고르면 각자의 메모리 엔티티는 AVAILABLE이라 이중 예약 가능성이 있음. 재고(`RoomTypeStock`)는 `@Version`·DB 락 없이 read-modify-write(66행) → 갱신 유실 가능
- **결제의 비원자적 2단계 저장**: `PaymentService.pay()` — 예약 상태 저장(52행)과 결제 저장(64행)이 별도 트랜잭션. 금액 불일치 시 `FAILED` 결제를 저장(45행)하는데 `Payment`↔`Reservation`은 `@OneToOne`이라 한 예약에 결제 행이 여러 개 생길 수 있음(이후 `reservation.getPayment()` 로딩 시 오류 가능)
- **`PaymentCancel` 엔티티 미사용**: `yeogi-common/.../room/PaymentCancel.java`(취소 시각·사유·환불액)는 어느 코드에서도 생성되지 않음. 환불 계산 로직 없음
- **취소 정책·소유권 검증 부재**: `cancelPayment()`는 요청자 확인, 체크인 날짜 기반 취소 가능 여부, PENDING 예약 취소 경로를 갖지 않음(RESERVED만 허용)
- **인증·인가 공백**: `SecurityConfig.java:28` `/api/**` 전체 permitAll. `JwtAuthenticationFilter`는 `/api/users*`에서만 토큰을 해석하고 실패해도 막지 않음. 예약·결제 API는 요청 본문의 `userId`/`reservationId`를 그대로 신뢰. host·admin 모듈은 Security 의존 자체가 없음
- **하드코딩된 비밀·주소**: `JwtTokenProvider.java:13` `SECRET_KEY = "TEMP_SECRET_KEY"`, `RedissonConfig.java:15` `redis://localhost:6379`(`.env.sample`의 `REDIS_HOST`/`REDIS_PORT` 미사용)
- **평문 비밀번호·민감정보 노출**: `AuthService.java:32` 비밀번호 평문 비교, `LoginResponse`가 `User` 엔티티(비밀번호 포함)를 그대로 반환, `UserService.sendCertification()`이 인증 코드를 응답 메시지에 포함
- **로그아웃 블랙리스트 불일치**: 로그아웃은 access token을 Redis에 저장하나 필터는 블랙리스트를 확인하지 않고, refresh는 refresh token 키를 확인함
- **배치 만료 Job의 부분 반영 위험**: `ReservationExpireJobConfig.java:99-123` writer가 예외를 `catch (Exception)`으로 삼키므로, 날짜 루프 중간 실패나 `reservationRepository.save()`(병합) 실패 시 이미 증가시킨 재고는 청크 커밋에 포함되고 예약 상태는 반영되지 않을 수 있음. reader가 빈 생성 시점(애플리케이션 기동 시)에 목록을 미리 읽고(63-64행) 만료 기준을 `updatedAt < now-15분`으로 잡음. 결제 상태는 건드리지 않음
- **동일 도메인 저장소 중복**: `RoomRepository`/`RoomTypeStockRepository`/`RoomTypeRepository`/`ActualRoomRepository`/`ReservationRepository`가 모듈마다 따로 정의됨
- **ID 타입 불일치**: `Room.id`는 `String`(UUID)인데 customer·batch·host의 `RoomRepository`는 `JpaRepository<Room, Long>`
- **에러 코드 중복**: `ErrorType`에서 `ROOM_TYPE_NOT_FOUND`/`RESERVATION_NOT_FOUND`가 `r0001`, `ROOM_STOCK_NOT_FOUND`/`RESERVATION_ALREADY_PAID`가 `r0002`, `ROOM_STOCK_EMPTY`/`RESERVATION_AMOUNT_MISMATCH`가 `r0003`을 공유
- **Java 버전 불일치 의심**: `RoomGenerationJobConfig.java:58,113,162`의 `List.removeFirst()`는 Java 21 API인데 toolchain은 17(컴파일 가능 여부 확인 필요)
- **Hibernate 6 비권장 설정**: `MySQL8Dialect`, `hibernate.id.new_generator_mappings`
- **스키마 관리**: 마이그레이션 도구 없이 전 모듈 `ddl-auto: update`. 배치는 `spring.batch.jdbc.initialize-schema: never`(메타 테이블 사전 생성 필요), 배치 datasource는 `.env.sample`에 없는 `P6SPY_DB_URL` 사용
- **CI 결함**: `main.yml` 마지막 단계가 없는 `docker-compose.yml`을 참조. `contextLoads` 테스트가 Redis를 요구하나 CI에는 Redis 서비스가 없음
- **잔재 코드**: `System.out.println`(`UserService.java:75,80`, `AopTimedSample.java:16`, `RoomQueryTestRunner`), 주석 처리된 `@Component` 러너 2개, 비어 있는 `ActualRoomProjection`, 미사용 `RoomInsertItem`·`ScrollResponse`·`PhoneVerificationRequest`·`findByStatusAndUpdatedAtBefore`
- TODO/FIXME/HACK 주석: 0건

## Handoff Summary
- **Intent-relevant finding**: 현재 고객 취소는 `DELETE /api/payment`(`yeogi-customer/src/main/java/com/onerty/yeogi/customer/payment/PaymentService.java:74-109`) 하나뿐이며, 결제 완료(RESERVED) 예약만 대상으로 결제 상태·예약 상태·날짜별 재고(+1)·`Room` 상태를 메모리에서 바꾸지만 트랜잭션과 저장 호출이 없어 반영 여부 자체가 불확실함. 같은 "취소 후 재고 복구" 로직이 `yeogi-batch/.../reservation/ReservationExpireJobConfig.java:80-123`에 중복 구현되어 있고, 예약 생성(`ReservationService.java:36-106`)의 락·재고 차감도 트랜잭션 밖에서 동작함. 소유권 검증·취소 정책·`PaymentCancel` 기록·호스트 측 예약 조회/취소 코드는 존재하지 않음.
- **Risks / follow-up**: (1) 위 런타임 동작 서술은 정적 분석이며 OSIV 기본값 의존 — 기존 동작 기준선은 테스트로 확인해야 함. (2) 예약·결제·취소·배치에 대한 기존 테스트가 0개라 회귀 기준선이 없음. (3) `Reservation`만 `@Version`을 가지며 `Room`·`RoomTypeStock`·`Payment`에는 버전/락이 없음. (4) 인증이 사실상 꺼져 있어 "본인 예약" 판정 근거(`userId`)가 클라이언트 입력임. (5) `Payment`↔`Reservation` `@OneToOne`인데 실패 결제도 행을 남김. (6) 호스트 모듈에는 인증·예약 조회 기능이 없음. (7) CI가 현재 구성대로는 실패할 가능성이 높음(존재하지 않는 compose 파일, Redis 부재).
