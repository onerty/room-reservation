# 개발자 코드 스캔 (Reverse Engineering)

- 대상 저장소: 프로젝트 루트(미등록 단일 저장소, `room-reservation-fork`)
- 스캔 범위: 전체 저장소(Full scan, snapshot paths `./`), 깊이 Standard
- 기준 커밋: `c4eed6a5705aa4492f3bc385736e539bbc4810df`
- 인텐트 초점: 숙소 운영자(호스트) 정산 기능 추가를 위한 예약·결제·취소·환불·배치 만료·호스트 연결 관계 분석
- 실행 여부: 프로젝트의 빌드·테스트·프로그램은 실행하지 않았고 코드만 읽었다.

## Developer Code Scan Results

### Scan Coverage
- **Analyzed deeply**:
  - `./` (저장소 전체의 사람이 작성한 파일; 아래는 그 세부)
  - `build.gradle`, `settings.gradle`, `compose.yaml`, `.env.sample`, `gradle/wrapper/gradle-wrapper.properties`
  - `.github/workflows/`
  - `yeogi-common/` (`build.gradle`, `src/main/java/com/onerty/yeogi/common/**`, `src/main/resources/application.yaml`, `src/test/**`)
  - `yeogi-customer/` (`build.gradle`, `src/main/java/com/onerty/yeogi/customer/**`, `src/main/resources/**`, `src/test/**`) - 특히 `payment/`, `reservation/`, `utils/DistributedLockExecutor.java`, `config/RedissonConfig.java`
  - `yeogi-batch/` (`build.gradle`, `src/main/java/com/onerty/yeogi/batch/**`, `src/main/resources/**`) - 특히 `reservation/ReservationExpireJobConfig.java`
  - `yeogi-host/` (`build.gradle`, `src/main/java/com/onerty/yeogi/host/**`, `src/main/resources/application.yaml`)
  - `yeogi-admin/` (`build.gradle`, `src/main/java/com/onerty/yeogi/admin/**`, `src/main/resources/application.yaml`, `src/test/**`)
- **Skimmed only**:
  - `README.md`, `HELP.md` (Spring Initializr 기본 안내문)
  - `.vscode/settings.json` (에디터 설정 1줄)
  - `gradlew`, `gradlew.bat` (Gradle Wrapper 표준 스크립트)
  - `yeogi-customer/src/main/java/com/onerty/yeogi/customer/auth/`, `user/`, `term/` (정산 무관 영역: 인증·회원·약관은 필요한 만큼만 읽음)
- **Left out**:
  - `build/` (루트 빌드 출력, `.gitignore` 대상)
  - `yeogi-admin/build/`, `yeogi-batch/build/`, `yeogi-common/build/`, `yeogi-customer/build/`, `yeogi-host/build/` (모듈 빌드 출력)
  - `.gradle/` (Gradle 캐시, `.gitignore` 대상)
  - `gradle/wrapper/gradle-wrapper.jar` (바이너리)
  - `.git/`
  - AI-DLC 설치물: `.claude/`, `aidlc/`, `aidlc.settings.json`, `aidlc.settings.local.json`, `.mcp.json`의 AI-DLC 서버, `.gitignore`의 AI-DLC 표시 구간

### Packages Found
- `yeogi` (루트) — Gradle 멀티모듈 루트 — Java 17 — 공통 플러그인/의존성 정의(`subprojects {}`)
- `yeogi-common` — 공유 라이브러리(겸 실행 가능한 Spring Boot 앱) — Java — JPA 엔티티(숙소·객실·예약·결제·결제취소·호스트·사용자·약관), 예외/응답 포맷, `@Timed` AOP
- `yeogi-customer` — Spring Boot 웹 앱(포트 8083) — Java — 고객용 API: 숙소 검색, 예약, 결제/결제취소, 회원가입, 로그인(JWT), 약관 조회
- `yeogi-host` — Spring Boot 웹 앱(포트 8084) — Java — 호스트용 API: 숙소·객실타입·실객실 등록 및 날짜별 Room/재고 생성
- `yeogi-admin` — Spring Boot 웹 앱(포트 8082) — Java — 관리자용 API: 약관 등록/버전 갱신
- `yeogi-batch` — Spring Batch 앱(포트 8085) — Java — 미결제 예약 만료 Job, 다음 달 Room/재고 생성 Job

