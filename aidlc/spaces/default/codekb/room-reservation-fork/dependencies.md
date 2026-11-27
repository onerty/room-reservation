# 의존성

라이브러리 버전 목록은 `technology-stack.md`에 한 번만 기록했다. 이 문서는 의존 관계와 그 함의를 다룬다.

## 모듈 간 의존 (Gradle)

```mermaid
flowchart LR
    CUS["yeogi-customer"] --> COM["yeogi-common"]
    HOST["yeogi-host"] --> COM
    ADM["yeogi-admin"] --> COM
    BAT["yeogi-batch"] --> COM
```

텍스트 대안: 네 앱 모듈이 모두 `implementation(project(":yeogi-common"))`만 의존한다. 앱 모듈끼리의 의존은 없다. 순환 의존 없음.

공통 의존성은 루트 `build.gradle`의 `subprojects {}`에서 일괄 적용된다: Lombok, Spring Web, Spring Data JPA, p6spy, MySQL Connector(runtime), spring-boot-docker-compose(developmentOnly), spring-boot-starter-test.

| 모듈 | 추가 의존성 |
|---|---|
| `yeogi-common` | querydsl-jpa(jakarta), querydsl-apt(annotationProcessor), spring-boot-starter-aop |
| `yeogi-customer` | spring-boot-starter-data-redis, -validation, -security, jjwt, jaxb-api, redisson-spring-boot-starter, querydsl-jpa, spring-security-test |
| `yeogi-batch` | spring-boot-starter-batch, spring-batch-test |
| `yeogi-host` | 없음 |
| `yeogi-admin` | 없음 |

참고: `yeogi-common`은 Spring Boot 플러그인이 적용된 실행 가능 모듈(bootJar)이면서 다른 모듈의 `implementation` 의존 대상이다.

## 런타임 컴포넌트 스캔 의존

네 앱 모두 `@SpringBootApplication(scanBasePackages = {"com.onerty.yeogi"})`이다. 결과:
- `yeogi-common`의 `GlobalExceptionHandler`, `TimeLoggingAspect`, `AopTimedSample`과 `@EnableJpaAuditing`이 붙은 `YeogiCommonApplication`(구성 클래스)이 모든 앱에 함께 로드된다. `BaseEntity`의 `createdAt/updatedAt` 자동 기록은 이 스캔에 의존한다(앱 클래스 자체에는 `@EnableJpaAuditing` 없음).
- 같은 이름의 리포지토리 인터페이스가 모듈마다 다른 패키지에 있어 앱별로 독립 빈으로 생성된다.

## 패키지 간 의존 (yeogi-customer 내부)

```mermaid
flowchart TD
    RES["reservation"] --> ROOM["room - Repository"]
    RES --> USER["user - UserRepository"]
    RES --> LOCK["utils - DistributedLockExecutor"]
    PAY["payment"] --> RES2["reservation - ReservationRepository"]
    PAY --> ROOM
    AUTH["auth"] --> USER
    SEC["security"] --> AUTH
    SEC --> USER
    USER --> TERM["term"]
    LOCK --> CFG["config - RedissonConfig"]
```

텍스트 대안: `reservation`은 `room`의 리포지토리, `user`의 `UserRepository`, `utils`의 분산락을 쓴다. `payment`는 `reservation`의 `ReservationRepository`와 `room`의 `RoomTypeStockRepository`를 쓴다. `auth`/`security`는 `user`에 의존하고, `user`는 `term`에 의존한다. 순환 없음.

## 외부 런타임 의존

| 대상 | 사용처 | 설정 방식 |
|---|---|---|
| MySQL | 전 앱 | 환경변수 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` (batch는 `P6SPY_DB_URL`) |
| Redis | customer (`StringRedisTemplate`, Redisson) | Redisson은 `redis://localhost:6379` 하드코딩, `StringRedisTemplate`은 Boot 기본값(localhost:6379) |
| 외부 PG / SMS / 메일 | 없음 | - |

## 데이터(테이블) 수준 의존 - 정산 관점

정산이 읽어야 할 테이블과 그 테이블에 쓰는 앱:

| 테이블(엔티티) | 쓰는 앱 | 읽는 앱 |
|---|---|---|
| `reservation` (`Reservation`) | customer(생성·결제·취소), batch(만료) | customer, batch |
| `payment` (`Payment`) | customer | customer |
| `payment_cancel` (`PaymentCancel`) | 없음 | 없음 |
| `room` (`Room`) | host, batch(생성), customer(예약·취소), batch(만료) | customer, host, batch |
| `room_type_stock` (`RoomTypeStock`) | host, batch, customer | customer, host, batch |
| `room_type`, `accommodation` | host | customer, host, batch |
| `host` (`Host`) | 없음(외부에서 삽입 필요) | host |
| `users` (`User`) | customer | customer |

함의: `reservation` 테이블은 customer와 batch 두 앱이 동시에 갱신하며 `@Version`으로만 충돌을 감지한다. 신규 정산 서비스가 이 테이블들을 읽는다면 스키마는 Hibernate 자동 생성(마이그레이션 없음)이므로 엔티티 변경이 곧 정산 쪽 계약 변경이 된다.

## 의존성 위험

| 항목 | 내용 |
|---|---|
| jjwt 0.9.1 | 2018년 계열 구버전. `jaxb-api` 별도 추가 필요, 최신 0.12.x와 API 상이 |
| Redisson 3.23.2 | Spring Boot 3.4와 함께 쓰이는 구버전 계열(호환성 미검증) |
| `mysql:latest`, `redis:latest` | 개발 이미지 버전 미고정 (CI는 MySQL 8.0) |
| SonarCloud action `@master` | 액션 버전 미고정 |
