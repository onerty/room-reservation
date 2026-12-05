# 의존성 — room-reservation-fork (yeogi)

라이브러리 버전 목록은 [technology-stack.md](technology-stack.md)에 있고, 이 문서는 "누가 무엇에 기대는가"를 다룹니다.

## 모듈 간 의존

```mermaid
flowchart BT
    common["yeogi-common"]
    customer["yeogi-customer"]
    host["yeogi-host"]
    admin["yeogi-admin"]
    batch["yeogi-batch"]
    customer --> common
    host --> common
    admin --> common
    batch --> common
```

텍스트 대체 설명: 네 앱 모듈(`yeogi-customer`, `yeogi-host`, `yeogi-admin`, `yeogi-batch`)이 모두 `implementation(project(":yeogi-common"))`로 공유 모듈에 의존합니다. 앱 모듈끼리는 서로 의존하지 않고, 순환 의존은 없습니다.

## 모듈별 외부 의존

| 모듈 | 루트 `subprojects` 공통분 외 추가 의존 |
|------|----------------------------------------|
| 모든 하위 모듈(공통) | lombok, spring-boot-starter-web, spring-boot-starter-data-jpa, p6spy, spring-boot-docker-compose(developmentOnly), mysql-connector-j(runtimeOnly), spring-boot-starter-test, junit-platform-launcher |
| `yeogi-common` | querydsl-jpa(jakarta), querydsl-apt·jakarta.annotation-api·jakarta.persistence-api(annotationProcessor), spring-boot-starter-aop |
| `yeogi-customer` | spring-boot-starter-data-redis, spring-boot-starter-validation, spring-boot-starter-security, jjwt 0.9.1, jaxb-api 2.3.0, redisson-spring-boot-starter 3.23.2, querydsl-jpa(jakarta), spring-security-test |
| `yeogi-batch` | spring-boot-starter-batch, spring-batch-test |
| `yeogi-host` | 없음 |
| `yeogi-admin` | 없음 |

## 런타임 인프라 의존

| 의존 대상 | 모듈 | 연결 방식 | 비고 |
|-----------|------|-----------|------|
| MySQL | 전체 | `DB_URL`/`DB_USERNAME`/`DB_PASSWORD`(배치는 `P6SPY_DB_URL`) | `.env.sample`에 `P6SPY_DB_URL` 없음 |
| Redis(Redisson) | `yeogi-customer` | `RedissonConfig`에 `redis://localhost:6379` 하드코딩 | `REDIS_HOST`/`REDIS_PORT` 환경 변수 미사용 |
| Redis(`StringRedisTemplate`) | `yeogi-customer` | Spring Boot 자동 구성 기본값(localhost:6379) | `application.yaml`에 Redis 설정 없음 |
| Spring Batch 메타 테이블 | `yeogi-batch` | 같은 MySQL | `initialize-schema: never` → 사전 생성 필요 |

## 모듈 내부 핵심 의존(예약·결제·취소 경로)

| 사용하는 쪽 | 사용되는 쪽 |
|-------------|-------------|
| `ReservationService` | `ReservationRepository`, `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `UserRepository`(customer), `DistributedLockExecutor` |
| `PaymentService` | `PaymentRepository`, `customer.reservation.ReservationRepository`, `customer.room.RoomTypeStockRepository` — 결제 패키지가 예약·객실 패키지의 저장소를 직접 사용 |
| `DistributedLockExecutor` | `RedissonClient`, `ErrorType`/`YeogiException` |
| `ReservationExpireJobConfig` | `batch.reservation.ReservationRepository`, `batch.room.repository.RoomTypeStockRepository` |
| `host.room.RoomService` | `HostRepository`, `AccommodationRepository`, `RoomTypeRepository`, `ActualRoomRepository`, `RoomRepository`, `RoomTypeStockRepository` |

## 엔티티 연관 관계(공유 스키마)

```mermaid
flowchart LR
    Host["Host"] --> Accommodation["Accommodation"]
    Accommodation --> RoomType["RoomType"]
    RoomType --> ActualRoom["ActualRoom"]
    RoomType --> Room["Room"]
    RoomType --> RoomTypeStock["RoomTypeStock"]
    User["User"] --> Reservation["Reservation"]
    RoomType --> Reservation
    Reservation --> Room
    Reservation --> Payment["Payment"]
    Payment --> PaymentCancel["PaymentCancel"]
    User --> Agreement["Agreement"]
```

텍스트 대체 설명: 호스트는 숙소를, 숙소는 객실 유형을 갖습니다. 객실 유형은 실제 객실, 날짜별 판매 단위(`Room`), 날짜별 재고(`RoomTypeStock`)를 갖습니다. 예약은 사용자와 객실 유형을 참조하고, 판매 단위 여러 개(`Room.reservation_id`)와 결제 하나(`Payment.reservation_id`, OneToOne)를 갖습니다. 결제 취소 기록은 결제를 참조합니다(ManyToOne). 약관 동의는 사용자를 참조합니다.

연관 매핑 세부:

- 모든 `@ManyToOne`/`@OneToOne`은 fetch 타입을 지정하지 않아 JPA 기본값(EAGER)입니다.
- `Reservation.rooms`, `Reservation.payment`, `RoomType.rooms`, `RoomType.stocks`, `Accommodation.roomTypes`는 `cascade = ALL`입니다.
- `RoomType.stocks`는 `@JoinColumn(name = "roomTypeId")` 단방향 OneToMany로 `RoomTypeStock`의 복합키 컬럼을 공유합니다.
- 엔티티 버전 컬럼(`@Version`)은 `Reservation.version`, `Term.jpaVersion` 두 곳뿐입니다.

## 저장소 인터페이스 중복

| 엔티티 | 정의한 모듈 |
|--------|-------------|
| `Room` | customer, host, batch (모두 `JpaRepository<Room, Long>`인데 실제 id 타입은 `String`) |
| `RoomTypeStock` | customer, host, batch |
| `RoomType` | customer, host, batch |
| `ActualRoom` | host, batch |
| `Reservation` | customer, batch |
| `Term` | customer, admin |
| `RoomTypeCountProjection` | host, batch |