### Build System
- **Type**: Gradle 8.12.1 (Wrapper), Spring Boot Gradle Plugin 3.4.3, `io.spring.dependency-management` 1.1.7
- **Config Files**: `build.gradle`, `settings.gradle`, `yeogi-*/build.gradle`, `gradle/wrapper/gradle-wrapper.properties`, `compose.yaml`
- **Build Dependencies**:
  - `yeogi-customer` → `yeogi-common`
  - `yeogi-host` → `yeogi-common`
  - `yeogi-admin` → `yeogi-common`
  - `yeogi-batch` → `yeogi-common`
  - 모듈 간 그 외 의존 없음. 모든 앱이 동일 MySQL 스키마(`ddl-auto: update`)를 공유한다.

### APIs Discovered
- REST — `yeogi-customer` `payment/PaymentController.java` — 2개 (`POST /api/payment`, `DELETE /api/payment`)
- REST — `yeogi-customer` `reservation/ReservationController.java` — 1개 (`POST /api/reservation`)
- REST — `yeogi-customer` `room/RoomController.java` — 3개 (`GET /api/rooms/page`, `GET /api/rooms/scroll`, `GET /api/rooms/{accommodationId}/rooms`)
- REST — `yeogi-customer` `auth/AuthController.java` — 4개 (`POST|PATCH|DELETE /api/users/v1/auth/token`, `GET /api/users/v1/auth/me`)
- REST — `yeogi-customer` `user/UserController.java` — 5개 (`POST /api/users/signup`, `GET /api/users/v1/terms/agree`, `GET /api/users/v1/nicknames-recommendation`, `GET|POST /api/users/v1/phone/certification`)
- REST — `yeogi-host` `room/RoomController.java` — 1개 (`POST /api/rooms/accommodation`)
- REST — `yeogi-admin` `term/TermController.java` — 2개 (`POST /admin/api/terms`, `PATCH /admin/api/terms`)
- Batch Job — `yeogi-batch` — 2개 (`ReservationExpireJob`, `RoomGenerationJob2`), 앱 기동 시 Runner로 1회 실행
- 메시징/이벤트 발행, 외부 PG 연동, 아웃바운드 HTTP 호출: 없음

### Frameworks & Libraries
- Spring Boot — 3.4.3 — 웹/JPA/배치/보안 기반
- Spring Web, Spring Data JPA (Hibernate, Boot 관리 버전) — 전 모듈 공통
- Spring Batch (`spring-boot-starter-batch`) — Boot 관리 버전 — `yeogi-batch`
- Spring Security (`spring-boot-starter-security`) — Boot 관리 버전 — `yeogi-customer`
- Spring Data Redis — Boot 관리 버전 — 토큰 블랙리스트, SMS 인증코드
- Redisson (`redisson-spring-boot-starter`) — 3.23.2 — 예약 시 분산락
- jjwt — 0.9.1 — JWT 발급/검증 (`javax.xml.bind:jaxb-api` 2.3.0 동반)
- QueryDSL (`querydsl-jpa:5.0.0:jakarta`) — 5.0.0 — 숙소 검색 쿼리
- Spring AOP — Boot 관리 버전 — `@Timed` 실행시간 로깅
- Lombok — Boot 관리 버전 — 전 모듈
- p6spy — 3.9.1 — SQL 로깅(batch는 P6Spy 드라이버 사용)
- MySQL Connector/J — Boot 관리 버전 — 런타임 DB 드라이버
- JUnit 5 / Mockito / spring-boot-starter-test, spring-batch-test, spring-security-test — 테스트

### Test Coverage
- **Test Directories**: `yeogi-common/src/test/`, `yeogi-customer/src/test/`, `yeogi-admin/src/test/` (`yeogi-host`, `yeogi-batch`에는 테스트 디렉터리 없음)
- **Test Frameworks**: JUnit 5 (`useJUnitPlatform()`), Mockito (`TermServiceTest`), `@SpringBootTest` contextLoads
- **Coverage Config**: absent (JaCoCo 등 미설정)
- 실질 테스트는 `yeogi-admin/.../term/TermServiceTest.java` 3건뿐. 예약·결제·결제취소·배치 만료 테스트는 0건.

### Code Quality Indicators
- **Linting**: 없음 (Checkstyle/Spotless/PMD 미설정). SonarCloud 분석 워크플로가 PR마다 실행되나 `continue-on-error: true`
- **CI/CD**: `.github/workflows/main.yml` (main/dev push·PR 빌드, `-x test` 빌드 후 `./gradlew test`, 마지막 단계가 저장소에 없는 `docker-compose.yml`을 참조), `.github/workflows/sonarcloud-analyze.yml`
- **Documentation**: `README.md`는 템플릿 제목 1줄, `HELP.md`는 Initializr 기본 문서. 코드 주석은 한국어 단문 위주, Javadoc 없음

### Technical Debt Signals
- 서비스 계층 전체에 `@Transactional` 없음 (grep 결과 `RoomQueryTestRunner`의 readOnly 1건만). `PaymentService.pay()`는 예약 저장과 결제 저장이 별도 트랜잭션, `PaymentService.cancelPayment()`는 명시적 save/트랜잭션 없이 엔티티만 변경 (`yeogi-customer/.../payment/PaymentService.java:30-109`)
- `PaymentCancel` 엔티티가 정의만 되고 어디에서도 생성/저장되지 않음 (`yeogi-common/.../room/PaymentCancel.java`)
- 금액 필드 전부 `int` (`Payment.amount`, `PaymentCancel.refundAmount`, `Reservation.totalPrice`, `RoomType.pricePerNight`), 통화 필드 없음
- `Payment` ↔ `Reservation`이 `@OneToOne`인데 금액 불일치 시 FAILED 결제 행을 같은 예약에 저장 (`PaymentService.java:38-47`)
- 예약 분산락 범위 밖에서 Room을 조회하고, 락 안의 변경은 락 해제 후 `reservationRepository.save()` 시점에 반영 (`ReservationService.java:42-94`)
- `ErrorType` 코드 중복: `r0001`~`r0003`이 RoomType/재고와 Reservation 오류에 동시 사용 (`yeogi-common/.../exception/ErrorType.java:38-45`)
- 배치 만료 Reader가 `@StepScope` 없는 싱글턴 빈으로 컨텍스트 초기화 시점에 조회, 기준이 `updatedAt` (`ReservationExpireJobConfig.java:60-76`)
- `RoomGenerationJobConfig.readNext()`가 같은 `Stream`에 `findFirst()`를 반복 호출(두 번째 호출부터 `IllegalStateException` 예상), 트랜잭션 밖 Stream 쿼리
- 하드코딩: JWT 비밀키 `TEMP_SECRET_KEY` (`JwtTokenProvider.java:13`), Redis 주소 `redis://localhost:6379` (`RedissonConfig.java:15`)
- 평문 비밀번호 비교 (`AuthService.java:32`), `/api/**` 전체 `permitAll` (`SecurityConfig.java:28`), 예약 요청의 `userId`를 바디로 받음
- `System.out.println` 디버그 출력 (`UserService.java:75,80`), SMS 인증코드를 응답 메시지에 그대로 반환 (`UserService.java:164`)
- 스키마 관리가 `ddl-auto: update`뿐이며 마이그레이션 도구 없음
- CI가 존재하지 않는 `docker-compose.yml`을 빌드 (`.github/workflows/main.yml` 마지막 단계)

## Handoff Summary
- **Intent-relevant finding**: 정산의 원천 데이터 경로는 `Reservation`(`totalPrice`, `status`, `createdAt/updatedAt`, `@Version`) → `RoomType` → `Accommodation` → `Host`, 그리고 `Payment`(`amount`, `status`, `paidAt`)로 존재한다. 그러나 (1) 결제취소 시 `PaymentCancel`(환불금액·취소시각·사유)이 기록되지 않고 (`PaymentService.java:74-109`), (2) 결제취소 흐름에 트랜잭션·save가 없어 취소 상태 영속 자체가 보장되지 않으며, (3) `pay()`는 예약 상태 변경과 결제 저장이 원자적이지 않다 (`PaymentService.java:50-64`). `Host`에는 지급 계좌·수수료율 등 정산 속성이 없고 (`yeogi-common/.../user/Host.java`), 예약은 호스트/숙소/가격을 스냅샷하지 않는다.
- **Risks / follow-up**:
  - 취소 사유 구분 불가: 사용자 결제취소와 배치 만료가 모두 `ReservationStatus.CANCELED` (`PaymentService.java:88`, `ReservationExpireJobConfig.java:83`)
  - 숙박 완료/체크아웃 상태가 없어 "정산 확정 시점"을 코드 상태로 판단할 수 없음 (`ReservationStatus.java`)
  - 결제 시각 외 결제 생성/갱신 시각 없음(`Payment`는 `BaseEntity` 미상속), FAILED 결제에도 `paidAt` 기록
  - 동시성: 결제는 `@Version` 낙관적 락, 예약은 Redisson 락이지만 락 커버리지 불완전, 배치 만료와 결제가 같은 예약을 경합하면 한쪽이 낙관적 락 예외(배치는 예외를 로그로 삼킴)
  - 예약·결제·취소·배치 테스트 0건, 스키마 마이그레이션 없음 → Python 정산이 DB를 직접 읽는다면 Hibernate 자동 생성 스키마에 의존
  - 위 사실들은 관찰 결과이며, 정산 요구사항이나 서비스 분리 방식(미정)을 이 스캔이 결정하지 않는다.
